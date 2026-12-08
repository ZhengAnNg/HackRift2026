"""Verifier seam. Member 2 plugs the real Gemini + grounded search logic in here.

Member 2: copy real_verifier_TEMPLATE.py to real_verifier.py and implement
    async def verify(image: bytes, mime: str, transcript: str | None, language: str) -> VerifyResult
"""
import asyncio
import os

from .schemas import Outcome, Source, Verdict, VerifyResult


class VerifierError(Exception):
    """Provider failed (quota, network, bad model output). Backend maps to 503."""


def _r(verdict, claim, summary, explanation, recommendation, spoken, indicators, sources):
    return dict(verdict=verdict, claim=claim, summary=summary, explanation=explanation,
                recommendation=recommendation, spoken_response=spoken,
                indicators=indicators, sources=sources)


_STUB = {
    Verdict.SUPPORTED: _r(
        Verdict.SUPPORTED, "Singapore's MRT fares change on 27 Dec 2026.", "This looks true",
        "Official transport sources confirm this fare change and date.",
        "No action needed. You can share it.", "This looks true. Official sources confirm it.", [],
        [Source(title="[STUB] Official fare review notice", url="https://example.com/stub-supported", publisher="Stub")]),
    Verdict.MISLEADING: _r(
        Verdict.MISLEADING, "Drinking hot water cures the flu.", "This is misleading",
        "Warm drinks can ease symptoms, but health agencies say they do not cure the flu.",
        "Do not forward. See a doctor if symptoms are serious.",
        "This is misleading. Warm drinks may help you feel better, but they do not cure the flu.",
        ["Claims a cure for a common illness"],
        [Source(title="[STUB] Health agency flu advice", url="https://example.com/stub-misleading", publisher="Stub")]),
    Verdict.UNVERIFIED: _r(
        Verdict.UNVERIFIED, "A celebrity will visit the void deck tomorrow.", "We could not verify this",
        "We could not find reliable sources that confirm or deny this.",
        "Wait for an official source before sharing.", "We could not verify this. Treat it with caution.", [], []),
    Verdict.POTENTIAL_SCAM: _r(
        Verdict.POTENTIAL_SCAM, "You won a $500 voucher; click the link and enter your bank details.", "Likely a scam",
        "This matches common scam patterns: an unexpected prize, urgency and a request for bank details.",
        "Do not click. Block the sender. Call the ScamShield helpline 1799 if unsure.",
        "Warning. This looks like a scam. Do not click the link or share bank details.",
        ["Unexpected prize", "Shortened link", "Asks for bank details", "Pressure to act now"],
        [Source(title="[STUB] Scam alert advisory", url="https://example.com/stub-scam", publisher="Stub")]),
}

_KEYWORDS = [("scam", Verdict.POTENTIAL_SCAM), ("misleading", Verdict.MISLEADING),
             ("true", Verdict.SUPPORTED), ("real", Verdict.SUPPORTED)]


async def stub_verify(image: bytes, mime: str, transcript: str | None, language: str) -> VerifyResult:
    t = (transcript or "").lower()
    if "fail" in t:
        raise VerifierError("stub forced failure")
    delay = float(os.getenv("STUB_DELAY_S", "0") or 0)  # simulate a slow provider
    if delay:
        await asyncio.sleep(delay)
    if "which" in t:  # simulate several plausible claims
        q = "I see two claims: the fare change and the free gift. Which one should I check?"
        return VerifyResult(outcome=Outcome.CLARIFICATION, summary="Which part should I check?",
                            explanation="The screen has more than one claim.",
                            recommendation="Say which claim you want checked.",
                            spoken_response=q, clarification_question=q)
    forced = os.getenv("STUB_VERDICT", "").strip().upper()
    verdict = Verdict(forced) if forced in Verdict.__members__ else None
    if verdict is None:
        verdict = next((v for k, v in _KEYWORDS if k in t), Verdict.UNVERIFIED)
    return VerifyResult(**_STUB[verdict])


def get_verifier():
    if os.getenv("VERIFIER", "stub").strip().lower() == "real":
        try:
            from .real_verifier import verify  # Member 2's module
        except ImportError as error:
            raise VerifierError("Real screenshot verifier could not be loaded") from error
        return verify
    return stub_verify
