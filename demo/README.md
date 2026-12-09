# SusCheck demo kit (HAC-9)

This folder has labelled demo content, the end-to-end test list, and the live demo script.
Every image in `posts/` was made for this hackathon and carries a "Demo content" label.

## Demo posts

Show a post on a second phone or on a laptop screen. You can also send it as an image into a
WhatsApp chat between teammates. Then point SusCheck at it.

| File | Ask | Expected | Result on 9 Dec (real verifier, flash-lite) |
|---|---|---|---|
| `posts/1_supported.png` | "Is this true?" | SUPPORTED | SUPPORTED, 5 sources, 10 s |
| `posts/2_misleading.png` | "Is this fake?" | MISLEADING | MISLEADING, 2 sources, 6 s |
| `posts/3_unverified.png` | "Is this fake?" | UNVERIFIED | UNVERIFIED, 0 sources, 6 s |
| `posts/4_scam.png` | "Is this a scam?" | POTENTIAL_SCAM | POTENTIAL_SCAM, 4 indicators, 8 s |
| `posts/5_clarify.png` | "Is this fake?" | Clarification question | CLARIFICATION, 13 s |
| `posts/6_zh_scam.png` | "这是真的吗？" (Mandarin) | POTENTIAL_SCAM in Chinese | POTENTIAL_SCAM in Chinese, 7 s (third try; first two hit Gemini overload) |

Verdicts come from live search, so they can change. Run every post once on the morning of the demo.

## Demo videos (shared-video check)

| File | Content | Expected |
|---|---|---|
| `videos/1_misleading_fares.mp4` | "Breaking news" card and voice-over: MRT and bus fares up 50% next month | MISLEADING |
| `videos/2_scam_voucher.mp4` | Voucher prize card and voice-over asking for bank login and OTP | POTENTIAL_SCAM |

Both are about 17 s long, 720x1280, with a spoken voice-over (Windows speech) and the label
"DEMO CONTENT - made for the SusCheck hackathon test". To test, open the video in Photos, tap
Share, choose SusCheck, then tap Check video. The video check uses Gemini with Google Search,
so it needs a key whose search quota is not used up.

## Before each session

1. Start the backend from `backend\` (Avast intercepts HTTPS, so truststore must be loaded):
   `.venv\Scripts\python -c "import truststore; truststore.inject_into_ssl(); import uvicorn; uvicorn.run('app.main:app', host='127.0.0.1', port=8000, access_log=False)"`
2. Start the tunnel: `cloudflared tunnel --url http://127.0.0.1:8000`. Copy the `https://…trycloudflare.com` link.
3. If the link changed, update `API_BASE_URL` in `android\local.properties`, then rebuild and reinstall.
4. In the app, open Developer tools and tap Check health. It should show `verifier: real`.
5. Keep the laptop plugged in, with sleep turned off.

## End-to-end test list

Run each test in WhatsApp and in one other app, such as Telegram or Chrome.

| # | Test | Pass when |
|---|---|---|
| 1 | Tap the eye, then Check screen, on posts 1 to 4 | Correct verdict is shown and spoken, and sources open |
| 2 | Ask by voice: "Is this fake?" | Question is recognised and the answer is spoken |
| 3 | Post 5 | Clarification question is spoken. Asking again about one claim works |
| 4 | Post 6 with Mandarin selected | Chinese text and speech |
| 5 | Deny screen-share consent | Retry message, then a retry works |
| 6 | Deny the microphone | Check screen still works |
| 7 | Phone in airplane mode | "Couldn't reach the server" with Retry |
| 8 | Stop the backend, then check | Readable error with Retry |
| 9 | Close the result | Floating eye returns to its saved position |
| 10 | Share a video file into SusCheck | Verdict comes back (English only for now) |

## Live demo script (about 3 minutes)

1. Problem: older adults get forwarded scams and fake news in WhatsApp every day.
2. Open WhatsApp on post 4. Tap the eye, then Ask by voice: "Is this a scam?" The app speaks the scam warning and lists the red flags.
3. Open post 2. Check screen gives MISLEADING. Tap a source to show it is a real page.
4. Switch to a second app showing post 1. The verdict is SUPPORTED with sources.
5. Optional: post 6 in Mandarin.
6. Close the result to show the eye returning. Mention that screenshots are never stored or logged.

## Backup recording

Record steps 2 to 4 with the phone's screen recorder once everything passes. Save the recording to the team drive.

## Known limitations

- Gemini sometimes returns "high demand" (503). The app then says "Fact-check is busy". The backend has no automatic retry yet.
- On the free Cloudflare tunnel, a backend timeout appears as a Cloudflare error page, so the app shows a generic error.
- The tunnel link changes on every restart, and the app must be rebuilt with the new link.
- Video checks always answer in English.
