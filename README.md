# TruthLens

TruthLens is an Android assistant designed to answer “Is this fake?” with a spoken
verdict and cited evidence. The current app has an in-app assistant preview and a
backend test screen. Cross-app capture and live evidence retrieval are still in development.

    android/   Kotlin + Jetpack Compose app (Members 1, 3, 4)
    backend/   Python FastAPI service: GET /health, POST /api/verify (Members 2, 4)
    docs/      API contract

## Quick start
1. Backend: see `backend/README.txt` (venv, `.env`, run, tests, HTTPS tunnel).
2. App: open `android/` in Android Studio with JDK 17 for Gradle and Android SDK 35.
   Copy `android/local.properties.example`
   to `android/local.properties`, set `API_BASE_URL` (emulator: `http://10.0.2.2:8000`,
   phone: your HTTPS tunnel URL) and `APP_KEY`. Run. Use "Check health" then "Test verify".

## Who owns what
- Member 1: capture service + floating button (`android/.../capture/CaptureService.kt`, `.../overlay/FloatingButtonService.kt`, placeholders registered in the manifest)
- Member 2: `backend/app/real_verifier.py` (Gemini + grounded search), from `real_verifier_TEMPLATE.py`
- Member 3: assistant panel, voice, results UI (`android/.../ui`, states in `UiState.kt`)
- Member 4: `backend/`, `android/.../api/ApiClient.kt`, integration, demo

Never commit `.env` or `local.properties`.

## Assistant preview

In a debug build, select **Assistant preview** from the backend test screen. Test
English voice input, audio replay, and **Check screen** with microphone permission
denied. The preview uses local sample output. The cross-app host will supply consented
capture and live verification through the `AssistantPanel` callback.

## Notes on the ticket backlog
- HAC-2 field names are used as written: summary, recommendation, spoken_response, plus an
  `outcome` field for the clarification case.
