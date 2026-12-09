# SusCheck

SusCheck is an Android assistant designed to answer “Is this fake?” with a spoken
verdict and cited evidence. The floating eye opens the assistant over other apps.
The screenshot flow is connected to the backend. Real evidence requires a configured
live screenshot verifier.

    android/   Kotlin + Jetpack Compose app (Members 1, 3, 4)
    backend/   Python FastAPI service: GET /health, POST /api/verify (Members 2, 4)
    docs/      API contract

## Quick start
1. Backend: see `backend/README.txt` (venv, `.env`, run, tests, HTTPS tunnel).
2. App: open `android/` in Android Studio with JDK 17 for Gradle and Android SDK 35.
   Copy `android/local.properties.example`
   to `android/local.properties`, set `API_BASE_URL` (emulator: `http://10.0.2.2:8000`,
   phone: your HTTPS tunnel URL) and `APP_KEY`. Run the debug build and open
   SusCheck, then press **F8** or run `adb shell input keyevent KEYCODE_F8`
   to access **Check health** and **Test verify**.

## HAC-3 screen capture

Open `android/` in Android Studio. Use JDK 17 and install SDK Platform 35,
NDK 28.2.13676358, and CMake 3.22.1 through SDK Manager. On Windows, run
`gradlew.bat :app:assembleDebug` from `android/`. Install the debug app on
Android 10 or newer. Start the configured backend before checking a screenshot.

1. Tap **Enable floating button** in SusCheck. If Android opens overlay settings,
   allow SusCheck, then return and tap the button again. Allow notifications to
   use **Stop capture** from the notification shade.
2. Open another app, tap the floating **SusCheck eye**, then tap **Check screen**
   or **Ask by voice** and say “Is this fake?”
   Drag the eye to save a new position. It snaps to the nearest side when released.
   Tap it again to collapse the controls. On Android 14 or newer, choose
   **Share one app** in Android's screen-sharing prompt, then select the app you
   want to capture. Older Android versions offer full-screen sharing. Check
   that the button disappears during capture. After consent, the panel returns
   with the backend verdict, spoken result and any evidence links. Repeat in a
   second app for the demo.
3. Decline the prompt and confirm you can retry. While capture is active, stop it
   from the notification or Android's screen-sharing control and try again.
4. Try a protected screen. If Android supplies a blank image, SusCheck shows a
   retry message. Android may hide overlays on protected screens or redact
   individual regions within an otherwise usable image.
5. Tap **Stop capture and hide button** in SusCheck to disable the floating button.

C++ packs the consented frame through JNI. The app keeps the frame in memory
and sends one JPEG with the question and language to `POST /api/verify`.

## Share an original video

In the source app, share the video **file** and choose **SusCheck** from the
Android share sheet. Tap **Check video** to submit the original MP4, including
its audio, for a Gemini fact-check. Clips can be up to 10 MiB. Set
`GEMINI_API_KEY` in the backend environment and optionally set
`GEMINI_MODEL` to a Gemini 3-series model that supports video and Google Search.
The video endpoint uses Gemini independently of the image verifier setting.

To record directly, open the SusCheck app, select **Record screen**, then choose
**Share one app** and select the target app. The eye and menu stay hidden
during recording. To finish early, use **Stop capture** in the notification
or Android's screen-sharing control. Recording stops automatically after 30 seconds.
Tap **Review clip → Check video** to submit the silent MP4. Recordings are
kept in app-private cache. Starting another recording replaces the previous clip.

## Who owns what
- Member 1: capture service and temporary capture button (`android/.../capture/`), plus the HAC-4 floating assistant (`.../overlay/FloatingButtonService.kt`)
- Member 2: `backend/app/real_verifier.py` (Gemini + grounded search), from `real_verifier_TEMPLATE.py`
- Member 3: assistant panel, voice, results UI (`android/.../ui`, states in `UiState.kt`)
- Member 4: `backend/`, `android/.../api/ApiClient.kt`, integration, demo

Never commit `.env` or `local.properties`.

## Assistant preview

In a debug build, press **F8** with SusCheck open, then select **Assistant preview**. Test
English voice input, audio replay, and **Check screen** with microphone permission
denied. The preview uses local sample output. To test the actual capture and API
handoff, use the floating eye. Start with `VERIFIER=stub` locally for predictable
results. Before the demo, configure `VERIFIER=real` and confirm that cited sources
open for the labelled examples.

## Notes on the ticket backlog
- HAC-2 field names are used as written: summary, recommendation, spoken_response, plus an
  `outcome` field for the clarification case.
