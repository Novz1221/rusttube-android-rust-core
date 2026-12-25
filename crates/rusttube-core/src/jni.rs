//! JNI bridge: every call returns a JSON envelope:
//!   { "ok": true,  "data": <value> }
//!   { "ok": false, "error": "<message>" }
//! Blocking network calls must be made off the Android main thread by Kotlin.

use crate::api::{auth, innertube, jsc, services, streams, types, types::VideoItem};
use crate::dto::{self, FilterDto};
use crate::{feed, recommend, store};
use anyhow::{Result, anyhow};
use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use serde::Serialize;
use serde_json::{Value, json};
use std::panic::{AssertUnwindSafe, catch_unwind};

fn arg(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|v| v.into()).unwrap_or_default()
}

fn envelope(res: Result<Value>) -> Value {
    match res {
        Ok(data) => json!({ "ok": true, "data": data }),
        Err(e) => json!({ "ok": false, "error": format!("{e:#}") }),
    }
}

fn reply(env: &mut JNIEnv, res: Result<Value>) -> jstring {
    let body = envelope(res).to_string();
    env.new_string(body)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn call<F>(env: &mut JNIEnv, f: F) -> jstring
where
    F: FnOnce() -> Result<Value>,
{
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(res) => reply(env, res),
        Err(panic) => {
            let msg = panic
                .downcast_ref::<String>()
                .cloned()
                .or_else(|| panic.downcast_ref::<&str>().map(|s| (*s).to_string()))
                .unwrap_or_else(|| "rust panic".to_string());
            reply(env, Err(anyhow!("rust panic: {msg}")))
        }
    }
}

fn json_of<T: Serialize>(v: T) -> Result<Value> {
    Ok(serde_json::to_value(v)?)
}

fn parse_filter(raw: &str) -> Result<innertube::SearchFilter> {
    if raw.trim().is_empty() || raw.trim() == "{}" {
        return Ok(Default::default());
    }
    let dto: FilterDto = serde_json::from_str(raw)?;
    Ok(dto.into())
}

fn parse_video(raw: &str) -> Result<VideoItem> {
    Ok(serde_json::from_str(raw)?)
}

/// Warm the stream cache for the first items of a feed so tapping a video
/// starts playback immediately. Runs on a detached Rust thread.
fn prefetch_first(page: &types::Page, count: usize) {
    for item in page.items.iter().take(count) {
        if let types::Item::Video(v) = item {
            streams::prefetch(&v.id);
        }
    }
}

fn skip_categories() -> Vec<String> {
    let s = store::settings_snapshot();
    if !s.sponsorblock {
        return Vec::new();
    }
    s.sb_actions
        .iter()
        .filter(|(_, action)| action.as_str() == "skip")
        .map(|(cat, _)| cat.clone())
        .collect()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_init(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
) -> jstring {
    let dir = arg(&mut env, &data_dir);
    call(&mut env, move || {
        if dir.is_empty() {
            return Err(anyhow!("empty data directory"));
        }
        // store::data_dir() caches this on first use, so set it before store::init().
        // SAFETY: called once from Kotlin before any Rust threads start.
        unsafe { std::env::set_var("RUSTTUBE_DATA_DIR", &dir) };
        store::init();
        Ok(json!({ "version": env!("CARGO_PKG_VERSION"), "data_dir": dir }))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_version(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || Ok(json!({ "version": env!("CARGO_PKG_VERSION") })))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_home(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || {
        let page = if auth::signed_in() {
            auth::home().unwrap_or_else(|_| {
                let v = innertube::browse("FEwhat_to_watch", None).unwrap_or(Value::Null);
                innertube::collect_items(&v)
            })
        } else {
            let mut items = recommend::for_you();
            if items.is_empty() {
                let v = innertube::browse("FEwhat_to_watch", None)?;
                items = innertube::collect_items(&v).items;
            }
            types::Page { items, continuation: None }
        };
        prefetch_first(&page, 2);
        json_of(dto::PageDto::from(page))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_subscriptionFeed(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || {
        let page = if auth::signed_in() {
            auth::subscriptions_feed()?
        } else {
            let (videos, _) = feed::cached_feed(None);
            types::Page {
                items: videos.into_iter().map(types::Item::Video).collect(),
                continuation: None,
            }
        };
        prefetch_first(&page, 2);
        json_of(dto::PageDto::from(page))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_refreshSubscriptions(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || {
        let (videos, failed) = feed::refresh(None, |_, _| {});
        Ok(json!({ "count": videos.len(), "failed": failed }))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_search(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
    filter_json: JString,
) -> jstring {
    let q = arg(&mut env, &query);
    let raw_filter = arg(&mut env, &filter_json);
    call(&mut env, move || {
        let filter = parse_filter(&raw_filter)?;
        store::search_history_add(&q);
        json_of(dto::PageDto::from(innertube::search(&q, &filter)?))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_searchContinue(
    mut env: JNIEnv,
    _class: JClass,
    token: JString,
) -> jstring {
    let token = arg(&mut env, &token);
    call(&mut env, move || {
        json_of(dto::PageDto::from(innertube::search_continue(&token)?))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_suggestions(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
) -> jstring {
    let q = arg(&mut env, &query);
    call(&mut env, move || json_of(innertube::suggestions(&q)?))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_resolveUrl(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let raw = arg(&mut env, &input);
    call(&mut env, move || {
        let r = innertube::parse_youtube_url(&raw)
            .ok_or_else(|| anyhow!("invalid YouTube URL"))
            .or_else(|_| innertube::resolve_url(&raw))?;
        let (kind, id) = match r {
            innertube::ResolvedUrl::Video(id) => ("video", id),
            innertube::ResolvedUrl::Channel(id) => ("channel", id),
            innertube::ResolvedUrl::Playlist(id) => ("playlist", id),
        };
        json_of(dto::ResolvedUrlDto { kind: kind.to_string(), id })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_watchInfo(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let id = arg(&mut env, &video_id);
    call(&mut env, move || {
        json_of(dto::WatchDto::from(innertube::watch_page(&id, None)?))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_streams(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let id = arg(&mut env, &video_id);
    call(&mut env, move || {
        json_of(dto::StreamsDto::from(streams::get_streams(&id)?))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_comments(
    mut env: JNIEnv,
    _class: JClass,
    token: JString,
) -> jstring {
    let token = arg(&mut env, &token);
    call(&mut env, move || {
        json_of(dto::CommentsDto::from(innertube::comments(&token)?))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_shorts(
    mut env: JNIEnv,
    _class: JClass,
    token: JString,
    seed: JString,
) -> jstring {
    let t = arg(&mut env, &token);
    let s = arg(&mut env, &seed);
    call(&mut env, move || {
        let (videos, next) = innertube::shorts_feed(
            (!t.is_empty()).then_some(t.as_str()),
            (!s.is_empty()).then_some(s.as_str()),
        )?;
        json_of(dto::PageDto {
            items: videos.into_iter().map(types::Item::Video).collect(),
            continuation: next,
        })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_channel(
    mut env: JNIEnv,
    _class: JClass,
    channel_id: JString,
    tab_params: JString,
) -> jstring {
    let id = arg(&mut env, &channel_id);
    let t = arg(&mut env, &tab_params);
    call(&mut env, move || {
        json_of(dto::ChannelDto::from(
            innertube::channel(&id, (!t.is_empty()).then_some(t.as_str()))?,
        ))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_playlist(
    mut env: JNIEnv,
    _class: JClass,
    playlist_id: JString,
) -> jstring {
    let id = arg(&mut env, &playlist_id);
    call(&mut env, move || {
        json_of(dto::PlaylistDto::from(innertube::playlist(&id)?))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_sponsorSegments(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let id = arg(&mut env, &video_id);
    call(&mut env, move || {
        let cats = skip_categories();
        if cats.is_empty() {
            return json_of(Vec::<dto::SegmentDto>::new());
        }
        let server = store::settings_snapshot().sponsorblock_server.clone();
        let segs = services::sponsor_segments(&id, &server, &cats)?;
        json_of(segs.into_iter().map(|s| dto::SegmentDto {
            category: s.category, action: s.action, start: s.start, end: s.end,
        }).collect::<Vec<_>>())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_dearrowBranding(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let id = arg(&mut env, &video_id);
    call(&mut env, move || {
        json_of(services::dearrow_branding(&id).map(|b| dto::BrandingDto {
            title: b.title, thumbnail_time: b.thumbnail_time,
        }))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_rydVotes(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let id = arg(&mut env, &video_id);
    call(&mut env, move || {
        let v = services::ryd_votes(&id)?;
        json_of(dto::VotesDto { likes: v.likes, dislikes: v.dislikes })
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_subscriptions(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || json_of(store::subscriptions()))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_subscribe(
    mut env: JNIEnv,
    _class: JClass,
    channel_id: JString,
    name: JString,
    avatar: JString,
) -> jstring {
    let id = arg(&mut env, &channel_id);
    let name = arg(&mut env, &name);
    let avatar = arg(&mut env, &avatar);
    call(&mut env, move || {
        store::subscribe(&id, &name, (!avatar.is_empty()).then_some(avatar.as_str()));
        Ok(Value::Null)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_unsubscribe(
    mut env: JNIEnv,
    _class: JClass,
    channel_id: JString,
) -> jstring {
    let id = arg(&mut env, &channel_id);
    call(&mut env, move || {
        store::unsubscribe(&id);
        Ok(Value::Null)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_historyAdd(
    mut env: JNIEnv,
    _class: JClass,
    video_json: JString,
) -> jstring {
    let raw = arg(&mut env, &video_json);
    call(&mut env, move || {
        store::history_add(&parse_video(&raw)?);
        Ok(Value::Null)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_historyProgress(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
    position: f64,
    duration: f64,
) -> jstring {
    let id = arg(&mut env, &video_id);
    call(&mut env, move || {
        store::history_progress(&id, position, duration);
        Ok(Value::Null)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_historyList(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
    limit: i32,
) -> jstring {
    let q = arg(&mut env, &query);
    call(&mut env, move || json_of(
        store::history_list(&q, limit.max(0) as usize)
            .into_iter()
            .map(|h| dto::HistoryEntryDto {
                video: h.video,
                watched_at: h.watched_at,
                progress: h.progress,
                duration: h.duration,
            })
            .collect::<Vec<_>>(),
    ))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_resumePosition(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let id = arg(&mut env, &video_id);
    call(&mut env, move || json_of(store::resume_position(&id)))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_searchHistory(
    mut env: JNIEnv,
    _class: JClass,
    prefix: JString,
    limit: i32,
) -> jstring {
    let p = arg(&mut env, &prefix);
    call(&mut env, move || json_of(store::search_history(&p, limit.max(0) as usize)))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_playlists(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || json_of(
        store::playlists().into_iter().map(|p| dto::LocalPlaylistDto {
            id: p.id,
            name: p.name,
            protected: p.protected,
            count: p.count,
            thumbnail: p.thumbnail,
        }).collect::<Vec<_>>(),
    ))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_playlistItems(
    mut env: JNIEnv,
    _class: JClass,
    id: i64,
) -> jstring {
    call(&mut env, move || json_of(store::playlist_items(id)))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_playlistAdd(
    mut env: JNIEnv,
    _class: JClass,
    id: i64,
    video_json: JString,
) -> jstring {
    let raw = arg(&mut env, &video_json);
    call(&mut env, move || {
        store::playlist_add(id, &parse_video(&raw)?);
        Ok(Value::Null)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_startLogin(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || {
        let dc = auth::start_login()?;
        Ok(json!({
            "device_code": dc.device_code,
            "user_code": dc.user_code,
            "interval": dc.interval,
            "expires_in": dc.expires_in,
            "url": dc.sign_in_url().to_string()
        }))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_pollLogin(
    mut env: JNIEnv,
    _class: JClass,
    device_code: JString,
) -> jstring {
    let code = arg(&mut env, &device_code);
    call(&mut env, move || {
        let dc = auth::DeviceCode {
            device_code: code, user_code: String::new(), interval: 5, expires_in: 900,
        };
        match auth::poll_login(&dc)? {
            auth::PollResult::Pending => Ok(json!({ "state": "pending" })),
            auth::PollResult::SlowDown => Ok(json!({ "state": "slow_down" })),
            auth::PollResult::Approved(_) => Ok(json!({ "state": "approved" })),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_signOut(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || {
        auth::sign_out();
        Ok(Value::Null)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_configureLite(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || {
        // Old / low-end devices: prefer H.264 (hardware-decoded) and cap default
        // quality at 720p so adaptive HLS never picks a stream that stutters.
        store::update_settings(|s| {
            s.codec_pref = "h264".into();
            s.default_quality = 720;
            s.hwdec = true;
        });
        Ok(json!({ "profile": "lite", "codec": "h264", "quality": 720 }))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_prefetchStreams(
    mut env: JNIEnv,
    _class: JClass,
    video_id: JString,
) -> jstring {
    let id = arg(&mut env, &video_id);
    call(&mut env, move || {
        streams::prefetch(&id);
        Ok(Value::Null)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_rusttube_core_NativeCore_jsRuntimeInfo(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    call(&mut env, || {
        let _runtime = jsc::runtime();
        Ok(json!({ "ready": true }))
    })
}
