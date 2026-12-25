package dev.rusttube.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * JNI bridge to librusttube_core.so (RustTube's Innertube / SQLite / SponsorBlock core).
 * Every native call returns a JSON envelope: {"ok":true,"data":...} or {"ok":false,"error":...}.
 * All native methods perform blocking network work and must be called off the main thread.
 */
object NativeCore {
    init {
        System.loadLibrary("rusttube_core")
    }

    external fun init(dataDir: String): String
    external fun version(): String
    external fun home(): String
    external fun subscriptionFeed(): String
    external fun refreshSubscriptions(): String
    external fun search(query: String, filterJson: String): String
    external fun searchContinue(token: String): String
    external fun suggestions(query: String): String
    external fun resolveUrl(input: String): String
    external fun watchInfo(videoId: String): String
    external fun streams(videoId: String): String
    external fun comments(token: String): String
    external fun shorts(token: String, seed: String): String
    external fun channel(channelId: String, tabParams: String): String
    external fun playlist(playlistId: String): String
    external fun sponsorSegments(videoId: String): String
    external fun dearrowBranding(videoId: String): String
    external fun rydVotes(videoId: String): String
    external fun subscriptions(): String
    external fun subscribe(channelId: String, name: String, avatar: String): String
    external fun unsubscribe(channelId: String): String
    external fun historyAdd(videoJson: String): String
    external fun historyProgress(videoId: String, position: Double, duration: Double): String
    external fun historyList(query: String, limit: Int): String
    external fun resumePosition(videoId: String): String
    external fun searchHistory(prefix: String, limit: Int): String
    external fun playlists(): String
    external fun playlistItems(id: Long): String
    external fun playlistAdd(id: Long, videoJson: String): String
    external fun startLogin(): String
    external fun pollLogin(deviceCode: String): String
    external fun signOut(): String
    external fun prefetchStreams(videoId: String): String
    external fun jsRuntimeInfo(): String

    fun call(block: () -> String): Any? {
        val envelope = JSONObject(block())
        if (!envelope.optBoolean("ok")) {
            throw IllegalStateException(envelope.optString("error", "unknown core error"))
        }
        return envelope.opt("data")
    }

    fun objectCall(block: () -> String): JSONObject = call(block) as JSONObject
    fun arrayCall(block: () -> String): JSONArray = call(block) as JSONArray
}
