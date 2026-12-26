# PocketCMS

Native Android CMS for GitHub-hosted websites. **Current state: BUILD 6 plus generic .pages.yml support (0.7.0).**

## 1.1.2

- Home: the site address is edited inside the header card, with Save and Cancel. Buttons read "Add site address" or "View site", "Edit Site URL" (only once saved) and "Refresh".
- Not yet compiled or tried on a device.

## 1.1.1

- The image selector now also appears on the new entry and "Add item" forms; one shared selector replaces the editor-only one.
- Image lists saved as an empty value (`screenshots: ''`) are shown as lists and become real lists when the first image is added.
- Not yet compiled or tried on a device.

## 1.1.0

- Image fields, image lists (screenshots) and the Body image button open a selector: browse the phone (multiple files for lists) or pick an image already on the site.
- Files from the phone are staged as pending uploads and publish only from Changes. Existing images are never overwritten.
- Fixed the 1.0.0 build error in the Home screen (1.0.1).
- Limits: 5 MB per image; no thumbnails in the selector; Not yet compiled or tried on a device.

## 1.0.0 (BUILD 7)

- Redesigned screens: brand colours, cards, Home shortcuts, readable titles, sticky editor bar
- Signed release APK in CI when the secrets `POCKETCMS_KEYSTORE_BASE64`, `POCKETCMS_KEYSTORE_PASSWORD`,
  `POCKETCMS_KEY_ALIAS` and `POCKETCMS_KEY_PASSWORD` are set
- Not done: UI, Room and API integration tests; on-screen text is not yet in string resources

## Verification status

The authoring environment has no Android SDK. Only `domain/` was compiled and tested there. The Android
modules in BUILD 6 have **not** been compiled or run; the CI workflow is their first real check.

## Setup

1. GitHub App: permissions **Contents: read and write**, **Actions: read** (Metadata is automatic),
   **Enable Device Flow** on, webhook off, installable on **Any account**.
2. In this repository: Settings > Secrets and variables > Actions > **Variables**, add
   `POCKETCMS_GITHUB_CLIENT_ID` (the client ID, not a secret) and optionally
   `POCKETCMS_GITHUB_APP_SLUG` (the last part of `github.com/apps/<slug>`).
3. Run **Actions > Android CI**, download `pocketcms-debug-apk` and install it.
   The debug key is cached between runs. Uninstall once if an update refuses to install. GitHub drops caches unused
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

## In BUILD 5 and 6

- Content tab from `.pages.yml`: collections, single files, new-entry forms, add to list files
- Duplicate any text file as a new one
- Editing uses your labels, dropdowns and image pickers; long block text is editable
- Works from any .pages.yml: groups, components, blocks, nested lists, selects, references
- Add or remove records at any depth, and add configured fields a file is missing
- Media tab: image grid, upload (5 MB), replace, delete, copy paths; all pending until published
- Image picker in the editor, Markdown preview, website link, GitHub Actions run status
- Folder listings and opened files are cached for offline use

## Not yet built

- Pages CMS hosted API (token connection, API media/content calls, configured actions)
- TOML and JSON/TOML front matter: Source mode only
- Pages CMS `actions`, `settings`, `i18n`; field min/max/pattern validation
- Reference templates other than {path} and {name} are typed by hand
- List-of-object fields in the new-entry form (add them in Source mode)
- WorkManager background sync; pending uploads are kept locally and sent only when you publish
- SVG and animated GIF rendering; per-file upload progress
- UI, Room and API integration tests, UI string resources, release signing (BUILD 7)

Limits: GitHub lists at most 1,000 entries per folder; files over 1 MB are not displayed.
