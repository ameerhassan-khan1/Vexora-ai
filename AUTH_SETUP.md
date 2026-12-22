# Vexora Auth, database, and release setup

This checklist is for `ameerhassan-khan1/Vexora-ai` on `main`.

## 1. Apply the Supabase database migration

The backend now expects these schema changes:

- `user_id` ownership columns on `messages` and `memories`
- `client_message_id` on `messages`
- `chat_sessions` table
- per-user uniqueness and Row Level Security policies

Open the Supabase project SQL Editor for project `zatphqjhombyaugckxsh`, paste the complete contents of:

`backend/supabase/migrations/20261222_user_scoping_idempotency.sql`

and run it once. The migration is written to be re-runnable for its added columns, constraints, and policies. Existing rows are deliberately left with NULL `user_id`; they are not assigned to an account without an explicit ownership decision.

## 2. Configure Supabase Auth verification

In Railway service `Vexora-ai`, add:

- `SUPABASE_PUBLISHABLE_KEY` = the project's publishable key from Supabase Settings → API Keys.

Keep `SUPABASE_SERVICE_ROLE_KEY` (or the existing server secret key) on Railway only. Never put it in Android, GitHub source, or a public build variable.

For Android GitHub Actions, add repository secret:

- `SUPABASE_PUBLISHABLE_KEY` = the same public/publishable key.

The Android app has a project URL default configured; the publishable key is injected at build time. If this secret is absent, the APK can still build, but sign-in will show a configuration error.

## 3. Configure release signing

Create a release keystore on a trusted local machine and keep a secure offline backup. Do not commit the keystore.

Add these GitHub Actions repository secrets:

- `ANDROID_SIGNING_KEYSTORE_BASE64` = base64-encoded keystore file
- `ANDROID_KEYSTORE_PASSWORD` = keystore password
- `ANDROID_KEY_ALIAS` = key alias
- `ANDROID_KEY_PASSWORD` = key password

The workflow always builds the debug APK. It builds and uploads `vexora-release-apk` only when all four signing secrets are present.

## 4. Verify after setup

1. Run the Backend CI workflow and confirm all tests pass.
2. Run the Android CI workflow and confirm both the debug build and (after secrets are configured) signed release build pass.
3. Sign in from Android using a Supabase Auth account.
4. Send a chat message; retry the same failed request and verify only one user row and one assistant row exist for that `client_message_id`.
5. Sign in on a second device and verify the same user's sessions and messages appear.
6. Sign in as a different user and verify the first user's sessions and memories are not returned.
7. Install the signed APK on a physical Android device and test sign-in, chat, retry, memory, offline/timeout handling, and sign-out.

## Current limitations

- Existing legacy chat and memory rows have no known owner and remain inaccessible to user-scoped queries until ownership is explicitly migrated.
- Refresh-token rotation is not yet implemented in the Android client; an expired access token requires signing in again.
- Voice remains speech-to-text dictation, image generation is not implemented, and scanned-PDF OCR is not implemented.
