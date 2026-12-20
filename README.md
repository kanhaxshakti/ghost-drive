# Ghost Drive

Ghost Drive is an Android file manager that uses your own Telegram account as the storage backend. Files you save in Telegram's **Saved Messages** show up in a Google-Drive-style grid: folders, thumbnails, search, a video player, a PDF reader and share links.

Everything stays in your Telegram account. There is no Ghost Drive account, no Ghost Drive server holding your files, and no analytics.

> **Unofficial.** Ghost Drive is an independent app. It is not made by, endorsed by, or supported by Telegram. It talks to Telegram through the official TDLib client library with an API ID that you supply.

## What it does

- **Drive-style browser** over your Telegram Saved Messages: grid and list views, folders, stars, recent files, search, multi-select, move/copy/rename, bin with 30-day clean-up.
- **Built-in player** for video and audio (Media3/ExoPlayer): resume, speed control, subtitle side-loading, skip previews, quality selection for streaming.
- **PDF reader** that streams pages from Telegram (PdfRenderer) instead of downloading the whole file first.
- **Private links**: share one file through a Telegram bot with rules (one person or @username, expiry, view-only).
- **Ghost AI**, on-device by default (MediaPipe GenAI with Gemma 3n / Qwen 2.5, downloaded once from public Hugging Face links). You can also point it at your own online API key.
- **Web browser** with a network-level ad blocker (Rust engine built on `adblock-rust`, MPL-2.0).
- **Photo/video tools**: trimming, filters, upscaling (TFLite Real-ESRGAN), on-device subject segmentation.
- **Camera backup**, cache and storage controls, biometric app lock, multiple accounts, 31 UI languages.

## Requirements

- Android 8.0 (API 26) or newer, arm64 device.
- Your own Telegram account.
- **Your own Telegram API ID and API hash** from [my.telegram.org](https://my.telegram.org) -> "API development tools". This repository ships no credentials; the app asks for them at first launch if none are built in.

## Build

Requirements: JDK 17, Android SDK Platform 34, and the Android build tools.

```bash
git clone https://github.com/kanhaxshakti/ghost-drive.git
cd ghost-drive
./gradlew assembleDebug      # app/build/outputs/apk/debug/
```

To bake your own Telegram credentials into the APK, put them in `local.properties` (never committed):

```properties
GD_API_ID=1234567
GD_API_HASH=0123456789abcdef0123456789abcdef
# optional: your own share bot, must be a valid bot username ending in "bot"
GD_SHARE_BOT=YourShareBot
```

Without `GD_API_ID` / `GD_API_HASH` the build still works: the login screen asks the person for their own `api_id` / `api_hash`.

A release build needs a signing key. Put `ghost.jks` in `keystore/` with a `keystore/keystore.properties` (`GD_STORE_FILE`, `GD_STORE_PASSWORD`, `GD_KEY_ALIAS`, `GD_KEY_PASSWORD`), or pass those four as environment variables. No key or password is included in this repository.

### Tests

```bash
./gradlew testDebugUnitTest
```

Unit tests run on the JVM with Robolectric and need no device. Instrumented tests (`app/src/androidTest`) need a device or emulator.

## Download

Releases are on the [Releases](../../releases) page. `v2.9.71` is the first public source release; the APK attached to it is the build the maintainer runs.

## Privacy

Your files, your Telegram session, the index, settings and AI chat history stay on your phone and in your own Telegram account. See `app/src/main/assets/legal/app_privacy.md` for the full policy, including the one optional server component (Private links, which stores only link metadata, never file contents).

## License

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE) for the third-party components and their licenses.
