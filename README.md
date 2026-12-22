# Vexora AI

Personal AI assistant with a FastAPI backend and an Android client built with Kotlin, Jetpack Compose and Material 3.

## Repository layout

- `app/` — Android client.
- `backend/` — FastAPI service deployed to Railway.
- `backend/supabase/schema.sql` — Supabase Postgres schema.
- `.github/workflows/android.yml` — Android debug APK build.

## Android client

- Railway API base URL: `https://vexora-ai-production.up.railway.app/`
- API: `GET /health`, `POST /chat`, `GET /memory`, and `POST /memory`.
- Retrofit + OkHttp networking; DataStore persists the active session, up to 50 chat titles and recent messages locally. Android cloud backup is disabled to avoid copying private chat data into device backup storage.
- Dark Material 3 interface, searchable local chat history, persistent rename, memory manager, backend status, image picker, document picker and Android speech-to-text.
- No Gemini or Supabase secret credentials are included in the Android app; only the Supabase publishable key is used for Auth.

Build with JDK 17, Android SDK 35 and Gradle 8.9:

```bash
gradle --no-daemon :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions builds and uploads a debug APK on pushes and pull requests to `main`.

## Railway backend deployment

The Railway service should use this repository and set its Root Directory to `/backend`. The included `Procfile` starts Uvicorn on Railway's assigned `PORT`.

Configure server-side Railway Variables:

- Gemini: `GEMINI_API_KEY`, optional `GEMINI_MODEL` (default `gemini-2.5-flash`), and `AI_PROVIDER=gemini`.
- Groq: `GROQ_API_KEY`, optional `GROQ_MODEL`, optional `GROQ_VISION_MODEL`, and `AI_PROVIDER=groq`.
- Supabase: `SUPABASE_URL` and the server-only `SUPABASE_SECRET_KEY` (preferred); the existing `SUPABASE_SERVICE_ROLE_KEY` variable remains supported.
- Optional: `VEXORA_SYSTEM_PROMPT`, `CORS_ORIGINS`.
- Owner/device approval: set `VEXORA_OWNER_USER_ID` to the verified Supabase Auth UUID of the Owner and `VEXORA_DEVICE_APPROVAL_REQUIRED=true`. Do not configure Owner identity from a client-supplied email or request body.

For compatibility, the backend also accepts `SUPABASE_SERVICE_ROLE_KEY` and the old misspelled `SUPABASS_SECRET_KEY` variable. Keep all Supabase secret keys and AI provider keys on the server; never put them in Android or source control.

Run `backend/supabase/schema.sql` in the Supabase SQL Editor before enabling database persistence. If Supabase variables are absent, chat still runs without persistent context; memory writes return a clear configuration error.

## Backend API

- `GET /health` and `GET /ready` — liveness and dependency readiness.
- `POST /chat` — `session_id`, `message`, optional base64 image, or optional file fields.
- `GET /memory` and `POST /memory` — list and upsert the signed-in user's memories.
- `POST /devices/register` — register an Android device and request Owner approval; returns the user's country-coded Vexora ID.
- `GET /owner/device-requests` — Owner-only device request list.
- `POST /owner/device-requests/{request_id}/decision` — Owner-only approve, reject or revoke action.

Device access is checked server-side for chat, memory and session APIs. Each Android installation has an app-local device ID; an unapproved device cannot use protected APIs. Device registration reports device model, Android/app version and battery status. Location fields are rejected unless explicit location consent is supplied; this Android build does not request location or collect a camera verification image.

Country IDs use the form `VX-{ISO-3166-1-alpha-2}-{RANDOM}`, for example `VX-PK-XXXXXXXXXX`. The country prefix is prefilled from the phone's configured region and can be changed in the Profile screen using a two-letter ISO country code.

Supported document extraction: TXT, Markdown, CSV, JSON, XML, HTML, text-based PDF and DOCX. Maximum attachment size is 8 MB. Scanned/image-only PDFs need OCR and are not parsed by this build.

Gemini supports image understanding. Groq uses its vision-capable model for image requests; the regular Groq text model remains configurable separately. Provider rate limits return HTTP 429 and are surfaced by the Android client.

## Capability boundaries

Android voice input uses the device's speech recognizer to fill the composer. It is dictation, not a real-time two-way voice call. Chat titles and the session list are stored locally on the device; messages and memories are stored on Supabase when configured. The backend does not currently generate image files or return `image_url`. CI success verifies compilation and APK packaging, not physical-device behavior or production credentials.
