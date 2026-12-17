# Kestrel

Kestrel is an Android AI chat and local-workspace app for user-configured OpenAI-compatible and Anthropic-compatible model endpoints. It has no bundled cloud model; you provide the endpoint, key, and model ID.

## Build requirements

- JDK 17
- Android SDK / compile SDK 34
- Gradle wrapper

Run the following commands:

    ./gradlew testDebugUnitTest
    ./gradlew lintDebug
    ./gradlew assembleDebug

The debug APK is written to app/build/outputs/apk/debug/app-debug.apk.

## Get the APK from GitHub

Open the Actions tab, open the latest successful Android build run, and download the kestrel-debug-apk artifact. For tagged versions, use the Releases page.

## Create a release

    git tag v0.1.0
    git push origin v0.1.0

A tag beginning with v builds a release APK and attaches a SHA-256 checksum.

## Optional release signing

Create a keystore with keytool, base64-encode it, and add repository secrets:

- KESTREL_KEYSTORE_BASE64
- KESTREL_KEYSTORE_PASSWORD
- KESTREL_KEY_ALIAS
- KESTREL_KEY_PASSWORD

Never commit the keystore or passwords. Without these secrets, the workflow signs with the debug key and prints a warning. Debug-key builds are not suitable for Play Store distribution.

## Custom model providers

Open Providers from the drawer. Choose a provider preset or a blank custom OpenAI-compatible / Anthropic-compatible endpoint, enter the exact base URL, API key, and case-sensitive model ID, then use Test connection, Load models, or Run diagnosis. Provider presets are defaults; check your provider's current documentation because endpoints and supported models can change.

API keys are stored using Android's encrypted preference/key-store layer. Capability probing uses synthetic prompts and a dummy echo tool. The profile and fallback level are stored per provider/model. If native tools are not available, Kestrel can use the text tool protocol when its probe succeeds; otherwise it falls back to chat-only mode.

## Workspaces

Use the workspace chip in chat to open an existing folder through Android's system folder picker or create an app-private workspace. Kestrel stores persistable read/write access for a selected folder and offers a reconnect action if Android revokes it.

Workspace paths are relative to the selected root. Absolute paths, traversal segments, and sandbox symlink escapes are rejected. The default text-file limit is 2 MB. Built-in ignored folders include .git, node_modules, build, dist, and .gradle; .gitignore and .kestrelignore are also consulted.

## Instruction files

Kestrel discovers common instruction files, including:

- CLAUDE.md, CLAUDE.local.md, AGENTS.md, KESTREL.md, HARNESS.md, and GEMINI.md
- .cursorrules, .cursor/rules/*.mdc, .windsurfrules, .clinerules, and CONVENTIONS.md
- .github/copilot-instructions.md and .kestrel/instructions/*.md

The loader supports relative @path.md imports, a maximum depth of five, cycle checks, nested-folder activation, and a default active-instruction budget of about 6,000 tokens. Health checks report empty or oversized instruction files, broken imports, and possible secrets by path and line number; matched secret values are masked.

## Skills and commands

Skills use .kestrel/skills/<name>/SKILL.md with name and description frontmatter. The app also discovers Claude-compatible .claude/skills/ and agent .agents/skills/ folders.

Custom slash-command templates live in .kestrel/commands/*.md or .claude/commands/*.md. They support description, argument-hint, $ARGUMENTS, and $1 through $9. The Skills and Commands screens include starter examples.

## Local plugins and memory

The built-in Notes plugin saves, searches, lists, and deletes notes on the device. Memory supports user, workspace, and session scopes, with local search and a capped index. The agent can use local memory tools subject to the permission manager.

## Permissions, hooks, checkpoints, and schedules

Permission modes include Ask every time, Auto-approve READ, Auto-approve READ and WRITE, and Plan (READ only). File writes and edits can create checkpoints; undo restores the previous file contents or removes a file created by the checkpointed operation. Checkpoints are capped at 20 items and 20 MB per session.

Before-tool and after-tool hooks can block, require approval, or notify. Daily and weekly schedules run as Plan-only text tasks, save their result as a session, and post a notification. Background tasks do not execute tools.

## Safety and integration limits in this distributable build

This APK is intentionally local/provider-only. It does not include MCP server connections, arbitrary remote-service tool execution, or AccessibilityService control of other apps. The agent loop rejects EXTERNAL and DANGEROUS tool risks before they can run.

The built-in Notes plugin and workspace tools operate on local data. Model requests go only to the endpoint the user configured.

## Known implementation limits

- Local LiteRT-LM model loading is not bundled.
- Selected attachments are not yet passed as image/file parts to the model request pipeline.
- Some provider probes (vision, JSON mode, temperature, and alternate token-field retries) remain untested until those request fields are exposed.
- The chat UI still lacks complete session search/grouping, export/import, markdown rendering, message actions, full crash-resume flow, and complete four-language coverage for every recent label.
- Third-party plugin archive installation is not enabled.
- Scheduled tasks are Plan-only; Android may delay WorkManager jobs due to battery and background execution limits.
- No arbitrary shell execution on the device is provided.
- SAF permissions can be revoked by Android or the user. Reconnect the workspace when prompted.
- Sub-agents and compaction consume provider tokens when enabled.

## Privacy

No analytics or telemetry are included. Provider traffic goes only to the endpoint selected in Providers. API keys are stored encrypted. Workspace folders are never deleted by Kestrel's app-data reset.
