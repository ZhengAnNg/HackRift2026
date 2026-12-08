# TruthLens

Android assistant: tap the floating button, ask "Is this fake?", get a spoken verdict
(SUPPORTED / MISLEADING / UNVERIFIED / POTENTIAL_SCAM) backed by real sources.

    android/   Kotlin + Jetpack Compose app (Members 1, 3, 4)
    backend/   Python FastAPI service: GET /health, POST /api/verify (Members 2, 4)
    docs/      API contract

## Quick start
1. Backend: see `backend/README.txt` (venv, `.env`, run, tests, HTTPS tunnel).
2. App: open `android/` in Android Studio. Copy `android/local.properties.example`
   to `android/local.properties`, set `API_BASE_URL` (emulator: `http://10.0.2.2:8000`,
   phone: your HTTPS tunnel URL) and `APP_KEY`. Run. Use "Check health" then "Test verify".

## Who owns what
- Member 1: capture service + floating button (`android/.../capture/CaptureService.kt`, `.../overlay/FloatingButtonService.kt`, placeholders registered in the manifest)
- Member 2: `backend/app/real_verifier.py` (Gemini + grounded search), from `real_verifier_TEMPLATE.py`
- Member 3: assistant panel, voice, results UI (`android/.../ui`, states in `UiState.kt`)
- Member 4: `backend/`, `android/.../api/ApiClient.kt`, integration, demo

Never commit `.env` or `local.properties`.

## Notes on the ticket backlog
- HAC-2 field names are used as written: summary, recommendation, spoken_response, plus an
  `outcome` field for the clarification case.
