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

---

GEMINI AI TESTING
Prerequisites
Python 3.11+
Virtual environment activated
Dependencies installed using pip install -r requirements.txt
Valid Gemini API key configured in .env

Example .env configuration:
GEMINI_API_KEY=your_gemini_api_key
GEMINI_MODEL=gemini-3.5-flash-lite

Never commit .env or expose your API key.

1. Test Gemini connection
python test_gemini.py

Expected result:
Gemini connection successful.

2. Test text-based claim extraction
python test_extraction.py

Tests whether Gemini can:
- Extract a factual claim from text.
- Return structured JSON.
- Identify multiple unrelated claims.
- Request clarification when necessary.

3. Test screenshot-based claim extraction
Place sample screenshots inside test_images/.

Run:
python test_image_extraction.py

The script sends a screenshot and a sample user question to Gemini.

It tests whether Gemini can:
- Read text from screenshots.
- Identify the main factual claim.
- Return structured JSON.
- Determine whether clarification is required.

Test samples:
The test_images/ directory contains sample screenshots for testing different types of messages, including:
- Facebook fake-news/scam posts.
- WhatsApp scam messages.

**Important
These scripts test Gemini connectivity and claim extraction only. They DO NOT establish whether a claim is true or whether a message is genuinely fraudulent.
Evidence-based verification and final verdict classification are tested separately as part of the real verifier implementation.
These Gemini tests require an internet connection and a valid API key. API usage may consume Gemini quota.

--- 

EXA SEARCH TEST
Prerequisites
Python 3.11+
Virtual environment activated.
Dependencies installed.
Valid Exa API key configured in .env.

Example .env configuration:
EXA_API_KEY=your_exa_api_key

Never commit .env or expose your API key.

1. Test Exa grounded search
Run:
python test_grounding.py

The script sends a factual claim to Exa and retrieves relevant web sources.

It tests whether Exa can:
- Search the web using a given factual claim.
- Retrieve relevant articles and webpages.
- Return source titles and URLs.
- Retrieve available publication dates and page text.
- Provide multiple sources for further evidence analysis.

Example test claim:
"Singapore MRT fares will increase by 50% starting next month."

The test successfully retrieved five relevant sources, including:
- Channel NewsAsia (CNA).
- Public Transport Council (official source).
- The Straits Times.
- AsiaOne.

The retrieved evidence reported a 7% overall public transport fare increase, with adult card fares increasing by 12 to 13 cents per journey.

This demonstrates that Exa can retrieve relevant evidence that can be used to assess a factual claim.

**Important
Exa grounded search retrieves potential evidence; it does not independently determine whether a claim is true or false. Search results must be assessed for relevance, credibility, accuracy and context before assigning a verdict.

The current test demonstrates basic search and content retrieval. Source filtering, evidence analysis with Gemini, error handling and integration into the real verifier are separate implementation tasks.

These tests require an internet connection and a valid Exa API key. API usage MAY consume Exa credits.

2. Test Gemini evidence analysis using Exa results
Run:

python test_analysis.py

This script combines Exa search with Gemini evidence analysis.

It tests whether the system can:

Retrieve web evidence using Exa.

Pass the original claim and retrieved evidence to Gemini.

Compare the claim against retrieved source content.

Return a structured JSON response.

Classify the claim as SUPPORTED, MISLEADING, UNVERIFIED or POTENTIAL_SCAM.

Generate an explanation and recommendation.

Display the original retrieved source titles and URLs.

For the MRT fare example, the expected analysis is MISLEADING, because the official Public Transport Council source reports a 7% overall fare adjustment rather than the claimed 50%.

Important: Gemini's verdict is an AI-generated assessment, not an independent guarantee of truth. Retrieved sources must be checked for credibility, relevance and context. A POTENTIAL_SCAM verdict requires concrete fraud indicators, not simply an inaccurate factual claim.

**important: API usage and credits

Running test_grounding.py sends a search request to Exa and may consume Exa credits.

Running test_analysis.py sends a search request to Exa and an analysis request to Gemini. Both services may consume their respective credits or quota.

Avoid repeatedly running these tests unnecessarily.

Both API keys must remain in the backend .env file and must never be exposed in the Android application.

These are experimental testing scripts. They are not yet the integrated production verifier.