# Vexora AI

Personal AI assistant with a FastAPI backend and an Android client (Kotlin, Jetpack Compose, Material 3).

## Android client
- Railway API: `https://vexora-ai-production.up.railway.app/`
- `GET /health`, `POST /chat`, `POST /memory`
- Retrofit + OkHttp networking, DataStore session and recent-message cache.
- Dark black / muted-purple interface, drawer, chat composer, voice dictation, image/file pickers, memory manager and backend status.
- No Gemini or Supabase credentials are included in the Android app. Provider/database secrets stay on the backend.

## Build
Requires JDK 17, Android SDK 35 and Gradle 8.9:
```bash
gradle --no-daemon :app:assembleDebug
```
APK output: `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions builds the debug APK on pushes and pull requests to `main`.

## Backend contract notes
The current backend implements `GET /health`, `POST /chat` with `session_id` and `message`, and `POST /memory` with `key` and `value`. The Android client has an optional `image_base64` field and can render `image_url` if returned, but the current backend does not yet process image uploads or generate image URLs. Android speech recognition fills the composer; live audio streaming / phone-call style duplex voice is not part of the existing backend API.
