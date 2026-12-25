# RustTube for Android — Rust core + two UI flavors

Android port of [RustTube](https://github.com/amitskr/RustTube) (v1.4.1) that
keeps YouTube extraction, SQLite storage, SponsorBlock, DeArrow, Return YouTube
Dislike, and the QuickJS challenge solver in **Rust** (`librusttube_core.so`).
No browser, no WebView, no NewPipeExtractor.

Two APKs are built per run:

| Flavor | Folder | UI | minSdk | Notes |
|---|---|---|---|---|
| **RustTube (Full)** | `android/` | StreamTube Jetpack Compose (YouTube-style) | 26 (Android 8.0) | ~11 MB, full features |
| **RustTube Lite** | `android-lite/` | Plain Android Views ("old-school") | **21 (Android 5.0)** | **~4.1 MB**, H.264 + 720p cap + adaptive HLS, no Compose |

Lite calls `NativeCore.configureLite()` to force H.264 (hardware decode on old
SoCs) and cap default quality at 720p; playback prefers adaptive HLS so weak
connections / old decoders do not buffer.

## Layout

```
Cargo.toml                         # Rust workspace
crates/rusttube-core/              # RustTube upstream core via #[path] + JNI exports
crates/gpui-kit-stub/              # no-op stub for upstream i18n.rs
android/                           # StreamTube Compose UI + Media3 player
  app/src/main/java/dev/rusttube/core/NativeCore.kt          # JNI declarations
  app/src/main/java/com/streamtube/app/data/YouTubeRepository.kt  # Rust-backed data layer
  app/src/main/jniLibs/arm64-v8a/librusttube_core.so         # produced by CI
android-lite/                      # earlier minimal Android Views shell (reference)
.github/workflows/android.yml      # builds .so + APK on GitHub Actions (arm64-v8a, API 26+)
upstream/                          # local reference checkout of RustTube v1.4.1 (not committed)
```

## What is Rust-backed vs Kotlin

- **Rust (`librusttube_core.so`)**: Home / For You, Search + filters + suggestions +
  continuation, Shorts feed, subscriptions feed, Watch info, stream formats +
  captions, channel, playlist, SponsorBlock segments, DeArrow branding, RYD votes,
  SQLite history / resume / subscriptions / local playlists, TV-code sign-in.
- **Kotlin (StreamTube UI)**: Compose screens, Material You theme, Media3/ExoPlayer
  playback, PiP, mini-player, background `MediaSessionService`, comments sheet,
  downloads, browser-session sign-in. Comments/engagement and the Kotlin
  `data/innertube/*` helpers are still used for authenticated posting; they will
  be delegated to Rust core in later iterations.

Every JNI call returns `{ "ok": true, "data": ... }` or
`{ "ok": false, "error": "..." }`. All native calls are blocking and run on
`Dispatchers.IO`.

## Build (GitHub only)

Push to GitHub; `.github/workflows/android.yml` checks out RustTube at pinned
commit `d9841c4f...` (v1.4.1), builds `librusttube_core.so` with `cargo ndk`,
runs `./gradlew assembleDebug`, and uploads `app-debug.apk` as an artifact
(also attached to `v*` tag releases). Nothing is compiled on the phone.

### Local checkout for editing

```bash
git clone https://github.com/amitskr/RustTube.git upstream   # v1.4.1 / d9841c4f
```
