package dev.rusttube.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Tiny dependency-free thumbnail loader with an LRU bitmap cache. */
object ThumbnailLoader {
    private const val MAX_CACHE = 120
    private val executor: ExecutorService = Executors.newFixedThreadPool(4)
    private val cache = object : LinkedHashMap<String, Bitmap>(MAX_CACHE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > MAX_CACHE
    }
    private val lock = Any()

    fun load(url: String, view: ImageView) {
        if (url.isBlank()) return
        view.tag = url
        synchronized(lock) { cache[url]?.let { view.setImageBitmap(it); return } }
        executor.execute {
            val bitmap = fetch(url) ?: return@execute
            synchronized(lock) { cache[url] = bitmap }
            view.post {
                if (view.tag == url) view.setImageBitmap(bitmap)
            }
        }
    }

    private fun fetch(url: String): Bitmap? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        conn.useCaches = true
        conn.inputStream.use { stream ->
            BufferedInputStream(stream).use { BitmapFactory.decodeStream(it) }
        }
    } catch (_: Exception) {
        null
    }
}
