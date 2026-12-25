package com.streamtube.app.data

import com.streamtube.app.data.model.CaptionTrack
import com.streamtube.app.data.model.ChannelDetails
import com.streamtube.app.data.model.ChannelItem
import com.streamtube.app.data.model.ChannelTab
import com.streamtube.app.data.model.Chapter
import com.streamtube.app.data.model.Comment
import com.streamtube.app.data.model.ContentItem
import com.streamtube.app.data.model.MediaStream
import com.streamtube.app.data.model.Page
import com.streamtube.app.data.model.PagedResult
import com.streamtube.app.data.model.PlaylistDetails
import com.streamtube.app.data.model.PlaylistItem
import com.streamtube.app.data.model.StoryboardSet
import com.streamtube.app.data.model.VideoDetails
import com.streamtube.app.data.model.VideoItem
import dev.rusttube.core.NativeCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Search filters offered in the search screen. */
enum class SearchFilter(val label: String, val contentFilter: String) {
    All("All", "all"),
    Videos("Videos", "videos"),
    Channels("Channels", "channels"),
    Playlists("Playlists", "playlists"),
    Music("Music", "music_songs"),
}

/** The YouTube feeds that can fill Home's chips. */
enum class Kiosk(val label: String, val id: String) {
    Gaming("Gaming", "trending_gaming"),
    Podcasts("Podcasts", "trending_podcasts_episodes"),
    Live("Live", "live"),
    Music("Music", "trending_music"),
    Movies("Movies & trailers", "trending_movies_and_shows"),
}

/**
 * All YouTube reads go through RustTube's native core (librusttube_core.so):
 * Innertube extraction, SQLite history/subscriptions, SponsorBlock and RYD.
 * Method signatures match the original NewPipe-backed repository so the
 * Compose UI stays unchanged.
 */
class YouTubeRepository {
    private val detailsCache = object : LinkedHashMap<String, Pair<Long, VideoDetails>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, VideoDetails>>?) = size > 40
    }
    private val channelAvatarCache = ConcurrentHashMap<String, String>()

    fun setLocale(language: String, country: String) {
        // The Rust core reads Settings from its own SQLite profile.
    }

    suspend fun search(query: String, filter: SearchFilter): PagedResult<ContentItem> = io {
        val f = JSONObject().put("kind", when (filter) {
            SearchFilter.Videos -> 1
            SearchFilter.Channels -> 2
            SearchFilter.Playlists -> 3
            else -> 0
        })
        val page = NativeCore.objectCall { NativeCore.search(query, f.toString()) }
        pageResult(page)
    }

    suspend fun searchMore(query: String, filter: SearchFilter, page: Page): PagedResult<ContentItem> = io {
        pageResult(NativeCore.objectCall { NativeCore.searchContinue(page.url) })
    }

    suspend fun suggestions(query: String): List<String> = io {
        if (query.isBlank()) emptyList() else {
            val a = NativeCore.arrayCall { NativeCore.suggestions(query) }
            (0 until a.length()).map { a.getString(it) }
        }
    }

    suspend fun kiosk(kiosk: Kiosk): PagedResult<ContentItem> = io {
        pageResult(NativeCore.objectCall { NativeCore.search(kiosk.label, "{}") })
    }

    suspend fun kioskMore(kiosk: Kiosk, page: Page): PagedResult<ContentItem> = io {
        searchMore(kiosk.label, SearchFilter.All, page)
    }

    fun cachedDetails(id: String): VideoDetails? = synchronized(detailsCache) {
        detailsCache[id]?.takeIf { System.currentTimeMillis() - it.first < 4 * 3600_000L }?.second
    }

    suspend fun video(id: String, forceRefresh: Boolean = false): VideoDetails {
        if (!forceRefresh) cachedDetails(id)?.let { return it }
        return io {
            val s = NativeCore.objectCall { NativeCore.streams(id) }
            val w = runCatching { NativeCore.objectCall { NativeCore.watchInfo(id) } }.getOrNull()
            val likes = runCatching {
                (NativeCore.objectCall { NativeCore.rydVotes(id) }).optLong("likes", -1)
            }.getOrDefault(-1)
            val dislikes = runCatching {
                (NativeCore.objectCall { NativeCore.rydVotes(id) }).optLong("dislikes", -1)
            }.getOrDefault(-1)
            val details = mapVideoDetails(id, s, w, likes, dislikes)
            synchronized(detailsCache) { detailsCache[id] = System.currentTimeMillis() to details }
            details
        }
    }

    suspend fun comments(videoId: String): PagedResult<Comment> = io {
        val token = NativeCore.objectCall { NativeCore.watchInfo(videoId) }.optString("comments_token")
        if (token.isBlank()) return@io PagedResult(emptyList(), null)
        commentsPage(NativeCore.objectCall { NativeCore.comments(token) })
    }

    suspend fun commentsMore(videoId: String, page: Page): PagedResult<Comment> = io {
        commentsPage(NativeCore.objectCall { NativeCore.comments(page.url) })
    }

    suspend fun channel(url: String): ChannelDetails = io {
        val id = channelId(url)
        val c = NativeCore.objectCall { NativeCore.channel(id, "") }
        val info = c.optJSONObject("info") ?: JSONObject()
        val tabs = (c.optJSONArray("tabs") ?: JSONArray()).let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val t = arr.getJSONObject(i)
                val title = t.optString("title")
                val params = t.optString("params").ifBlank { null }
                if (title.isBlank()) null else ChannelTab(title, params)
            }
        }
        val avatar = info.optString("avatar").ifBlank { null }
        if (avatar != null) channelAvatarCache[id] = avatar
        ChannelDetails(
            url = url,
            id = id,
            name = info.optString("name"),
            avatar = avatar,
            banner = c.optString("banner").ifBlank { null },
            subscribers = -1,
            description = info.optString("description"),
            verified = false,
            handle = info.optString("handle").ifBlank { null },
            tabs = tabs,
        )
    }

    suspend fun channelTab(handler: String?): PagedResult<ContentItem> = io {
        val parts = handler.orEmpty().split("|", limit = 2)
        val id = parts[0]
        val params = parts.getOrNull(1).orEmpty()
        pageResult(NativeCore.objectCall { NativeCore.channel(id, params) }.optJSONObject("page") ?: JSONObject())
    }

    suspend fun channelTabMore(handler: String?, page: Page): PagedResult<ContentItem> = io {
        PagedResult(emptyList(), null)
    }

    suspend fun channelFeed(channelUrl: String): List<VideoItem> = io {
        val c = NativeCore.objectCall { NativeCore.channel(channelId(channelUrl), "") }
        pageResult(c.optJSONObject("page") ?: JSONObject()).items.filterIsInstance<VideoItem>()
    }

    fun knownAvatar(channelUrl: String): String? = channelAvatarCache[channelId(channelUrl)]

    suspend fun channelAvatar(channelUrl: String): String? = io {
        val id = channelId(channelUrl)
        channelAvatarCache[id]?.let { return@io it }
        val avatar = runCatching {
            NativeCore.objectCall { NativeCore.channel(id, "") }.optJSONObject("info")?.optString("avatar")?.ifBlank { null }
        }.getOrNull()
        avatar?.let { channelAvatarCache[id] = it }
        avatar
    }

    suspend fun playlist(url: String): PlaylistDetails = io {
        val id = playlistId(url)
        val p = NativeCore.objectCall { NativeCore.playlist(id) }
        val info = p.optJSONObject("info") ?: JSONObject()
        PlaylistDetails(
            url = url,
            id = id,
            name = info.optString("title"),
            uploader = info.optString("channel_name"),
            uploaderUrl = info.optString("channel_id").ifBlank { null }?.let { "https://www.youtube.com/channel/$it" },
            uploaderAvatar = null,
            thumbnail = info.optString("thumbnail").ifBlank { null },
            count = -1,
            description = p.optString("description"),
            items = (p.optJSONArray("videos") ?: JSONArray()).let { arr ->
                (0 until arr.length()).mapNotNull { i -> mapVideo(arr.getJSONObject(i)) }
            },
            nextPage = p.optString("continuation").ifBlank { null }?.let { Page(it) },
        )
    }

    suspend fun playlistMore(url: String, page: Page): PagedResult<VideoItem> = io {
        PagedResult(emptyList(), null)
    }

    suspend fun resolveLink(text: String): ResolvedLink? = io {
        val t = text.trim()
        if (!t.startsWith("http") && !t.contains("youtu")) return@io null
        val url = if (t.startsWith("http")) t else "https://$t"
        val local = runCatching {
            when {
                Regex("(?:youtu\\.be/|watch\\?v=|/shorts/|/embed/)([A-Za-z0-9_-]{11})").find(url) != null ->
                    ResolvedLink.Video(Regex("(?:youtu\\.be/|watch\\?v=|/shorts/|/embed/)([A-Za-z0-9_-]{11})").find(url)!!.groupValues[1], timestampOf(url))
                "/channel/" in url -> ResolvedLink.Channel(url)
                "/playlist?" in url && "list=" in url -> ResolvedLink.Playlist(url)
                else -> null
            }
        }.getOrNull()
        if (local != null) return@io local
        runCatching {
            val r = NativeCore.objectCall { NativeCore.resolveUrl(url) }
            when (r.optString("kind")) {
                "video" -> ResolvedLink.Video(r.optString("id"), timestampOf(url))
                "channel" -> ResolvedLink.Channel("https://www.youtube.com/channel/${r.optString("id")}")
                "playlist" -> ResolvedLink.Playlist("https://www.youtube.com/playlist?list=${r.optString("id")}")
                else -> null
            }
        }.getOrNull()
    }

    private fun timestampOf(url: String): Long {
        val t = Regex("[?&#]t=([0-9hms]+)").find(url)?.groupValues?.get(1) ?: return 0
        t.toLongOrNull()?.let { return it }
        var total = 0L
        Regex("(\\d+)([hms])").findAll(t).forEach {
            val v = it.groupValues[1].toLong()
            total += when (it.groupValues[2]) { "h" -> v * 3600; "m" -> v * 60; else -> v }
        }
        return total
    }
}

sealed interface ResolvedLink {
    data class Video(val id: String, val startSec: Long) : ResolvedLink
    data class Channel(val url: String) : ResolvedLink
    data class Playlist(val url: String) : ResolvedLink
}

private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

private fun pageResult(page: JSONObject): PagedResult<ContentItem> {
    val items = (page.optJSONArray("items") ?: JSONArray()).let { arr ->
        (0 until arr.length()).mapNotNull { i -> mapItem(arr.getJSONObject(i)) }
    }
    return PagedResult(items, page.optString("continuation").ifBlank { null }?.let { Page(it) })
}

private fun mapItem(o: JSONObject): ContentItem? =
    o.optJSONObject("Video")?.let(::mapVideo)
        ?: o.optJSONObject("Channel")?.let(::mapChannel)
        ?: o.optJSONObject("Playlist")?.let(::mapPlaylist)

private fun mapVideo(v: JSONObject): VideoItem? {
    val id = v.optString("id")
    if (id.isBlank()) return null
    return VideoItem(
        id = id,
        title = v.optString("title"),
        channelName = v.optString("channel_name"),
        channelUrl = v.optString("channel_id").ifBlank { null }?.let { "https://www.youtube.com/channel/$it" } ?: "",
        channelAvatar = v.optString("channel_avatar").ifBlank { null },
        thumbnail = v.optString("thumbnail").ifBlank { VideoItem.thumbnailFor(id) },
        durationSec = v.optLong("duration_secs", 0),
        viewCount = v.optString("views_text").parseCount(),
        uploadedText = v.optString("published_text").ifBlank { null },
        uploadedAt = v.optLong("published_ts", 0L).takeIf { it > 0 },
        isLive = v.optBoolean("is_live"),
        isUpcoming = v.optBoolean("is_upcoming"),
        isShort = v.optBoolean("is_short"),
    )
}

private fun mapChannel(c: JSONObject): ChannelItem {
    val id = c.optString("id")
    return ChannelItem(
        url = "https://www.youtube.com/channel/$id",
        id = id,
        name = c.optString("name"),
        avatar = c.optString("avatar").ifBlank { null },
        handle = c.optString("handle").ifBlank { null },
    )
}

private fun mapPlaylist(p: JSONObject): PlaylistItem {
    val id = p.optString("id")
    return PlaylistItem(
        url = "https://www.youtube.com/playlist?list=$id",
        id = id,
        name = p.optString("title"),
        thumbnail = p.optString("thumbnail").ifBlank { null },
        uploader = p.optString("channel_name"),
    )
}

private fun commentsPage(page: JSONObject): PagedResult<Comment> {
    val list = (page.optJSONArray("comments") ?: JSONArray()).let { arr ->
        (0 until arr.length()).mapNotNull { i ->
            val c = arr.getJSONObject(i)
            val id = c.optString("id")
            if (id.isBlank()) null else Comment(
                id = id,
                author = c.optString("author"),
                authorUrl = "",
                authorAvatar = c.optString("author_avatar").ifBlank { null },
                text = c.optString("text"),
                isHtml = false,
                publishedText = c.optString("published"),
                likeCount = c.optString("likes").parseCount().toInt(),
                likeText = c.optString("likes").ifBlank { null },
                replyCount = c.optString("reply_count").parseCount().toInt(),
                replies = c.optString("replies_token").ifBlank { null }?.let { Page(it) },
                pinned = c.optBoolean("is_pinned"),
                hearted = false,
                isChannelOwner = c.optBoolean("is_creator"),
                verified = false,
                edited = false,
            )
        }
    }
    return PagedResult(list, page.optString("continuation").ifBlank { null }?.let { Page(it) })
}

private fun mapVideoDetails(
    id: String,
    s: JSONObject,
    w: JSONObject?,
    likes: Long,
    dislikes: Long,
): VideoDetails {
    fun formats(arr: JSONArray): List<MediaStream> = (0 until arr.length()).mapNotNull { i ->
        val f = arr.getJSONObject(i)
        val url = f.optString("url")
        if (url.isBlank()) null else MediaStream(
            url = url,
            itag = f.optInt("itag"),
            mimeType = f.optString("mime"),
            codec = f.optString("codecs"),
            bitrate = f.optInt("bitrate"),
            width = f.optInt("width"),
            height = f.optInt("height"),
            fps = f.optInt("fps"),
            qualityLabel = f.optString("quality_label"),
            contentLength = f.optLong("content_length", -1),
        )
    }
    val captions = (s.optJSONArray("captions") ?: JSONArray()).let { arr ->
        (0 until arr.length()).mapNotNull { i ->
            val c = arr.getJSONObject(i)
            val url = c.optString("url")
            if (url.isBlank()) null else CaptionTrack(url, c.optString("lang"), c.optString("name"), c.optBoolean("auto"), "application/json")
        }
    }
    val chapters = (w?.optJSONArray("chapters") ?: JSONArray()).let { arr ->
        (0 until arr.length()).map { i ->
            val c = arr.getJSONObject(i)
            Chapter(c.optString("title"), c.optDouble("start", 0.0).toLong(), c.optString("thumbnail").ifBlank { null })
        }
    }
    val related = (w?.optJSONArray("related") ?: JSONArray()).let { arr ->
        (0 until arr.length()).mapNotNull { i -> mapItem(arr.getJSONObject(i)) }
    }
    val sb = s.optJSONObject("storyboard")
    val storyboards = if (sb != null && !sb.optString("url_template").contains("\$M")) {
        listOf(StoryboardSet(
            urls = listOf(sb.optString("url_template")),
            frameWidth = sb.optInt("width"), frameHeight = sb.optInt("height"),
            totalCount = sb.optInt("count"), durationPerFrameMs = sb.optInt("interval_ms"),
            framesPerPageX = sb.optInt("cols"), framesPerPageY = sb.optInt("rows"),
        ))
    } else emptyList()

    val channelId = s.optString("channel_id")
    val title = w?.optString("title").takeIf { !it.isNullOrBlank() } ?: s.optString("title")
    return VideoDetails(
        id = id,
        title = title,
        description = w?.optString("description").takeIf { !it.isNullOrBlank() } ?: s.optString("description"),
        descriptionIsHtml = false,
        channelName = s.optString("author").ifBlank { w?.optJSONObject("channel")?.optString("name").orEmpty() },
        channelUrl = "https://www.youtube.com/channel/$channelId",
        channelAvatar = w?.optJSONObject("channel")?.optString("avatar")?.ifBlank { null },
        channelSubscribers = -1,
        channelVerified = false,
        viewCount = -1,
        likeCount = likes,
        uploadedText = w?.optString("date_text")?.ifBlank { null },
        uploadedAt = null,
        durationSec = s.optLong("length_secs"),
        thumbnail = VideoItem.thumbnailFor(id),
        isLive = s.optBoolean("is_live"),
        isShort = false,
        hlsUrl = s.optString("hls_url").ifBlank { null },
        dashUrl = null,
        videoStreams = formats(s.optJSONArray("video") ?: JSONArray()),
        audioStreams = formats(s.optJSONArray("audio") ?: JSONArray()),
        muxedStreams = formats(s.optJSONArray("muxed") ?: JSONArray()),
        chapters = chapters,
        captions = captions,
        storyboards = storyboards,
        related = related,
        tags = emptyList(),
        category = null,
        license = null,
        ageLimit = 0,
    )
}

private fun channelId(url: String): String =
    Regex("/(?:channel/|@|c/)([A-Za-z0-9_-]+)").find(url)?.groupValues?.get(1) ?: url.substringAfterLast("/")

private fun playlistId(url: String): String =
    Regex("[?&]list=([A-Za-z0-9_-]+)").find(url)?.groupValues?.get(1) ?: url.substringAfterLast("=")

private fun String.parseCount(): Long {
    val m = Regex("([0-9.,]+)\\s*([KMB]?)", RegexOption.IGNORE_CASE).find(this) ?: return -1
    val n = m.groupValues[1].replace(",", "").replace(".", "").toDoubleOrNull() ?: return -1
    val mult = when (m.groupValues[2].uppercase()) { "K" -> 1_000.0; "M" -> 1_000_000.0; "B" -> 1_000_000_000.0; else -> 1.0 }
    return (n * mult).toLong()
}
