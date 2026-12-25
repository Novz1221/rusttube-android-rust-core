//! Android shell has its own locale handling; upstream `i18n.rs` calls
//! `gpui_kit::component::set_locale(...)` which is a no-op here.

pub mod component {
    pub fn set_locale(_code: &str) {}
}
