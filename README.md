# PocketCMS

Native Android CMS for GitHub-hosted websites. **Current state: BUILD 4 (publishing).**

## Verification status

The authoring environment has no Android SDK. Only `domain/` was compiled and tested there. The Android
modules in BUILD 4 have **not** been compiled or run; the CI workflow is their first real check.

## Setup

1. GitHub App: permissions **Contents: read and write**, **Actions: read** (Metadata is automatic),
   **Enable Device Flow** on, webhook off, installable on **Any account**.
2. In this repository: Settings > Secrets and variables > Actions > **Variables**, add
   `POCKETCMS_GITHUB_CLIENT_ID` (the client ID, not a secret) and optionally
   `POCKETCMS_GITHUB_APP_SLUG` (the last part of `github.com/apps/<slug>`).
3. Run **Actions > Android CI**, download `pocketcms-debug-apk` and install it.
   The debug key is cached between runs. Uninstall once when if an update refuses to install. GitHub drops caches unused
   for 7 days; after that an update needs another uninstall, which deletes local drafts.

## In BUILD 2

- Sign in with GitHub device flow, automatic token refresh, disconnect
- Tokens encrypted with an Android Keystore AES-GCM key
- Add (search, private/public) and remove repositories
- Branch switching, folder browsing, file name search, read-only viewer with line numbers
- Recent commits and last sync time on Home
- Previously opened files readable offline (folder listings are not cached yet)

## In BUILD 3

- Visual mode: text, long text, switch, number, date picker, reorderable lists, nested objects
- Markdown body editing with basic formatting buttons
- Source mode (sora-editor, LGPL-2.1): line numbers, undo/redo, find, JSON format and validation
- Visual edits replace only the changed value; comments and unknown fields are kept
- Visual mode is turned off, with a reason, for TOML, invalid files, anchors/aliases and duplicate keys
- Autosaved local drafts, reopen, discard, notice when the remote file changed

No syntax highlighting yet. Markdown preview (CommonMark) and the image picker come in BUILD 6.

## In BUILD 4

- Changes tab: select files, line diff, commit message, confirmation, manual publish
- One commit per publish (Git Data API), fast-forward only
- Conflicts stop the whole publish; keep your version or GitHub's per file
- New file, rename/move (text files) and delete, all pending until published
- Commit history with changed files

Publishing to `.github/workflows/` is refused by GitHub, because the app has no Workflows permission.

## Not yet built

- Pages CMS (BUILD 5); media, previews, deployment status (BUILD 6)
- UI, Room and API integration tests, UI string resources, release signing (BUILD 7)

Limits: GitHub lists at most 1,000 entries per folder; files over 1 MB are not displayed.
