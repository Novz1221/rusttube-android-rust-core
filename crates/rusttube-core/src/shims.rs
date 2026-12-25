//! Minimal stand-ins for the desktop-only modules referenced by RustTube's core.
//! On Android there is no local HTTP proxy, yt-dlp subprocess launcher, second
//! instance IPC, or bundled GPUI asset pack: playback URLs go straight to Media3.

#[allow(dead_code)]
pub mod player {
    pub mod proxy {
        pub fn remember_vod_playlist(_master_url: &str, _text: String) {}

        pub fn local_url(url: &str, _content_length: Option<u64>, _mime: &str) -> String {
            url.to_string()
        }

        pub fn agent(_url: &str) -> ureq::Agent {
            ureq::Agent::config_builder().build().new_agent()
        }
    }

    pub mod shorts_preload {
        pub fn remember_master(_video_id: &str, _master_url: &str, _text: &str) {}
    }
}

#[allow(dead_code)]
pub mod downloads {
    pub const YTDLP_IOS: &str = "";

    pub fn retry_with_ios(_stderr: &str) -> bool {
        false
    }
}

#[allow(dead_code)]
pub mod links {
    pub fn process_alive(_pid: u32) -> bool {
        false
    }

    pub fn other_instance_running() -> bool {
        false
    }
}

#[allow(dead_code)]
pub mod assets {
    pub struct Assets;
    impl Assets {
        pub fn load(_path: &str) -> Option<Option<Vec<u8>>> {
            None
        }
    }
}
