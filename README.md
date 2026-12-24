# PocketCMS

Native Android CMS for GitHub-hosted websites. **Current state: BUILD 1 (foundation).**

## Verification status

The Android build has **not** been compiled or run yet: the authoring environment had no Android SDK
and no access to Google Maven or Maven Central. Only the pure Kotlin code in `domain/` was compiled and
tested there. BUILD 1 counts as complete once the CI workflow passes and the APK runs on a device.

## Get the APK

1. Create an empty GitHub repository and push this folder to it (keep `.github/`).
2. Open **Actions > Android CI**.
3. Download the `pocketcms-debug-apk` artifact, unzip it, and install the APK
   (allow "Install unknown apps" for your browser or file manager).

Debug APKs from different CI runs may be signed with different keys. If an update fails to install,
uninstall the old one first (this deletes its local data).

## Local build

Android Studio with JDK 17 and Android SDK 36:

    ./gradlew test lintDebug :app:assembleDebug

## In BUILD 1

- Multi-module Clean Architecture + MVVM, Hilt, Navigation Compose
- Material 3 theme: light, dark, system
- Room schema v1 (all 11 entities), no destructive migration
- DataStore settings, including the GitHub App client ID
- Dashboard and project selector, with opt-in, labelled sample data
- Bottom bar on phones, navigation rail from 600dp
- Android backup disabled
- Debug APK workflow

## Not yet built

- GitHub sign-in, repositories, files (BUILD 2). The seven provider interfaces are contracts only.
- Editor and drafts UI (BUILD 3); publishing (BUILD 4); Pages CMS (BUILD 5); media (BUILD 6)
- Token encryption (arrives with the first token, BUILD 2)
- Content and Media tabs are hidden until they work
- UI strings are not yet in resources
- Room, DataStore and UI tests; release-signing workflow (BUILD 7)

After the first CI build, commit the generated `core/database/schemas/` JSON; it is the baseline for migration tests.
The library versions in `gradle/libs.versions.toml` are a conservative stable set, not necessarily the newest.

## GitHub App (needed for BUILD 2)

Register a GitHub App with repository permissions **Metadata: read**, **Contents: read and write**,
**Actions: read**. Do not add Workflows permission. Paste the client ID (not the secret) into Settings.
**Open design decision for BUILD 2.** GitHub's documentation (checked December 2026) marks `client_secret`
as required in the web application flow even when PKCE is used. That conflicts with "no secret in the APK"
and "no backend". Proposed: use GitHub's device flow, which needs only the client ID. The user enters a
short code on github.com in the browser. Enable "Device Flow" in the GitHub App settings.
