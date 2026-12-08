import io
import os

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
