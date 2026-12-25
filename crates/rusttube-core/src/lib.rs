//! RustTube's platform-independent core compiled as an Android JNI shared library.
//!
//! The upstream RustTube checkout (at `../../upstream`, pinned to v1.4.1 in CI)
//! is included by path so bug fixes and new YouTube clients flow in without
//! duplicating ~12k lines of Rust. Only thin shims replace desktop-only modules
//! (local stream proxy, yt-dlp, second-instance IPC, GPUI assets, GPUI locale).

#[path = "../../../upstream/src/api/mod.rs"]
pub mod api;
#[path = "../../../upstream/src/i18n.rs"]
pub mod i18n;
#[path = "../../../upstream/src/incognito.rs"]
pub mod incognito;
#[path = "../../../upstream/src/perf.rs"]
pub mod perf;
#[path = "../../../upstream/src/store.rs"]
pub mod store;
#[path = "../../../upstream/src/feed.rs"]
pub mod feed;
#[path = "../../../upstream/src/recommend.rs"]
pub mod recommend;
#[path = "../../../upstream/src/import.rs"]
pub mod import;
#[path = "../../../upstream/src/locale.rs"]
pub mod locale;

pub mod dto;
pub mod jni;
pub mod shims;

// Upstream core modules refer to these desktop-only paths at the crate root.
pub use shims::{assets, downloads, links, player};

/// `i18n::apply_component_locale()` calls into GPUI's component library on
/// desktop; the Android shell has its own strings and needs no-op.
pub mod gpui_kit {
    pub mod component {
        pub fn set_locale(_code: &str) {}
    }
}
