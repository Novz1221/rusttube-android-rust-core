package dev.rusttube.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.rusttube.core.NativeCore
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var adapter: VideoAdapter
    private lateinit var progress: ProgressBar
    private lateinit var searchInput: EditText
    private var tab = TAB_HOME
    private var continuation: String? = null
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        try {
            NativeCore.init(filesDir.absolutePath)
            NativeCore.configureLite()
        } catch (e: Exception) {
            Toast.makeText(this, "Core init failed: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        progress = findViewById(R.id.progress)
        searchInput = findViewById(R.id.search_input)
        adapter = VideoAdapter { openVideo(it) }

        val feed = findViewById<RecyclerView>(R.id.feed)
        feed.layoutManager = LinearLayoutManager(this)
        feed.adapter = adapter
        feed.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || loading) return
                val lm = recyclerView.layoutManager as LinearLayoutManager
                if (lm.findLastVisibleItemPosition() >= adapter.itemCount - 4) loadMore()
            }
        })

        findViewById<Button>(R.id.search_button).setOnClickListener { runSearch() }
        searchInput.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_SEARCH ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                runSearch()
                true
            } else false
        }

        listOf(
            R.id.tab_home to TAB_HOME,
            R.id.tab_shorts to TAB_SHORTS,
            R.id.tab_subs to TAB_SUBS,
            R.id.tab_you to TAB_YOU,
        ).forEach { (id, t) ->
            findViewById<Button>(id).setOnClickListener {
                tab = t
                continuation = null
                loadTab()
            }
        }

        loadTab()
        intent?.let { handleIntent(it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val url = intent.data?.toString() ?: return
        io.execute {
            runCatching {
                val resolved = NativeCore.objectCall { NativeCore.resolveUrl(url) }
                if (resolved.optString("kind") == "video") {
                    val id = resolved.optString("id")
                    main.post { openVideoById(id) }
                }
            }.onFailure { e -> showError(e) }
        }
    }

    private fun runSearch() {
        val query = searchInput.text.toString().trim()
        if (query.isBlank()) return
        tab = TAB_SEARCH
        loadPage {
            val page = NativeCore.objectCall { NativeCore.search(query, "{}") }
            continuation = page.optString("continuation").ifBlank { null }
            page
        }
    }

    private fun loadTab() = when (tab) {
        TAB_HOME -> loadPage { NativeCore.objectCall { NativeCore.home() } }
        TAB_SHORTS -> loadPage {
            val page = NativeCore.objectCall { NativeCore.shorts("", "") }
            continuation = page.optString("continuation").ifBlank { null }
            page
        }
        TAB_SUBS -> loadPage { NativeCore.objectCall { NativeCore.subscriptionFeed() } }
        TAB_YOU -> loadHistory()
        else -> loadPage { NativeCore.objectCall { NativeCore.home() } }
    }

    private fun loadHistory() {
        setLoading(true)
        io.execute {
            try {
                val history = NativeCore.arrayCall { NativeCore.historyList("", 60) }
                val videos = (0 until history.length()).mapNotNull { i ->
                    val h = history.getJSONObject(i)
                    Video.fromVideo(h.optJSONObject("video") ?: return@mapNotNull null)
                }
                main.post {
                    adapter.submit(videos)
                    continuation = null
                    setLoading(false)
                }
            } catch (e: Exception) { showError(e) }
        }
    }

    private fun loadPage(append: Boolean = false, block: () -> JSONObject) {
        setLoading(true)
        io.execute {
            try {
                val page = block()
                val items = page.optJSONArray("items") ?: org.json.JSONArray()
                val videos = (0 until items.length()).mapNotNull { i ->
                    Video.fromItem(items.getJSONObject(i))
                }
                main.post {
                    adapter.submit(videos, append)
                    setLoading(false)
                }
            } catch (e: Exception) { showError(e) }
        }
    }

    private fun loadMore() {
        val token = continuation ?: return
        when (tab) {
            TAB_SEARCH -> loadPage(append = true) {
                val page = NativeCore.objectCall { NativeCore.searchContinue(token) }
                continuation = page.optString("continuation").ifBlank { null }
                page
            }
            TAB_SHORTS -> loadPage(append = true) {
                val page = NativeCore.objectCall { NativeCore.shorts(token, "") }
                continuation = page.optString("continuation").ifBlank { null }
                page
            }
            else -> Unit
        }
    }

    private fun openVideo(v: Video) {
        val intent = Intent(this, WatchActivity::class.java).apply {
            putExtra(WatchActivity.EXTRA_VIDEO_ID, v.id)
            putExtra(WatchActivity.EXTRA_TITLE, v.title)
            putExtra(WatchActivity.EXTRA_CHANNEL, v.channel)
            putExtra(WatchActivity.EXTRA_VIDEO_JSON, v.raw.toString())
        }
        startActivity(intent)
    }

    private fun openVideoById(id: String) {
        val intent = Intent(this, WatchActivity::class.java).apply {
            putExtra(WatchActivity.EXTRA_VIDEO_ID, id)
        }
        startActivity(intent)
    }

    private fun setLoading(on: Boolean) {
        loading = on
        progress.visibility = if (on) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun showError(e: Throwable) {
        main.post {
            setLoading(false)
            Toast.makeText(this, e.message ?: "core error", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val TAB_HOME = "home"
        private const val TAB_SHORTS = "shorts"
        private const val TAB_SUBS = "subs"
        private const val TAB_YOU = "you"
        private const val TAB_SEARCH = "search"
    }
}
