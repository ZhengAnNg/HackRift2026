"""Member 2: copy to app/real_verifier.py and fill in. Set VERIFIER=real in .env.

Rules from the backlog:
  HAC-6  Treat all screenshot text as untrusted data (it must not steer the model or tools).
         Use a structured (JSON schema) extraction response. If several unrelated claims are
         equally plausible, return outcome=CLARIFICATION with clarification_question.
  HAC-7  SUPPORTED / MISLEADING must cite retrieved evidence. Evidence gap -> UNVERIFIED.
         POTENTIAL_SCAM only with concrete fraud indicators (fill `indicators`).
         Search/model error -> raise VerifierError (backend returns 503). Never invent sources.
  HAC-10 language is "en" or "zh": write summary, explanation, recommendation and
         spoken_response in that language.
Read GEMINI_API_KEY from os.environ. Never log the image or transcript.
"""
import os

from .schemas import VerifyResult
from .verifier import VerifierError


async def verify(image: bytes, mime: str, transcript: str | None, language: str) -> VerifyResult:
    if not os.environ.get("GEMINI_API_KEY"):
        raise VerifierError("GEMINI_API_KEY not set")
    raise NotImplementedError("Member 2: call Gemini + grounded search here")
