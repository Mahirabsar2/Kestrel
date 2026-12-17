# Kestrel

Kestrel is an Android AI-agent harness starter project. Its Android source bundle is stored as ordered Base64 chunks under `bundle/parts/`; GitHub Actions reassembles and extracts it before building.

## Build locally

Requirements: JDK 17 and Android SDK 34.

```sh
cat bundle/parts/* > KestrelProject.tar.gz
tar -xzf KestrelProject.tar.gz -C .
chmod +x gradlew
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Get the APK from GitHub

Open the **Actions** tab, select the latest successful **Android build** run, and download `kestrel-debug-apk`. Tagged builds are available from the **Releases** page.

## Create a release

```sh
git tag v0.1.0
git push origin v0.1.0
```

A tag beginning with `v` creates a release APK with a SHA-256 checksum.

## Install on your phone

Allow installs from the browser or file manager you used to download the APK, then open the APK. Debug APKs are not signed for the Play Store.

## Optional release signing

Create a keystore with `keytool`, base64-encode it (Linux: `base64 -w 0 kestrel-release.jks`), and add repository secrets `KESTREL_KEYSTORE_BASE64`, `KESTREL_KEYSTORE_PASSWORD`, `KESTREL_KEY_ALIAS`, and `KESTREL_KEY_PASSWORD`. Never commit the keystore or passwords. Without these secrets, release builds use the debug signing key and the workflow emits a warning.

## Privacy and known limits

Workspace and session data are stored locally. Model requests go only to the configured provider. This starter baseline does not yet deliver every advanced integration in the five-part design: local LiteRT inference is a placeholder, custom plugin installation and full MCP resources/prompts need further work, automation is intentionally limited and requires explicit Android Accessibility opt-in, and several management screens are basic shells. Android background execution is system-limited; SAF permissions may be revoked; local models need sufficient RAM; compaction and sub-agents consume provider tokens. The app does not provide arbitrary shell execution on the device and does not bypass CAPTCHA, login, payment, or device security checks.
