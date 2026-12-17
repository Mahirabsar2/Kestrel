# Kestrel

Kestrel is an Android AI-agent harness for custom OpenAI-compatible and Anthropic-compatible model providers. It does not select or bundle a built-in hosted model; the user configures the provider endpoint, key, and model ID.

## Build requirements

- JDK 17
- Android SDK / compile SDK 34
- Gradle wrapper

Run:

    ./gradlew testDebugUnitTest
    ./gradlew lintDebug
    ./gradlew assembleRelease

The release APK is written to `app/build/outputs/apk/release/app-release.apk`. The CI workflow builds and uploads **only** the release APK; debug unit tests and lint do not package a debug APK.

## Get the release APK from GitHub

Open the Actions tab, select the latest successful **Android release** run, and download `kestrel-release-apk`. The workflow also publishes a SHA-256 checksum artifact. For tagged versions, use the Releases page.

## Create a release

    git tag v0.1.0
    git push origin v0.1.0

A tag beginning with `v` builds the release APK and attaches it with a SHA-256 checksum to a GitHub Release.

## Optional release signing

Create a keystore with `keytool`, base64-encode it, and add repository secrets:

- `KESTREL_KEYSTORE_BASE64`
- `KESTREL_KEYSTORE_PASSWORD`
- `KESTREL_KEY_ALIAS`
- `KESTREL_KEY_PASSWORD`

Never commit the keystore or passwords. Without all four secrets, the release variant is signed with the Android debug key. It installs as a release-variant APK but is not suitable for Play Store publishing or trusted long-term app updates. Configure a private release keystore before distributing updates to other users.

## Custom model providers

Open Providers from the drawer. Choose a provider preset or a blank custom OpenAI-compatible / Anthropic-compatible endpoint, enter the exact base URL, API key, and case-sensitive model ID, then use Test connection, Load models, or Run diagnosis. Provider presets are defaults; check your provider's documentation because endpoints and supported models change.

API keys are stored using Android's encrypted preference/key-store layer. Capability probing uses synthetic prompts and a dummy echo tool. The provider/model capability profile and fallback level are stored locally.

## Workspaces

Use the workspace chip in chat to open an existing folder through Android's system folder picker or create an app-private workspace. Kestrel stores persistable read/write access for a selected folder and offers a reconnect action if Android revokes it.

Workspace paths are relative to the selected root. Absolute paths, traversal segments, and sandbox symlink escapes are rejected. The default text-file limit is 2 MB. Built-in ignored folders include `.git`, `node_modules`, `build`, `dist`, and `.gradle`; `.gitignore` and `.kestrelignore` are also consulted.

## Instruction files

Kestrel discovers common instruction files, including:

- `CLAUDE.md`, `CLAUDE.local.md`, `AGENTS.md`, `KESTREL.md`, `HARNESS.md`, and `GEMINI.md`
- `.cursorrules`, `.cursor/rules/*.mdc`, `.windsurfrules`, `.clinerules`, and `CONVENTIONS.md`
- `.github/copilot-instructions.md` and `.kestrel/instructions/*.md`

The loader supports relative `@path.md` imports, a maximum depth of five, cycle checks, nested-folder activation, and a default active-instruction budget of about 6,000 tokens. Health checks report empty or oversized instruction files, broken imports, and possible secrets by path and line number; matched secret values are masked.

## Skills, commands, notes, and memory

Skills use `.kestrel/skills/<name>/SKILL.md`; custom slash-command templates live in `.kestrel/commands/*.md` or `.claude/commands/*.md`. The built-in Notes plugin stores notes on-device. Memory supports user, workspace, and session scopes with a local index.

## Permissions, hooks, checkpoints, and schedules

Permission modes include Ask every time, Auto-approve READ, Auto-approve READ and WRITE, and Plan (READ only). External and dangerous tool risks always require a fresh approval. File writes and edits can create checkpoints; undo restores previous file contents or removes a file created by the checkpointed operation. Hooks can block, require approval, or notify. Daily and weekly scheduled tasks are plan-only.

## Current scope

This README describes the supported implementation in this source snapshot. It does not claim parity with every feature in the full Kestrel specification. Before distributing this APK, validate every enabled feature against the specification and configure release signing. Device automation and external-server integrations must remain opt-in and approval-gated; the app must never automate around CAPTCHAs, login verification, payment confirmation, or device-integrity checks.

## Privacy

No analytics or telemetry are included. Provider traffic goes only to the endpoint selected in Providers. API keys are stored encrypted. Workspace folders are never deleted by Kestrel's app-data reset.
