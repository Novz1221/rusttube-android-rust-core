package dev.rusttube.android

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import dev.rusttube.core.NativeCore
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class WatchActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var service: PlaybackService? = null
    private var bound = false
    private var videoId: String = ""
    private var segments: List<JSONObject> = emptyList()
    private lateinit var playerView: PlayerView
    private lateinit var tick: Runnable
    private var lastProgressReport = 0L

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder) {
            service = (binder as PlaybackService.LocalBinder).service()
            bound = true
            playerView.player = service?.player
            loadVideo()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            bound = false
            playerView.player = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_watch)
        playerView = findViewById(R.id.player_view)
        videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val channel = intent.getStringExtra(EXTRA_CHANNEL).orEmpty()
        val videoJson = intent.getStringExtra(EXTRA_VIDEO_JSON).orEmpty()
        findViewById<TextView>(R.id.watch_title).text = title
        findViewById<TextView>(R.id.watch_channel).text = channel
        findViewById<Button>(R.id.pip_button).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 26) {
                enterPictureInPictureMode(PictureInPictureParams.Builder().build())
            } else if (Build.VERSION.SDK_INT >= 24) {
                @Suppress("DEPRECATION")
                enterPictureInPictureMode()
            }
        }

        tick = Runnable {
            service?.player?.let { p ->
                val pos = p.currentPosition / 1000.0
                for (s in segments) {
                    if (s.optString("action") == "skip" &&
                        pos >= s.optDouble("start") && pos < s.optDouble("end")
                    ) {
                        p.seekTo((s.optDouble("end") * 1000).toLong())
                        break
                    }
                }
                val now = System.currentTimeMillis()
                if (p.isPlaying && now - lastProgressReport > 5000) {
                    lastProgressReport = now
                    val dur = p.duration / 1000.0
                    io.execute {
                        runCatching {
                            NativeCore.call { NativeCore.historyProgress(videoId, pos, dur) }
                        }
                    }
                }
            }
            main.postDelayed(tick, 250)
        }

        bindService(Intent(this, PlaybackService::class.java), connection, Context.BIND_AUTO_CREATE)
        if (videoId.isBlank()) {
            finish()
            return
        }
        if (videoJson.isNotBlank()) {
            io.execute {
                runCatching { NativeCore.call { NativeCore.historyAdd(videoJson) } }
            }
        }
    }

    private fun loadVideo() {
        val srv = service ?: return
        io.execute {
            try {
                val info = NativeCore.objectCall { NativeCore.streams(videoId) }
                val sb = runCatching {
                    NativeCore.arrayCall { NativeCore.sponsorSegments(videoId) }
                }.getOrDefault(JSONArray())
                val segs = (0 until sb.length()).map { sb.getJSONObject(it) }
                val resume = runCatching {
                    (NativeCore.call { NativeCore.resumePosition(videoId) } as? Number)?.toDouble()
                }.getOrNull() ?: 0.0
                val source = buildSource(info)
                main.post {
                    segments = segs
                    srv.setMetadata(info.optString("title"), info.optString("author"))
                    srv.player.setMediaSource(source)
                    srv.player.prepare()
                    if (resume > 1.0) srv.player.seekTo((resume * 1000).toLong())
                    srv.player.play()
                    main.postDelayed(tick, 250)
                }
            } catch (e: Exception) {
                main.post {
                    Toast.makeText(this, "Playback error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun buildSource(info: JSONObject): MediaSource {
        val factory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 13)")
            .setAllowCrossProtocolRedirects(true)

        fun progressive(list: JSONArray, maxHeight: Int): MediaSource? {
            var best: JSONObject? = null
            for (i in 0 until list.length()) {
                val f = list.getJSONObject(i)
                if (f.optString("url").isBlank()) continue
                val h = f.optInt("height", 0)
                if (h <= maxHeight && (best == null || h > best.optInt("height", 0))) best = f
            }
            val url = best?.optString("url") ?: return null
            return ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(url))
        }

        // Adaptive HLS first: YouTube's HLS client picks bitrates that the
        // device's bandwidth and decoder can actually sustain (no buffering).
        val hls = info.optString("hls_url").ifBlank { null }
        if (hls != null) {
            return HlsMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(hls))
        }

        // Cap progressive streams at 720p for older phones / weaker decoders.
        progressive(info.optJSONArray("muxed") ?: JSONArray(), 720)?.let { return it }

        val video = progressive(info.optJSONArray("video") ?: JSONArray(), 720)
        val audio = progressive(info.optJSONArray("audio") ?: JSONArray(), Int.MAX_VALUE)
        if (video != null && audio != null) return MergingMediaSource(video, audio)

        if (video != null) return video
        throw IllegalStateException("no playable stream returned by core")
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        playerView.useController = !isInPictureInPictureMode
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        if (bound) unbindService(connection)
        playerView.player = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_VIDEO_ID = "video_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_VIDEO_JSON = "video_json"
    }
}
