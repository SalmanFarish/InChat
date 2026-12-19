package com.example.inchat.ui.chat

import android.content.Context
import android.net.Uri
import com.example.inchat.InChatApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

data class LinkPreview(
    val url: String,
    val host: String,
    val title: String,
    val description: String = "",
    val imageUrl: String = "",
)

/**
 * Opt-in link preview preference and lightweight OpenGraph/HTML metadata fetcher.
 *
 * Disabled by default so message URLs are never contacted without explicit user consent.
 */
object LinkPreviewStore {
    private const val PREFS_NAME = "inchat_link_previews"
    private const val KEY_ENABLED = "link_previews_enabled"
    private const val MAX_HTML_BYTES = 128 * 1024
    private const val MAX_CACHE_ENTRIES = 120
    private const val CONNECT_TIMEOUT_MS = 3_500
    private const val READ_TIMEOUT_MS = 3_500

    private val _enabled = MutableStateFlow(
        InChatApplication.instance
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)
    )
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val cache = ConcurrentHashMap<String, LinkPreview>()
    private val negativeCache = ConcurrentHashMap<String, Boolean>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<LinkPreview?>>()

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
        _enabled.value = enabled
        if (!enabled) {
            cache.clear()
            negativeCache.clear()
        }
    }

    fun getCached(url: String): LinkPreview? = cache[url]

    suspend fun fetchPreview(urlString: String): LinkPreview? {
        if (!_enabled.value) return null
        val cleanUrl = urlString.trim()
        if (cleanUrl.isBlank()) return null
        cache[cleanUrl]?.let { return it }
        if (negativeCache.containsKey(cleanUrl)) return null

        inFlight[cleanUrl]?.let { return it.await() }

        val deferred = CompletableDeferred<LinkPreview?>()
        val existing = inFlight.putIfAbsent(cleanUrl, deferred)
        if (existing != null) {
            return existing.await()
        }

        val result = try {
            val fetched = withContext(Dispatchers.IO) {
                runCatching { fetchInternal(cleanUrl) }.getOrNull()
            }
            if (fetched != null) {
                if (cache.size >= MAX_CACHE_ENTRIES) {
                    cache.clear()
                }
                cache[cleanUrl] = fetched
            } else {
                if (negativeCache.size >= MAX_CACHE_ENTRIES) {
                    negativeCache.clear()
                }
                negativeCache[cleanUrl] = true
            }
            deferred.complete(fetched)
            fetched
        } catch (t: Throwable) {
            deferred.complete(null)
            throw t
        } finally {
            inFlight.remove(cleanUrl, deferred)
        }
        return result
    }

    private fun fetchInternal(initialUrl: String): LinkPreview? {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects <= 2) {
            val uri = Uri.parse(currentUrl)
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
            if (!isPublicHost(host)) return null

            val conn = (URL(currentUrl).openConnection() as? HttpURLConnection) ?: return null
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "InChat/1.0")
                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml")

                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim() ?: return null
                    val nextUri = Uri.parse(location)
                    currentUrl = if (nextUri.isRelative) {
                        URL(URL(currentUrl), location).toString()
                    } else {
                        location
                    }
                    redirects++
                    continue
                }
                if (code !in 200..299) return null

                val contentType = conn.contentType?.lowercase().orEmpty()
                if (!contentType.contains("text/html") && !contentType.contains("application/xhtml")) {
                    return null
                }

                val html = conn.inputStream.use { input ->
                    val buffer = ByteArray(4096)
                    val out = ByteArrayOutputStream()
                    var total = 0
                    while (total < MAX_HTML_BYTES) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        val toWrite = minOf(read, MAX_HTML_BYTES - total)
                        out.write(buffer, 0, toWrite)
                        total += toWrite
                        val partial = out.toString(StandardCharsets.UTF_8.name())
                        if (partial.contains("</head>", ignoreCase = true)) {
                            return@use partial
                        }
                    }
                    out.toString(StandardCharsets.UTF_8.name())
                }

                val title = extractMeta(html, "property", "og:title")
                    ?: extractMeta(html, "name", "twitter:title")
                    ?: extractTitleTag(html)
                    ?: ""
                val description = extractMeta(html, "property", "og:description")
                    ?: extractMeta(html, "name", "twitter:description")
                    ?: extractMeta(html, "name", "description")
                    ?: ""
                val rawImageUrl = extractMeta(html, "property", "og:image")
                    ?: extractMeta(html, "name", "twitter:image")
                    ?: ""
                val resolvedImageUrl = rawImageUrl
                    .trim()
                    .takeIf { it.isNotBlank() }
                    ?.let { unescapeHtml(it) }
                    ?.let { candidate ->
                        runCatching {
                            val parsed = Uri.parse(candidate)
                            val absolute = if (parsed.isRelative) {
                                URL(URL(currentUrl), candidate).toString()
                            } else {
                                candidate
                            }
                            val absUri = Uri.parse(absolute)
                            val imgHost = absUri.host?.trim()?.lowercase().orEmpty()
                            if (
                                absUri.scheme.equals("https", ignoreCase = true) &&
                                imgHost.isNotBlank() &&
                                isPublicHost(imgHost)
                            ) {
                                absolute
                            } else {
                                ""
                            }
                        }.getOrDefault("")
                    }
                    .orEmpty()

                val cleanTitle = unescapeHtml(title).trim().take(120)
                val cleanDesc = unescapeHtml(description).trim().take(200)
                if (cleanTitle.isBlank() && cleanDesc.isBlank()) return null

                return LinkPreview(
                    url = initialUrl,
                    host = host.removePrefix("www."),
                    title = cleanTitle.ifBlank { host.removePrefix("www.") },
                    description = cleanDesc,
                    imageUrl = resolvedImageUrl,
                )
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun isPublicHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
            return false
        }
        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return false
        if (addresses.isEmpty()) return false
        return addresses.all { addr ->
            if (
                addr.isAnyLocalAddress ||
                addr.isLoopbackAddress ||
                addr.isLinkLocalAddress ||
                addr.isSiteLocalAddress ||
                addr.isMulticastAddress
            ) {
                return@all false
            }
            if (addr is Inet4Address) {
                val b = addr.address
                val o0 = b[0].toInt() and 0xFF
                val o1 = b[1].toInt() and 0xFF
                if (o0 == 0 || o0 == 10 || o0 == 127) return@all false
                if (o0 == 169 && o1 == 254) return@all false
                if (o0 == 172 && o1 in 16..31) return@all false
                if (o0 == 192 && o1 == 168) return@all false
                if (o0 == 100 && o1 in 64..127) return@all false
            }
            true
        }
    }

    private fun extractMeta(html: String, attrName: String, attrValue: String): String? {
        val escaped = Regex.escape(attrValue)
        val patternA = Regex(
            "<meta\\b[^>]*\\b$attrName\\s*=\\s*[\"']$escaped[\"'][^>]*\\bcontent\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val patternB = Regex(
            "<meta\\b[^>]*\\bcontent\\s*=\\s*[\"']([^\"']*)[\"'][^>]*\\b$attrName\\s*=\\s*[\"']$escaped[\"'][^>]*>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        return patternA.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: patternB.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    private fun extractTitleTag(html: String): String? {
        val regex = Regex("<title\\b[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        return regex.find(html)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotBlank() }
    }

    private fun unescapeHtml(input: String): String =
        input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
}
