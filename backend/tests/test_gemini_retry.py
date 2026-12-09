"""Offline tests for the temporary Gemini retry and fallback in real_verifier._generate."""
import pytest
from google.genai import errors

from app import real_verifier as rv


class FakeModels:
    def __init__(self, outcomes):
        self.outcomes = list(outcomes)
        self.models_called = []

    def generate_content(self, model, contents, config):
        self.models_called.append(model)
        outcome = self.outcomes.pop(0)
        if isinstance(outcome, Exception):
            raise outcome
        return outcome


class FakeClient:
    def __init__(self, outcomes):
        self.models = FakeModels(outcomes)


def busy(code=503):
    return errors.APIError(code, {"error": {"code": code, "message": "high demand", "status": "UNAVAILABLE"}})


@pytest.fixture(autouse=True)
def models(monkeypatch):
    monkeypatch.setattr(rv, "GEMINI_MODEL", "primary")
    monkeypatch.setattr(rv, "GEMINI_FALLBACK_MODEL", "fallback")
    monkeypatch.setattr(rv.time, "sleep", lambda _: None)


def test_first_try_succeeds():
    client = FakeClient(["ok"])
    assert rv._generate(client, [], None) == "ok"
    assert client.models.models_called == ["primary"]


def test_retries_then_falls_back():
    client = FakeClient([busy(), busy(429), "ok"])
    assert rv._generate(client, [], None) == "ok"
    assert client.models.models_called == ["primary", "primary", "fallback"]


def test_gives_up_after_fallback():
    client = FakeClient([busy(), busy(), busy()])
    with pytest.raises(errors.APIError):
        rv._generate(client, [], None)
    assert len(client.models.models_called) == 3


def test_does_not_retry_bad_request():
    client = FakeClient([busy(400)])
    with pytest.raises(errors.APIError):
        rv._generate(client, [], None)
    assert client.models.models_called == ["primary"]


def test_video_falls_back_to_exa_when_search_quota_is_used_up(monkeypatch):
    """Google Search grounding 429 -> the video goes through Gemini + Exa instead."""
    import asyncio
    from types import SimpleNamespace

    from google import genai
    from google.genai import errors as genai_errors

    from app import real_verifier, video_verifier
    from app.schemas import Verdict, VerifyResult

    class QuotaClient:
        async def __aenter__(self):
            return self

        async def __aexit__(self, *args):
            pass

        @property
        def models(self):
            return self

        async def generate_content(self, **_):
            raise genai_errors.APIError(429, {"error": {"code": 429, "message": "quota"}})

    seen = {}

    async def fake_exa_verify(media, mime, transcript, language):
        seen["mime"] = mime
        return VerifyResult(verdict=Verdict.POTENTIAL_SCAM, summary="s", explanation="e",
                            recommendation="r", spoken_response="x", indicators=["OTP"])

    monkeypatch.setenv("GEMINI_API_KEY", "test-only")
    monkeypatch.setenv("EXA_API_KEY", "test-only")
    monkeypatch.setattr(genai, "Client", lambda **_: SimpleNamespace(aio=QuotaClient()))
    monkeypatch.setattr(real_verifier, "verify", fake_exa_verify)
    result = asyncio.run(video_verifier.verify_video(b"\x00\x00\x00\x18ftypmp42"))
    assert result.verdict == Verdict.POTENTIAL_SCAM and seen["mime"] == "video/mp4"
