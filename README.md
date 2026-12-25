# RustTube for Android — Rust core + thin Android shell

A lightweight Android port of [RustTube](https://github.com/amitskr/RustTube) (v1.4.1):
all YouTube/Innertube extraction, SQLite storage, SponsorBlock, DeArrow, Return
YouTube Dislike, and the QuickJS challenge solver stay in **Rust** as a single
`librusttube_core.so`. A small **Kotlin + Android Views + Media3 (ExoPlayer)**
shell handles the screen, player, PiP, and lock-screen/media-button controls.

No GPUI, no Jetpack Compose, no WebView, no Chromium.

## Layout

```
Cargo.toml                         # Rust workspace
crates/rusttube-core/
  src/lib.rs                       # includes RustTube's upstream core by #[path]
  src/shims.rs                     # desktop-only stubs (proxy, yt-dlp, links, assets)
  src/dto.rs                       # Serialize DTOs crossing JNI
  src/jni.rs                       # Java_dev_rusttube_core_NativeCore_* exports
android/
  app/src/main/java/dev/rusttube/core/NativeCore.kt   # JNI declarations
  app/src/main/java/dev/rusttube/android/            # MainActivity, WatchActivity, PlaybackService, ...
  app/src/main/res/                                  # plain Views layouts
.github/workflows/android.yml      # builds .so + APK on GitHub Actions (arm64-v8a, API 26+)
upstream/                          # local reference checkout of RustTube v1.4.1 (not committed)
```

Every JNI call returns a JSON envelope:

```json
{ "ok": true,  "data": { ... } }
{ "ok": false, "error": "..." }
```

## MVP implemented

- Home (account: personal feed; signed out: `recommend::for_you` + local history),
  Search + filters + suggestions + continuation, Shorts feed, Subscriptions feed
  + local channel refresh, Watch info, Comments, Channel, Playlist
- Stream extraction (`streams::get_streams`) → formats + captions passed as JSON
  to ExoPlayer (progressive/muxed, merged video+audio, or HLS for live)
- SponsorBlock auto-skip, DeArrow titles, Return YouTube Dislike counts
- Local SQLite history, resume position, watch progress, search history,
  subscriptions, local playlists
- TV-code sign-in (`startLogin` / `pollLogin` / `signOut`)
- Background playback via `PlaybackService` with `MediaSessionCompat`,
  lock-screen controls, and Picture-in-Picture

## Build (GitHub only)

Push this repository to GitHub — `.github/workflows/android.yml` runs on every
push to `main`, on `v*` tags, and on manual dispatch. It checks out RustTube at
pinned commit `d9841c4f...` (v1.4.1), compiles `librusttube_core.so` with
`cargo ndk` for `arm64-v8a` / API 26, assembles a debug-signed APK with Gradle,
and uploads `app-debug.apk` as an artifact (and attaches it to tag releases).

Nothing needs to be compiled on the phone.

### Local checkout for editing

```bash
git clone https://github.com/amitskr/RustTube.git upstream   # v1.4.1 / d9841c4f
```

## Roadmap / not yet in the shell

- Captions UI and quality/codec/speed selector
- Comments, channel, and playlist screens (core endpoints already exposed)
- Downloads, imports/exports, content filters UI, proxies
- 32-bit / x86_64 ABIs, release signing keystore
