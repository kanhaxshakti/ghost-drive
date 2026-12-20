# Changelog

## 2.9.71 - 12 December 2026

First public source release. The APK attached to the release is the build the maintainer runs (versionCode 93).

Included in this version:

- Drive-style browser over Telegram Saved Messages: grid and list views, folders, stars, recent, search, multi-select, move/copy/rename, bin with 30-day clean-up.
- Video and audio player (Media3/ExoPlayer): resume, speed control, subtitles, skip previews, streaming quality choice.
- PDF reader that streams pages from Telegram instead of downloading the file first.
- Private links: share one file through a Telegram bot with per-link rules.
- Ghost AI chat and tools, on-device by default (Gemma 3n / Qwen 2.5 via MediaPipe GenAI), optional online API key.
- Web browser with a Rust ad-block engine (`adblock-rust`).
- Photo and video tools: trim, filters, upscale, subject segmentation.
- Camera backup, cache controls, biometric app lock, multiple accounts, 31 UI languages.

This repository is the source for that build. Credentials are not included; see the README for supplying your own Telegram API ID and hash.
