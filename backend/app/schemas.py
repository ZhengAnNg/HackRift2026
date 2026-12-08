from enum import Enum
from typing import Optional

from pydantic import BaseModel, Field, model_validator


class Verdict(str, Enum):
    SUPPORTED = "SUPPORTED"
    MISLEADING = "MISLEADING"
    UNVERIFIED = "UNVERIFIED"
    POTENTIAL_SCAM = "POTENTIAL_SCAM"


class Outcome(str, Enum):
    VERDICT = "VERDICT"
    CLARIFICATION = "CLARIFICATION"  # several unrelated claims equally plausible (HAC-6)


class Source(BaseModel):
    title: str
    url: str
    publisher: Optional[str] = None


class VerifyResult(BaseModel):
    """What the verifier (Member 2) returns. Field names follow ticket HAC-2.
    The backend adds request_id, language and latency_ms."""

    outcome: Outcome = Outcome.VERDICT
    verdict: Optional[Verdict] = Field(None, description="Null when outcome is CLARIFICATION")
    claim: Optional[str] = Field(None, description="The claim that was checked, one sentence")
    summary: str = Field(..., description="One-line headline, e.g. 'Likely a scam'")
    explanation: str = Field(..., description="Plain language, max ~3 sentences")
    recommendation: str = Field(..., description="What the user should do")
    spoken_response: str = Field(..., min_length=1, description="Short text for TextToSpeech")
    indicators: list[str] = Field(default_factory=list, description="Concrete red flags (HAC-7)")
    sources: list[Source] = Field(default_factory=list, description="Only URLs actually retrieved")
    clarification_question: Optional[str] = None

    @model_validator(mode="after")
    def _consistent(self):
        if self.outcome == Outcome.CLARIFICATION:
            if not self.clarification_question:
                raise ValueError("CLARIFICATION needs clarification_question")
            self.verdict = None
            self.claim = None
        elif self.verdict is None:
            raise ValueError("VERDICT outcome needs a verdict")
        return self


class VerifyResponse(VerifyResult):
    language: str
    request_id: str
    latency_ms: int


class ErrorBody(BaseModel):
    code: str
    message: str
    retryable: bool = False
    request_id: Optional[str] = None
