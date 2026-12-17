# Kestrel

Kestrel is an Android AI-agent harness. The complete Android Studio project is stored in this repository as a compressed source bundle under `bundle/archive/`; GitHub Actions extracts it and builds the APK without requiring Android Studio on your computer.

## Build locally

Requirements: JDK 17 and Android SDK 34.

```sh
cat bundle/archive/* > KestrelProject.tar.gz
gzip -t KestrelProject.tar.gz
tar -xzf KestrelProject.tar.gz -C .
chmod +x gradlew
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Get the APK from GitHub

Open the **Actions** tab, open the latest successful **Android build** run, and download `kestrel-debug-apk`. For tagged versions, use the **Releases** page.

## Create a release

```sh
git tag v0.1.0
git push origin v0.1.0
```

A tag beginning with `v` builds a release APK and attaches a SHA-256 checksum.

## Install on your phone

Allow installs from the browser or file manager you used to download the APK, then open the APK. Debug APKs are not signed for the Play Store.

## Optional release signing

Create a keystore with `keytool`, base64-encode it (Linux: `base64 -w 0 kestrel-release.jks`), and add repository secrets `KESTREL_KEYSTORE_BASE64`, `KESTREL_KEYSTORE_PASSWORD`, `KESTREL_KEY_ALIAS`, and `KESTREL_KEY_PASSWORD`. Never commit the keystore or passwords. Without these secrets, the workflow uses the debug signing key and prints a warning.

## Workspaces and project files

Choose a workspace using Android's system folder picker; Kestrel asks for persistable read/write permission. An app-private workspace is also available. Recognized instruction files include `CLAUDE.md`, `CLAUDE.local.md`, `AGENTS.md`, `KESTREL.md`, `HARNESS.md`, `GEMINI.md`, `.cursorrules`, `.cursor/rules/*.mdc`, `.github/copilot-instructions.md`, `.windsurfrules`, `.clinerules`, and `CONVENTIONS.md`. Custom file roles and folder-level instruction discovery are handled by the workspace layer.

## Skills, commands, plugins, MCP, and memory

Skills are Markdown `SKILL.md` files with `name` and `description` frontmatter. Commands live in `.kestrel/commands/` and can use `$ARGUMENTS` and `$1`–`$9`. The sample Notes plugin stores notes locally. MCP secrets belong in encrypted settings, not plaintext config files. Memories use Markdown frontmatter with `name`, `type`, and `description`.

## Sub-agents and automation

Sub-agents are read-only by default and limited to two nesting levels. Accessibility automation is optional and requires enabling the Android AccessibilityService in system settings. Kestrel must stop at CAPTCHAs, login verification, payment confirmation, and security prompts.

## Languages and accessibility

English, Bangla, Arabic (RTL), and Hindi resources are included. The language picker uses Android per-app locale APIs. Accessibility controls are intended to have TalkBack labels and large touch targets.

## Known limits

This repository contains a working starter baseline, not a complete implementation of every advanced item in the five-part specification. Local LiteRT inference remains a placeholder until a compatible LiteRT-LM runtime and model are supplied. Advanced MCP resource/prompt flows, true provider SSE streaming, the full tool catalog, several management screens, and the complete phone automation loop require further development. There is no arbitrary shell tool. Android can restrict background work; Accessibility needs explicit opt-in; local models need enough RAM; compaction and sub-agents use provider tokens; and SAF permissions can be revoked.

## Privacy

No analytics or telemetry are included. Model traffic goes only to the provider configured by the user. API keys are stored through AndroidX encrypted preferences. Workspace folders are never deleted by the app's delete-data action.
