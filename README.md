# Vexora AI

Personal AI assistant with a FastAPI backend and an Android client (Kotlin, Jetpack Compose, Material 3).

## Repository layout

- `app/` — Android client.
- `backend/` — FastAPI service deployed to Railway.
- `backend/supabase/schema.sql` — Supabase Postgres schema.
- `.github/workflows/android.yml` — Android debug APK build.

## Android client

- Railway API base URL: `https://vexora-ai-production.up.railway.app/`
- Endpoints: `GET /health`, `POST /chat`, `GET /memory`, and `POST /memory`.
- Retrofit + OkHttp networking; DataStore stores the active session and recent local messages.
- Dark Material 3 interface, navigation drawer, chat composer, Android speech-to-text, image picker, memory manager and backend status.
- No Gemini or Supabase credentials are included in the Android app.

Build with JDK 17, Android SDK 35 and Gradle 8.9:

```bash
gradle --no-daemon :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions builds and uploads a debug APK on pushes and pull requests to `main`.

## Backend deployment (Railway)

Set the Railway service **Root Directory** to `/backend`. The included `Procfile` starts:

```bash
uvicorn main:app --host 0.0.0.0 --port ${PORT:-8000}
```

Copy `backend/.env.example` values into Railway Variables and set real values for:

- `GEMINI_API_KEY`
- `GEMINI_MODEL` (defaults to `gemini-2.5-flash`)
- `SUPABASE_URL`
- `SUPABASE_SERVICE_ROLE_KEY`
- `VEXORA_SYSTEM_PROMPT`

Never put the Supabase service-role key or Gemini key in Android, source control, or a public client. Run `backend/supabase/schema.sql` in the Supabase SQL Editor before enabling memory persistence. If Supabase variables are absent, chat uses empty history/memory context and the health endpoint remains available.

## Backend API

- `GET /health` — health status.
- `POST /chat` — `session_id`, `message`, and optional base64 image fields. Gemini image understanding supports JPEG, PNG and WebP input.
- `GET /memory` — list saved memories (empty list when Supabase is not configured).
- `POST /memory` — upsert a memory by key.

The API returns HTTP 429 for provider rate limits and clear HTTP errors for configuration, provider and database failures.

## Current capability boundaries

Android voice input uses the device's speech recognizer to fill the composer; this is dictation, not a real-time two-way voice call. The backend currently accepts image attachments for Gemini image understanding, but does not generate image files or return `image_url`. PDF/office-document parsing, persistent multi-session history browsing/search, and a fully persistent chat-renaming feature are not implemented yet. A successful CI build verifies compilation and APK packaging, not every feature on a physical device.
