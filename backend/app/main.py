import asyncio
import logging
import os
import time
import uuid

from dotenv import load_dotenv
from fastapi import FastAPI, File, Form, Header, Request, UploadFile
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import ValidationError

from .schemas import ErrorBody, VerifyResponse
from .verifier import VerifierError, get_verifier, stub_verify
from .video_verifier import verify_video

load_dotenv()

# Log metadata only. Never log request bodies, images or transcripts.
logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
log = logging.getLogger("truthlens")

APP_KEY = os.getenv("APP_KEY", "")
TIMEOUT_S = float(os.getenv("VERIFIER_TIMEOUT_S", "20"))
VIDEO_TIMEOUT_S = float(os.getenv("VIDEO_VERIFIER_TIMEOUT_S", "60"))
MAX_BYTES = int(float(os.getenv("MAX_IMAGE_MB", "5")) * 1024 * 1024)
MAX_VIDEO_BYTES = 10 * 1024 * 1024
ALLOWED_MIME = {"image/jpeg", "image/png", "image/webp"}
LANGS = {"en", "zh"}
MAX_TRANSCRIPT = 500
API_VERSION = "1.0"

app = FastAPI(title="TruthLens API", version=API_VERSION, docs_url="/docs")


class ApiError(Exception):
    def __init__(self, status: int, code: str, message: str, rid: str | None = None):
        self.status, self.code, self.message, self.rid = status, code, message, rid


@app.exception_handler(ApiError)
async def _api_error(_: Request, e: ApiError):
    retryable = e.status in (413, 503, 504)  # tells the app whether to show Retry (HAC-2)
    body = ErrorBody(code=e.code, message=e.message, retryable=retryable, request_id=e.rid)
    return JSONResponse(status_code=e.status, content={"error": body.model_dump()})


@app.exception_handler(RequestValidationError)
async def _validation_error(_: Request, e: RequestValidationError):
    fields = ", ".join(".".join(str(p) for p in err["loc"][1:]) for err in e.errors())
    return JSONResponse(status_code=400, content={"error": {"code": "INVALID_REQUEST", "message": f"Missing or invalid: {fields}", "retryable": False, "request_id": None}})


def _sniff(head: bytes) -> str | None:
    if head.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if head.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png"
    if head[:4] == b"RIFF" and head[8:12] == b"WEBP":
        return "image/webp"
    return None


@app.get("/health")
async def health():
    return {"status": "ok", "version": API_VERSION, "verifier": os.getenv("VERIFIER", "stub")}


@app.post("/api/verify", response_model=VerifyResponse)
async def verify(
    image: UploadFile = File(...),
    transcript: str | None = Form(None),
    language: str = Form("en"),
    x_app_key: str | None = Header(None),
):
    rid = uuid.uuid4().hex[:12]
    t0 = time.monotonic()

    if APP_KEY and x_app_key != APP_KEY:
        raise ApiError(401, "UNAUTHORIZED", "Missing or wrong X-App-Key.", rid)
    if language not in LANGS:
        raise ApiError(400, "INVALID_REQUEST", f"language must be one of {sorted(LANGS)}.", rid)
    if transcript and len(transcript) > MAX_TRANSCRIPT:
        raise ApiError(400, "INVALID_REQUEST", f"transcript over {MAX_TRANSCRIPT} chars.", rid)

    # Release the multipart parser's temporary upload as soon as the bounded read finishes.
    try:
        data = await image.read(MAX_BYTES + 1)
    finally:
        await image.close()
    if len(data) > MAX_BYTES:
        raise ApiError(413, "IMAGE_TOO_LARGE", f"Image over {MAX_BYTES // (1024*1024)} MB.", rid)
    if not data:
        raise ApiError(400, "INVALID_REQUEST", "Image is empty.", rid)
    mime = _sniff(data[:16])
    if mime not in ALLOWED_MIME:
        raise ApiError(415, "UNSUPPORTED_IMAGE", "Use JPEG, PNG or WebP.", rid)

    try:
        verifier = get_verifier()
        result = await asyncio.wait_for(verifier(data, mime, transcript, language), timeout=TIMEOUT_S)
    except asyncio.TimeoutError:
        log.warning("rid=%s verify timeout after %.0fs", rid, TIMEOUT_S)
        raise ApiError(504, "VERIFIER_TIMEOUT", "Checking took too long. Please try again.", rid)
    except (VerifierError, ValidationError) as e:
        # ValidationError: verifier returned something that breaks the contract. Never pass it on.
        log.warning("rid=%s verifier error: %s", rid, type(e).__name__)
        raise ApiError(503, "VERIFIER_UNAVAILABLE", "Fact-check service is unavailable. Please try again.", rid)
    finally:
        del data

    ms = int((time.monotonic() - t0) * 1000)
    # Metadata only: no image, no transcript, no claim text.
    log.info("rid=%s outcome=%s verdict=%s lang=%s mime=%s ms=%d sources=%d", rid, result.outcome.value,
             result.verdict.value if result.verdict else "-", language, mime, ms, len(result.sources))
    return VerifyResponse(**result.model_dump(), request_id=rid, language=language, latency_ms=ms)


@app.post("/api/verify/video", response_model=VerifyResponse)
async def verify_shared_video(request: Request, x_app_key: str | None = Header(None)):
    rid = uuid.uuid4().hex[:12]
    t0 = time.monotonic()
    if APP_KEY and x_app_key != APP_KEY:
        raise ApiError(401, "UNAUTHORIZED", "Missing or wrong X-App-Key.", rid)
    if request.headers.get("content-type", "").split(";", 1)[0].strip().lower() != "video/mp4":
        raise ApiError(415, "UNSUPPORTED_VIDEO", "Share an MP4 video.", rid)

    data = bytearray()
    async for chunk in request.stream():
        if len(data) + len(chunk) > MAX_VIDEO_BYTES:
            raise ApiError(413, "VIDEO_TOO_LARGE", "Share an MP4 no larger than 10 MiB.", rid)
        data.extend(chunk)
    if len(data) < 12 or data[4:8] != b"ftyp":
        raise ApiError(415, "UNSUPPORTED_VIDEO", "The file isn't a readable MP4.", rid)

    try:
        if os.getenv("VERIFIER", "stub").strip().lower() == "real":
            check = verify_video(bytes(data))
        else:  # stub mode: same canned answers as screenshots, no Gemini call
            check = stub_verify(bytes(data), "video/mp4", None, "en")
        result = await asyncio.wait_for(check, timeout=VIDEO_TIMEOUT_S)
    except asyncio.TimeoutError:
        log.warning("rid=%s video verification timed out", rid)
        raise ApiError(504, "VERIFIER_TIMEOUT", "Checking took too long. Please try again.", rid)
    except (VerifierError, ValidationError) as e:
        log.warning("rid=%s video verifier error: %s", rid, type(e).__name__)
        raise ApiError(503, "VERIFIER_UNAVAILABLE", "Fact-check service is unavailable. Please try again.", rid)

    ms = int((time.monotonic() - t0) * 1000)
    log.info("rid=%s video outcome=%s ms=%d sources=%d", rid, result.outcome.value, ms, len(result.sources))
    return VerifyResponse(**result.model_dump(), request_id=rid, language="en", latency_ms=ms)
