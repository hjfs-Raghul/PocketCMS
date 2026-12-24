# PocketCMS

Native Android CMS for GitHub-hosted websites. **Current state: BUILD 2 (GitHub).**

## Verification status

The authoring environment has no Android SDK. Only `domain/` was compiled and tested there. The Android
modules in BUILD 2 have **not** been compiled or run; the CI workflow is their first real check.

## Setup

1. GitHub App: permissions **Contents: read and write**, **Actions: read** (Metadata is automatic),
   **Enable Device Flow** on, webhook off, installable on **Any account**.
2. In this repository: Settings > Secrets and variables > Actions > **Variables**, add
   `POCKETCMS_GITHUB_CLIENT_ID` (the client ID, not a secret) and optionally
   `POCKETCMS_GITHUB_APP_SLUG` (the last part of `github.com/apps/<slug>`).
3. Run **Actions > Android CI**, download `pocketcms-debug-apk` and install it.
   Uninstall the previous debug APK first: each CI run may sign with a different key.

## In BUILD 2

- Sign in with GitHub device flow, automatic token refresh, disconnect
- Tokens encrypted with an Android Keystore AES-GCM key
- Add (search, private/public) and remove repositories
- Branch switching, folder browsing, file name search, read-only viewer with line numbers
- Recent commits and last sync time on Home
- Previously opened files readable offline (folder listings are not cached yet)

## Not yet built

- Editing and drafts (BUILD 3); file create, rename, delete and publishing (BUILD 4)
- Pages CMS (BUILD 5); media, previews, deployment status (BUILD 6)
- UI, Room and API integration tests, UI string resources, release signing (BUILD 7)

Limits: GitHub lists at most 1,000 entries per folder; files over 1 MB are not displayed.
