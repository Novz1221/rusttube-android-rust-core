package dev.rusttube.android

import org.json.JSONObject

/** Minimal view model decoded from RustTube core JSON (serde `Item` or `VideoItem`). */
data class Video(
    val id: String,
    val title: String,
    val channel: String,
    val thumbnail: String,
    val duration: String?,
    val views: String?,
    val published: String?,
    val isLive: Boolean,
    val raw: JSONObject,
) {
    companion object {
        /** Returns null for Channel / Playlist items or malformed entries. */
        fun fromItem(item: JSONObject): Video? {
            val v = item.optJSONObject("Video") ?: return null
            return fromVideo(v)
        }

        fun fromVideo(v: JSONObject): Video? {
            val id = v.optString("id")
            if (id.isBlank()) return null
            return Video(
                id = id,
                title = v.optString("title"),
                channel = v.optString("channel_name"),
                thumbnail = v.optString("thumbnail"),
                duration = v.optString("duration_text").ifBlank { null },
                views = v.optString("views_text").ifBlank { null },
                published = v.optString("published_text").ifBlank { null },
                isLive = v.optBoolean("is_live"),
                raw = v,
            )
        }
    }
}
