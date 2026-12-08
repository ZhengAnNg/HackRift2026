TruthLens backend (FastAPI)

RUN LOCALLY (Python 3.11+)
  cd backend
  python -m venv .venv
  source .venv/bin/activate          (Windows: .venv\Scripts\activate)
  pip install -r requirements.txt
  cp .env.example .env               then set APP_KEY to a long random string
  uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
  Open http://localhost:8000/docs to try it in the browser.
  Tests: python -m pytest -q
  Run the Gemini smoke scripts directly when a Gemini key is configured.

QUICK CHECK
  curl http://localhost:8000/health
  curl -X POST http://localhost:8000/api/verify -H "X-App-Key: YOUR_KEY" \
       -F image=@shot.png -F "transcript=is this a scam" -F language=en

STUB VERIFIER (default, VERIFIER=stub)
  Picks the verdict from words in the transcript:
    "scam" -> POTENTIAL_SCAM, "misleading" -> MISLEADING, "true"/"real" -> SUPPORTED,
    "which" -> CLARIFICATION outcome, anything else -> UNVERIFIED, "fail" -> 503 error.
  STUB_DELAY_S=25 simulates a slow provider (504).
  Or force one with STUB_VERDICT=MISLEADING in .env.
  Stub sources point to example.com and are marked [STUB]. Never demo with them.

PLUGGING IN MEMBER 2
  Copy app/real_verifier_TEMPLATE.py to app/real_verifier.py, implement verify(),
  set VERIFIER=real and GEMINI_API_KEY in .env. Nothing else changes.

SHARED VIDEO
  Set GEMINI_API_KEY in the backend .env. The video endpoint uses the configured
  GEMINI_MODEL independently of the image verifier. The model and key need
  access to video input and Google Search grounding.
  POST /api/verify/video accepts the original MP4 as the raw request body with
  Content-Type: video/mp4 and X-App-Key. Maximum size: 10 MiB. It returns the
  same response envelope as /api/verify and streams the request into memory.
  Restart the backend after configuring the environment, then share an MP4
  to TruthLens and tap Check video.

HTTPS FOR THE PHONE (pick one)
  A. Cloudflare quick tunnel (fastest, free, no account):
       cloudflared tunnel --url http://localhost:8000
     Prints https://<random>.trycloudflare.com. URL changes each restart,
     so put it in the app's settings/BuildConfig, not hardcoded in many places.
  B. ngrok (free account, one fixed free domain):
       ngrok http 8000 --url=<your-static-domain>.ngrok-free.app
     Recommended for the demo: the URL stays the same.
  C. Cloud Run (most reliable for demo day, laptop can sleep):
       gcloud run deploy truthlens-api --source . --region asia-southeast1 \
         --allow-unauthenticated --set-env-vars VERIFIER=real,APP_KEY=...
     Uses backend/Dockerfile. Put GEMINI_API_KEY in Secret Manager (--set-secrets).

PRIVACY DEFAULTS
  The verifier receives the image in memory. Multipart parsing can spool the upload
  to a temporary file, which the endpoint closes after reading. No screenshots are retained.
  Logs hold request id, verdict, language, mime, latency, source count. No image, no transcript.
  All keys come from .env (server side). The app only holds APP_KEY, which just stops
  strangers using the tunnel URL; it is not a real secret.
