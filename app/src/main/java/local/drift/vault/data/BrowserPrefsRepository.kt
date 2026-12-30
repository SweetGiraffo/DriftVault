package local.drift.vault.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import local.drift.vault.crypto.VaultCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BrowserBookmark(
    val url: String,
    val title: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class HistoryEntry(
    val url: String,
    val title: String,
    val visitedAt: Long = System.currentTimeMillis()
)

enum class SearchEngine(val label: String, val searchUrlPrefix: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    GOOGLE("Google", "https://www.google.com/search?q="),
    BRAVE("Brave Search", "https://search.brave.com/search?q=")
}

/**
 * Stores browser bookmarks encrypted inside `.dvlt`, plus lightweight browser preferences.
 */
class BrowserPrefsRepository(
    context: Context,
    private val crypto: VaultCrypto
) {
    private val prefs = context.getSharedPreferences("drift_vault_browser", Context.MODE_PRIVATE)
    private val vaultDir = File(context.filesDir, "vault").apply { mkdirs() }
    private val bookmarksFile = File(vaultDir, "bookmarks.dvlt")
    private val historyFile = File(vaultDir, "history.dvlt")
    private val bookmarksMutex = Mutex()
    private val historyMutex = Mutex()

    private val _bookmarks = MutableStateFlow<List<BrowserBookmark>>(emptyList())
    val bookmarks: StateFlow<List<BrowserBookmark>> = _bookmarks.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    var searchEngine: SearchEngine
        get() {
            val name = prefs.getString("search_engine", SearchEngine.DUCKDUCKGO.name)
            return SearchEngine.entries.firstOrNull { it.name == name } ?: SearchEngine.DUCKDUCKGO
        }
        set(value) { prefs.edit().putString("search_engine", value.name).apply() }

    var strictTrackingProtection: Boolean
        get() = prefs.getBoolean("strict_tp", true)
        set(value) { prefs.edit().putBoolean("strict_tp", value).apply() }

    var preferDarkSites: Boolean
        get() = prefs.getBoolean("prefer_dark", true)
        set(value) { prefs.edit().putBoolean("prefer_dark", value).apply() }

    var keepBarVisible: Boolean
        get() = prefs.getBoolean("keep_bar_visible", false)
        set(value) { prefs.edit().putBoolean("keep_bar_visible", value).apply() }

    var desktopModeDefault: Boolean
        get() = prefs.getBoolean("desktop_mode_default", false)
        set(value) { prefs.edit().putBoolean("desktop_mode_default", value).apply() }

    suspend fun loadBookmarks() = withContext(Dispatchers.IO) {
        if (!bookmarksFile.exists()) {
            _bookmarks.value = emptyList()
            return@withContext
        }
        runCatching {
            val text = String(crypto.decryptBytes(bookmarksFile), Charsets.UTF_8)
            val arr = JSONArray(text)
            _bookmarks.value = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        BrowserBookmark(
                            url = o.getString("url"),
                            title = o.optString("title", o.getString("url")),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        }
    }

    suspend fun addBookmark(url: String, title: String) = withContext(Dispatchers.IO) {
        bookmarksMutex.withLock {
            runCatching {
                val list = _bookmarks.value.filterNot { it.url == url } +
                    BrowserBookmark(url = url, title = title.ifBlank { url })
                _bookmarks.value = list
                persist(list)
            }
        }
    }

    suspend fun removeBookmark(url: String) = withContext(Dispatchers.IO) {
        bookmarksMutex.withLock {
            runCatching {
                val list = _bookmarks.value.filterNot { it.url == url }
                _bookmarks.value = list
                persist(list)
            }
        }
    }

    fun isBookmarked(url: String): Boolean = _bookmarks.value.any { it.url == url }

    suspend fun loadHistory() = withContext(Dispatchers.IO) {
        if (!historyFile.exists()) {
            _history.value = emptyList()
            return@withContext
        }
        runCatching {
            val text = String(crypto.decryptBytes(historyFile), Charsets.UTF_8)
            val arr = JSONArray(text)
            _history.value = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        HistoryEntry(
                            url = o.getString("url"),
                            title = o.optString("title", o.getString("url")),
                            visitedAt = o.optLong("visitedAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        }
    }

    suspend fun recordVisit(url: String, title: String) = withContext(Dispatchers.IO) {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) return@withContext
        historyMutex.withLock {
            runCatching {
                val cleanTitle = title.ifBlank { url }
                val existing = _history.value
                // Avoid redundant disk writes if the latest entry already matches url+title
                val head = existing.firstOrNull()
                if (head != null && head.url == url && head.title == cleanTitle) {
                    return@withLock
                }
                val deduped = existing.filterNot { it.url == url }
                val next = (listOf(HistoryEntry(url = url, title = cleanTitle, visitedAt = System.currentTimeMillis())) + deduped)
                    .take(300)
                _history.value = next
                persistHistory(next)
            }
        }
    }

    suspend fun removeHistoryEntry(url: String) = withContext(Dispatchers.IO) {
        historyMutex.withLock {
            runCatching {
                val next = _history.value.filterNot { it.url == url }
                _history.value = next
                persistHistory(next)
            }
        }
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        historyMutex.withLock {
            runCatching {
                _history.value = emptyList()
                if (historyFile.exists()) historyFile.delete()
            }
        }
    }

    private fun persistHistory(list: List<HistoryEntry>) {
        val arr = JSONArray()
        for (h in list) {
            arr.put(
                JSONObject()
                    .put("url", h.url)
                    .put("title", h.title)
                    .put("visitedAt", h.visitedAt)
            )
        }
        crypto.encryptBytes(arr.toString().toByteArray(Charsets.UTF_8), historyFile)
    }

    private fun persist(list: List<BrowserBookmark>) {
        val arr = JSONArray()
        for (b in list) {
            arr.put(
                JSONObject()
                    .put("url", b.url)
                    .put("title", b.title)
                    .put("createdAt", b.createdAt)
            )
        }
        crypto.encryptBytes(arr.toString().toByteArray(Charsets.UTF_8), bookmarksFile)
    }
}
