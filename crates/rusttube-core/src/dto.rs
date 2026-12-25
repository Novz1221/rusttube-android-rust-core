//! JSON-serializable DTOs handed over the JNI boundary to the Kotlin shell.
//! Upstream `Page`, `WatchInfo`, `StreamInfo`, etc. are internal Rust types
//! without `Serialize`, so only the fields the Android UI needs are exposed.

use crate::api::types::{self, Item, VideoItem};
use serde::{Deserialize, Serialize};

#[derive(Deserialize, Default)]
#[serde(default)]
pub struct FilterDto {
    pub sort: u8,
    pub date: u8,
    pub kind: u8,
    pub duration: u8,
    pub hd: bool,
    pub subtitles: bool,
    pub creative_commons: bool,
    pub live: bool,
    pub four_k: bool,
    pub hdr: bool,
}

impl From<FilterDto> for crate::api::innertube::SearchFilter {
    fn from(f: FilterDto) -> Self {
        Self {
            sort: f.sort, date: f.date, kind: f.kind, duration: f.duration,
            hd: f.hd, subtitles: f.subtitles, creative_commons: f.creative_commons,
            live: f.live, four_k: f.four_k, hdr: f.hdr,
        }
    }
}

#[derive(Serialize)]
pub struct PageDto {
    pub items: Vec<Item>,
    pub continuation: Option<String>,
}

impl From<types::Page> for PageDto {
    fn from(p: types::Page) -> Self {
        Self { items: p.items, continuation: p.continuation }
    }
}

#[derive(Serialize)]
pub struct ChapterDto {
    pub title: String,
    pub start: f64,
    pub thumbnail: Option<String>,
}

#[derive(Serialize)]
pub struct WatchDto {
    pub id: String,
    pub title: String,
    pub views_text: String,
    pub date_text: String,
    pub likes_text: Option<String>,
    pub description: String,
    pub channel: types::ChannelItem,
    pub chapters: Vec<ChapterDto>,
    pub related: Vec<Item>,
    pub comments_token: Option<String>,
    pub is_live: bool,
    pub live_chat: Option<(String, String)>,
}

impl From<types::WatchInfo> for WatchDto {
    fn from(w: types::WatchInfo) -> Self {
        Self {
            id: w.id,
            title: w.title,
            views_text: w.views_text,
            date_text: w.date_text,
            likes_text: w.likes_text,
            description: w.description,
            channel: w.channel,
            chapters: w.chapters.into_iter().map(|c| ChapterDto {
                title: c.title, start: c.start, thumbnail: c.thumbnail,
            }).collect(),
            related: w.related,
            comments_token: w.comments_token,
            is_live: w.is_live,
            live_chat: w.live_chat,
        }
    }
}

#[derive(Serialize)]
pub struct StreamFormatDto {
    pub itag: u32,
    pub url: String,
    pub mime: String,
    pub codecs: String,
    pub bitrate: u64,
    pub width: u32,
    pub height: u32,
    pub fps: u32,
    pub quality_label: String,
    pub content_length: Option<u64>,
    pub is_audio: bool,
    pub is_muxed: bool,
}

impl From<types::StreamFormat> for StreamFormatDto {
    fn from(f: types::StreamFormat) -> Self {
        Self {
            itag: f.itag, url: f.url, mime: f.mime, codecs: f.codecs,
            bitrate: f.bitrate, width: f.width, height: f.height, fps: f.fps,
            quality_label: f.quality_label, content_length: f.content_length,
            is_audio: f.is_audio, is_muxed: f.is_muxed,
        }
    }
}

#[derive(Serialize)]
pub struct CaptionDto {
    pub lang: String,
    pub name: String,
    pub url: String,
    pub auto: bool,
}

#[derive(Serialize)]
pub struct StoryboardDto {
    pub url_template: String,
    pub width: u32,
    pub height: u32,
    pub count: u32,
    pub cols: u32,
    pub rows: u32,
    pub interval_ms: u32,
}

#[derive(Serialize)]
pub struct StreamsDto {
    pub id: String,
    pub title: String,
    pub author: String,
    pub channel_id: String,
    pub length_secs: u64,
    pub description: String,
    pub is_live: bool,
    pub hls_url: Option<String>,
    pub hls_only: bool,
    pub video: Vec<StreamFormatDto>,
    pub audio: Vec<StreamFormatDto>,
    pub muxed: Vec<StreamFormatDto>,
    pub captions: Vec<CaptionDto>,
    pub storyboard: Option<StoryboardDto>,
    pub source: String,
}

impl From<types::StreamInfo> for StreamsDto {
    fn from(s: types::StreamInfo) -> Self {
        Self {
            id: s.id, title: s.title, author: s.author, channel_id: s.channel_id,
            length_secs: s.length_secs, description: s.description, is_live: s.is_live,
            hls_url: s.hls_url, hls_only: s.hls_only,
            video: s.video.into_iter().map(Into::into).collect(),
            audio: s.audio.into_iter().map(Into::into).collect(),
            muxed: s.muxed.into_iter().map(Into::into).collect(),
            captions: s.captions.into_iter().map(|c| CaptionDto {
                lang: c.lang, name: c.name, url: c.url, auto: c.auto,
            }).collect(),
            storyboard: s.storyboard.map(|b| StoryboardDto {
                url_template: b.url_template, width: b.width, height: b.height,
                count: b.count, cols: b.cols, rows: b.rows, interval_ms: b.interval_ms,
            }),
            source: s.source.to_string(),
        }
    }
}

#[derive(Serialize)]
pub struct CommentDto {
    pub id: String,
    pub author: String,
    pub author_avatar: Option<String>,
    pub text: String,
    pub published: String,
    pub likes: String,
    pub reply_count: String,
    pub replies_token: Option<String>,
    pub is_creator: bool,
    pub is_pinned: bool,
}

#[derive(Serialize)]
pub struct CommentsDto {
    pub comments: Vec<CommentDto>,
    pub continuation: Option<String>,
    pub count_text: Option<String>,
    pub sort_top_token: Option<String>,
    pub sort_new_token: Option<String>,
}

impl From<types::CommentPage> for CommentsDto {
    fn from(c: types::CommentPage) -> Self {
        Self {
            comments: c.comments.into_iter().map(|x| CommentDto {
                id: x.id, author: x.author, author_avatar: x.author_avatar,
                text: x.text, published: x.published, likes: x.likes,
                reply_count: x.reply_count, replies_token: x.replies_token,
                is_creator: x.is_creator, is_pinned: x.is_pinned,
            }).collect(),
            continuation: c.continuation,
            count_text: c.count_text,
            sort_top_token: c.sort_top_token,
            sort_new_token: c.sort_new_token,
        }
    }
}

#[derive(Serialize)]
pub struct ChannelTabDto {
    pub title: String,
    pub kind: String,
    pub params: Option<String>,
}

#[derive(Serialize)]
pub struct ChannelDto {
    pub info: types::ChannelItem,
    pub banner: Option<String>,
    pub tabs: Vec<ChannelTabDto>,
    pub page: PageDto,
}

impl From<types::ChannelPage> for ChannelDto {
    fn from(c: types::ChannelPage) -> Self {
        Self {
            info: c.info,
            banner: c.banner,
            tabs: c.tabs.into_iter().map(|t| ChannelTabDto {
                title: t.title, kind: t.kind, params: t.params,
            }).collect(),
            page: c.page.into(),
        }
    }
}

#[derive(Serialize)]
pub struct PlaylistDto {
    pub info: types::PlaylistItem,
    pub description: Option<String>,
    pub videos: Vec<VideoItem>,
    pub continuation: Option<String>,
}

impl From<types::PlaylistPage> for PlaylistDto {
    fn from(p: types::PlaylistPage) -> Self {
        Self { info: p.info, description: p.description, videos: p.videos, continuation: p.continuation }
    }
}

#[derive(Serialize)]
pub struct SegmentDto {
    pub category: String,
    pub action: String,
    pub start: f64,
    pub end: f64,
}

#[derive(Serialize)]
pub struct BrandingDto {
    pub title: Option<String>,
    pub thumbnail_time: Option<f64>,
}

#[derive(Serialize)]
pub struct VotesDto {
    pub likes: u64,
    pub dislikes: u64,
}

#[derive(Serialize)]
pub struct ResolvedUrlDto {
    pub kind: String,
    pub id: String,
}

#[derive(Serialize)]
pub struct HistoryEntryDto {
    pub video: VideoItem,
    pub watched_at: i64,
    pub progress: f64,
    pub duration: f64,
}

#[derive(Serialize)]
pub struct LocalPlaylistDto {
    pub id: i64,
    pub name: String,
    pub protected: bool,
    pub count: usize,
    pub thumbnail: Option<String>,
}
