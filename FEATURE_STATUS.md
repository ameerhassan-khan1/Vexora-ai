# Vexora feature and production-readiness audit

Audit date: 2026-12-22  
Scope: `ameerhassan-khan1/Vexora-ai`, branch `main`.

Status meanings: **Implemented** = code exists; **Stubbed/partial** = UI or local-only behavior exists without the complete service flow; **Unverified** = cannot be confirmed from source or requires a live/device test.

| Area | Status | Evidence / gap |
|---|---|---|
| FastAPI health/readiness | Implemented | `/health` and `/ready` routes exist; prior deployment smoke checks passed. |
| Groq text/image-aware chat | Implemented | Backend calls Groq chat completions; provider/model availability still depends on Railway variables and provider account. |
| Supabase message/memory persistence | Partial | Tables are queried, but current schema and queries do not scope records by authenticated user. |
| Supabase JWT authentication | Not implemented | No bearer-token verification or authenticated user dependency is present in the current backend. |
| Per-user authorization | Not implemented | Messages use only `session_id`; memories use a global `key`. |
| Chat retry idempotency | Not implemented | Android retries the last request but sends no stable `client_message_id`; backend inserts messages without a deduplication key. |
| Android token storage | Not implemented | Current Android dependencies and source do not include EncryptedSharedPreferences or a token-aware HTTP interceptor. |
| Android 401 handling | Not implemented | No authentication token is attached; error mapping handles 429 and general HTTP errors but not 401-specific sign-in recovery. |
| Android 429/timeout handling | Partial | 429 is mapped; OkHttp has a read timeout and IO errors are handled generally, but explicit timeout messaging is absent. |
| Cross-device chat history | Not implemented | Chat sessions and messages are stored in Android DataStore only; backend has no session-list/history endpoints. |
| Voice | Partial | Android speech recognizer provides speech-to-text dictation. No duplex/streaming voice conversation is implemented. |
| Image generation | Not implemented | Existing image handling is image input/vision, not image generation. |
| PDF text extraction | Implemented (text-based PDFs) | Backend extracts selectable text with pypdf. |
| Scanned PDF OCR | Not implemented | No OCR pipeline or OCR dependency exists. |
| DOCX/text document extraction | Implemented | Text-based document extraction exists, subject to the supported types and size limit. |
| Android release signing | Not implemented | Current workflow builds and uploads a debug APK only; no release signing configuration exists. |
| Physical Android device validation | Unverified | Requires installing and exercising the APK on a real device. |
| Full authenticated end-to-end flow | Unverified | Cannot pass until auth, schema migration, Android login/token flow, and live testing are complete. |

## Required manual configuration

- Apply `backend/supabase/migrations/20261222_user_scoping_idempotency.sql` to the configured Supabase project before deploying code that requires the new columns/tables.
- Configure the Supabase Auth public/publishable key for the chosen client sign-in flow. Never put the Supabase secret/service-role key in Android or Git.
- Add GitHub Actions repository secrets for Android signing: `ANDROID_SIGNING_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`.
- Confirm the intended Supabase Auth provider and sign-up policy in the Supabase dashboard.

## Completion rule

Do not mark Vexora 100% complete until the schema is applied, authenticated user isolation and idempotency tests pass, Android login/token/history flows pass, a signed release APK is produced from GitHub Actions, and a physical-device smoke test succeeds.
