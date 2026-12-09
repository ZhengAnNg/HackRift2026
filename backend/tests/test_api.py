import io
import os
import sys
from types import SimpleNamespace

os.environ["APP_KEY"] = "test-key"
os.environ["VERIFIER"] = "stub"

import pytest  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from app import main  # noqa: E402

c = TestClient(main.app)
H = {"X-App-Key": "test-key"}
PNG = b"\x89PNG\r\n\x1a\n" + b"\x00" * 100
FIELDS = ["outcome", "verdict", "claim", "summary", "explanation", "recommendation", "spoken_response",
          "indicators", "sources", "clarification_question", "language", "request_id", "latency_ms"]


def test_missing_live_screenshot_verifier_returns_structured_error(monkeypatch):
    monkeypatch.setenv("VERIFIER", "real")
    monkeypatch.setitem(sys.modules, "app.real_verifier", None)
    response = post("Is this true?")
    assert response.status_code == 503
    assert response.json()["error"]["code"] == "VERIFIER_UNAVAILABLE"


def post(transcript=None, img=PNG, headers=H, **form):
    data = {"language": "en", **form}
    if transcript is not None:
        data["transcript"] = transcript
    return c.post("/api/verify", files={"image": ("s.png", io.BytesIO(img), "image/png")}, data=data, headers=headers)


def test_health():
    r = c.get("/health")
    assert r.status_code == 200 and r.json()["status"] == "ok"


@pytest.mark.parametrize("t,v", [("is this a scam", "POTENTIAL_SCAM"), ("is this misleading", "MISLEADING"),
                                 ("is this true", "SUPPORTED"), ("is this fake", "UNVERIFIED")])
def test_all_four_verdicts(t, v):
    r = post(t)
    assert r.status_code == 200, r.text
    d = r.json()
    assert d["verdict"] == v and d["outcome"] == "VERDICT"
    assert all(k in d for k in FIELDS)


def test_scam_lists_indicators():
    assert post("is this a scam").json()["indicators"]


def test_clarification_outcome():
    d = post("which one is fake").json()
    assert d["outcome"] == "CLARIFICATION" and d["verdict"] is None and d["clarification_question"]


def test_check_screen_without_transcript():
    assert post().status_code == 200


def test_zh_accepted():
    assert post("x", language="zh").json()["language"] == "zh"


def test_auth():
    r = post("x", headers={})
    assert r.status_code == 401 and r.json()["error"]["retryable"] is False


def test_bad_image():
    r = post("x", img=b"not an image")
    assert r.status_code == 415 and r.json()["error"]["code"] == "UNSUPPORTED_IMAGE"


def test_video_forwards_original_bytes(monkeypatch):
    clip = b"\x00\x00\x00\x18ftypisom" + b"original video and audio bytes"

    async def fake_verify(video):
        assert video == clip
        return await main.stub_verify(b"", "image/png", None, "en")

    monkeypatch.setenv("VERIFIER", "real")
    monkeypatch.setattr(main, "verify_video", fake_verify)
    response = c.post("/api/verify/video", content=clip, headers={**H, "Content-Type": "video/mp4"})
    assert response.status_code == 200, response.text
    assert all(field in response.json() for field in FIELDS)


def test_video_uses_stub_in_stub_mode(monkeypatch):
    async def unexpected_verifier(_):
        pytest.fail("Stub mode must not call Gemini")

    monkeypatch.setattr(main, "verify_video", unexpected_verifier)
    monkeypatch.setenv("STUB_VERDICT", "POTENTIAL_SCAM")
    clip = b"\x00\x00\x00\x18ftypisom" + b"bytes"
    response = c.post("/api/verify/video", content=clip, headers={**H, "Content-Type": "video/mp4"})
    assert response.status_code == 200 and response.json()["verdict"] == "POTENTIAL_SCAM"


def test_video_rejects_unauthorized_and_invalid_files(monkeypatch):
    async def unexpected_verifier(_):
        pytest.fail("Invalid requests must not reach Gemini")

    monkeypatch.setattr(main, "verify_video", unexpected_verifier)
    monkeypatch.setattr(main, "MAX_VIDEO_BYTES", 16)
    assert c.post("/api/verify/video", content=b"clip").status_code == 401
    headers = {**H, "Content-Type": "video/mp4"}
    assert c.post("/api/verify/video", content=b"invalid", headers=headers).status_code == 415
    assert c.post("/api/verify/video", content=b"a" * 17, headers=headers).status_code == 413


@pytest.mark.parametrize("has_grounding", [True, False])
def test_video_gemini_receives_original_clip_and_requires_grounding(monkeypatch, has_grounding):
    import asyncio
    from google import genai
    from google.genai import types
    from app.video_verifier import VideoAssessment, verify_video

    clip = b"the complete original audio and video container"
    response = types.GenerateContentResponse(candidates=[types.Candidate(
        content=types.Content(parts=[types.Part.from_text(text=VideoAssessment(
            outcome="VERDICT", verdict="SUPPORTED", claim="A claim from the audio",
            summary="Supported", explanation="Independent sources confirm it.",
            recommendation="Read the available evidence.", spoken_response="Supported.",
            indicators=[], clarification_question=None,
        ).model_dump_json())]),
        grounding_metadata=types.GroundingMetadata(
            grounding_chunks=[
                types.GroundingChunk(web=types.GroundingChunkWeb(
                    uri="https://example.com/evidence", title="Evidence",
                )),
            ],
            grounding_supports=[types.GroundingSupport(grounding_chunk_indices=[0])],
        ) if has_grounding else None,
    )])

    class FakeAsyncClient:
        models = None

        async def __aenter__(self):
            self.models = self
            return self

        async def __aexit__(self, *args):
            pass

        async def generate_content(self, *, model, contents, config):
            assert contents[0].inline_data.data == clip
            assert contents[0].inline_data.mime_type == "video/mp4"
            assert config.tools[0].google_search is not None
            return response

    monkeypatch.setenv("GEMINI_API_KEY", "test-only")
    monkeypatch.setattr(genai, "Client", lambda **_: SimpleNamespace(aio=FakeAsyncClient()))
    result = asyncio.run(verify_video(clip))
    assert result.verdict == ("SUPPORTED" if has_grounding else "UNVERIFIED")
    assert [source.url for source in result.sources] == (
        ["https://example.com/evidence"] if has_grounding else []
    )


def test_too_large():
    r = post("x", img=PNG + b"\x00" * (main.MAX_BYTES + 1))
    assert r.status_code == 413 and r.json()["error"]["retryable"] is True


def test_bad_language():
    assert post("x", language="fr").status_code == 400


def test_long_transcript():
    assert post("a" * 501).status_code == 400


def test_missing_image():
    r = c.post("/api/verify", data={"language": "en"}, headers=H)
    assert r.status_code == 400 and r.json()["error"]["code"] == "INVALID_REQUEST"


def test_verifier_failure():
    r = post("please fail")
    assert r.status_code == 503 and r.json()["error"]["retryable"] is True


def test_timeout(monkeypatch):
    monkeypatch.setattr(main, "TIMEOUT_S", 0.2)
    monkeypatch.setenv("STUB_DELAY_S", "1")
    r = post("x")
    assert r.status_code == 504 and r.json()["error"]["code"] == "VERIFIER_TIMEOUT"


def test_invalid_verifier_result_is_503(monkeypatch):
    async def bad(*a):
        from app.schemas import VerifyResult
        return VerifyResult(summary="s", explanation="e", recommendation="r", spoken_response="x")  # no verdict
    monkeypatch.setattr(main, "get_verifier", lambda: bad)
    assert post("x").status_code == 503


def test_logs_have_no_transcript(caplog):
    caplog.set_level("INFO")
    post("my secret question about a scam")
    assert "secret" not in caplog.text and "verdict=POTENTIAL_SCAM" in caplog.text
