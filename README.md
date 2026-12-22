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
- Retrofit + OkHttp networking; DataStore persists the active session, up to 50 chat titles and recent messages locally.
- Dark Material 3 interface, searchable local chat history, persistent rename, memory manager, backend status, image picker, document picker and Android speech-to-text.
- No Gemini or Supabase credentials are included in the Android app.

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
- Supabase: `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY`.
- Optional: `VEXORA_SYSTEM_PROMPT`, `CORS_ORIGINS`.

For compatibility with the existing Railway service, the backend also recognizes its existing misspelled `SUPABASS_SECRET_KEY` variable as a legacy fallback. Rename it to `SUPABASE_SERVICE_ROLE_KEY` in Railway when convenient. Never put the service-role key or AI provider key in Android or source control.

Run `backend/supabase/schema.sql` in the Supabase SQL Editor before enabling database persistence. If Supabase variables are absent, chat still runs without persistent context; memory writes return a clear configuration error.

## Backend API

- `GET /health` — health status.
- `POST /chat` — `session_id`, `message`, optional base64 image, or optional file fields.
- `GET /memory` — list saved memories.
- `POST /memory` — upsert a memory by key.

Supported document extraction: TXT, Markdown, CSV, JSON, XML, HTML, text-based PDF and DOCX. Maximum attachment size is 8 MB. Scanned/image-only PDFs need OCR and are not parsed by this build.

Gemini supports image understanding. Groq uses its vision-capable model for image requests; the regular Groq text model remains configurable separately. Provider rate limits return HTTP 429 and are surfaced by the Android client.

## Capability boundaries

Android voice input uses the device's speech recognizer to fill the composer. It is dictation, not a real-time two-way voice call. Chat titles and the session list are stored locally on the device; messages and memories are stored on Supabase when configured. The backend does not currently generate image files or return `image_url`. CI success verifies compilation and APK packaging, not physical-device behavior or production credentials.
