package app.getin

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

enum class Phase { IDLE, LOADING, READY, ERROR }

data class VideoOpt(
    val selHeight: Int,
    val label: String,
    val tag: String,
    val size: Long,
    val probeUrl: String = "",
    val needsAudio: Boolean = false,
    val kind: String = "" // "photo" ya "slide" (photo + gaana)
)
data class AudioOpt(val kbps: Int, val label: String, val sub: String, val size: Long = 0L)
data class MediaInfo(
    val webUrl: String,
    val title: String,
    val uploader: String,
    val thumb: String?,
    val duration: Int,
    val site: String,
    val videos: List<VideoOpt>,
    val audios: List<AudioOpt>,
    val bestAudioUrl: String = "",
    val reqHeaders: Map<String, String> = emptyMap(),
    val referer: String = "",
    val musicUrl: String = "",
    val musicStartMs: Long = 0L,
    val musicMs: Long = 0L,
    val views: Long = 0L,
    val uploadDate: String = "",
    val ytClient: String = ""
)

private fun js(o: JSONObject, k: String): String {
    val s = o.optString(k, "")
    return if (s == "null") "" else s
}

private fun optPosDouble(o: JSONObject, k: String): Double {
    val d = o.optDouble(k, 0.0)
    return if (d.isNaN() || d <= 0.0) 0.0 else d
}

private fun parseHeaders(o: JSONObject?): Map<String, String> {
    if (o == null) return emptyMap()
    val map = LinkedHashMap<String, String>()
    val keys = o.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        val v = o.optString(k, "")
        if (v.isNotEmpty() && v != "null") map[k] = v
    }
    return map
}

fun probeContentLength(rawUrl: String, headers: Map<String, String>): Long {
    if (rawUrl.isBlank() || rawUrl.contains(".m3u8")) return 0L
    var conn: HttpURLConnection? = null
    return try {
        conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = true
            connectTimeout = 2200
            readTimeout = 2200
            for ((k, v) in headers) setRequestProperty(k, v)
            if (!headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
            }
        }
        val code = conn.responseCode
        if (code in 200..399) {
            val len = conn.contentLengthLong
            if (len > 0L) len else conn.getHeaderField("Content-Length")?.toLongOrNull()?.takeIf { it > 0L } ?: 0L
        } else 0L
    } catch (_: Exception) {
        0L
    } finally {
        conn?.disconnect()
    }
}

fun extractUrl(text: String): String? =
    Regex("https?://[^\\s]+").find(text)?.value?.trimEnd(')', ',', '.', '"', '\'')

fun fmtSize(b: Long): String = when {
    b >= 1_000_000_000L -> String.format("%.1f GB", b / 1e9)
    b >= 10_000_000L -> String.format("%.0f MB", b / 1e6)
    b >= 1_000_000L -> String.format("%.1f MB", b / 1e6)
    b >= 1_000L -> String.format("%.0f KB", b / 1e3)
    else -> ""
}

fun fmtDur(s: Int): String {
    if (s <= 0) return ""
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%d:%02d", m, sec)
}

fun parseInfo(json: String, link: String): MediaInfo {
    var o = JSONObject(json)
    val ents = o.optJSONArray("entries")
    if (ents != null && ents.length() > 0) o = ents.getJSONObject(0)
    val fmts = o.optJSONArray("formats") ?: JSONArray()
    val durSec = optPosDouble(o, "duration")
    val dur = durSec.toInt()
    val topHeaders = parseHeaders(o.optJSONObject("http_headers"))

    var bestAudioSize = 0L
    var bestAudioUrl = ""
    var bestAudioHeaders = topHeaders
    var srcAbr = 0
    var srcExt = ""
    var anyVideo = false
    var anyAudioOnly = false

    data class RawVid(val q: Int, val h: Int, val hasAudio: Boolean, val size: Long, val url: String)
    val vq = ArrayList<RawVid>()

    for (i in 0 until fmts.length()) {
        val f = fmts.optJSONObject(i) ?: continue
        val v = js(f, "vcodec")
        val a = js(f, "acodec")
        val h = f.optInt("height", 0)
        val w = f.optInt("width", 0)
        val fUrl = js(f, "url")
        val fHeaders = parseHeaders(f.optJSONObject("http_headers")).ifEmpty { topHeaders }

        var size = f.optLong("filesize", 0L)
        if (size <= 0L) size = f.optLong("filesize_approx", 0L)
        if (size <= 0L && durSec > 0.0) {
            val br = optPosDouble(f, "tbr")
                .takeIf { it > 0.0 }
                ?: (optPosDouble(f, "vbr") + optPosDouble(f, "abr"))
            if (br > 0.0) size = (br * 125.0 * durSec).toLong()
        }

        if (v == "none" && a.isNotEmpty() && a != "none") {
            anyAudioOnly = true
            val abr = optPosDouble(f, "abr").ifZero { optPosDouble(f, "tbr") }.toInt()
            if (size > bestAudioSize) {
                bestAudioSize = size
                if (fUrl.isNotEmpty()) { bestAudioUrl = fUrl; bestAudioHeaders = fHeaders }
            } else if (bestAudioUrl.isEmpty() && fUrl.isNotEmpty()) {
                bestAudioUrl = fUrl; bestAudioHeaders = fHeaders
            }
            if (abr >= srcAbr) {
                srcAbr = abr
                srcExt = js(f, "ext")
                if (fUrl.isNotEmpty()) { bestAudioUrl = fUrl; bestAudioHeaders = fHeaders }
            }
        } else if (v != "none" && h > 0) {
            anyVideo = true
            val q = if (w > 0) minOf(w, h) else h
            val hasAudio = a.isNotEmpty() && a != "none"
            vq.add(RawVid(q, h, hasAudio, size, fUrl))
        }
    }

    if (bestAudioSize <= 0L && durSec > 0.0 && srcAbr > 0) {
        bestAudioSize = (srcAbr * 125.0 * durSec).toLong()
    }

    // Deduplicate per quality tier, keeping highest height, exact size, and direct probe URL
    data class Acc(var maxH: Int, var bestSize: Long, var probeUrl: String, var needsAudio: Boolean)
    val map = java.util.TreeMap<Int, Acc>()
    for (item in vq) {
        val cur = map.getOrPut(item.q) { Acc(item.h, 0L, item.url, !item.hasAudio) }
        if (item.h > cur.maxH) cur.maxH = item.h
        val total = if (item.size > 0L) item.size + (if (!item.hasAudio) bestAudioSize else 0L) else 0L
        if (total > cur.bestSize) {
            cur.bestSize = total
            if (item.url.isNotEmpty()) {
                cur.probeUrl = item.url
                cur.needsAudio = !item.hasAudio
            }
        } else if (cur.probeUrl.isEmpty() && item.url.isNotEmpty()) {
            cur.probeUrl = item.url
            cur.needsAudio = !item.hasAudio
        }
    }

    var videos: List<VideoOpt> = map.entries.sortedByDescending { it.key }.map { e ->
        val q = e.key
        val acc = e.value
        val tag = when {
            q >= 2160 -> "4K Ultra HD"
            q >= 1440 -> "2K QHD"
            q >= 1080 -> "Full HD"
            q >= 720 -> "HD"
            else -> ""
        }
        val lbl = when {
            q >= 2160 -> "4K"
            q >= 1440 -> "2K"
            else -> "${q}p"
        }
        VideoOpt(acc.maxH, lbl, tag, acc.bestSize, acc.probeUrl, acc.needsAudio)
    }
    if (videos.isEmpty() && !(anyAudioOnly && !anyVideo)) {
        val topUrl = js(o, "url")
        val topSize = o.optLong("filesize", 0L).takeIf { it > 0L }
            ?: o.optLong("filesize_approx", 0L)
        videos = listOf(VideoOpt(0, "Best", "Auto", topSize, topUrl, false))
    }

    val audios = ArrayList<AudioOpt>()
    val origSub = if (srcAbr > 0) "Best MP3 · ~${srcAbr}k" else "Best MP3"
    val origSize = if (bestAudioSize > 0L) bestAudioSize else if (durSec > 0.0) (192.0 * 125.0 * durSec).toLong() else 0L
    audios.add(AudioOpt(0, "Best MP3", origSub, origSize))
    for (t in listOf(320, 192, 160, 128)) {
        if (srcAbr == 0 || t <= srcAbr + 8) {
            val mp3Size = if (durSec > 0.0) (t * 125.0 * durSec).toLong() + 45_000L else 0L
            audios.add(AudioOpt(t, "MP3 ${t}k", "Converted", mp3Size))
        }
    }
    if (audios.size == 1) {
        val mp3Size = if (durSec > 0.0) (128.0 * 125.0 * durSec).toLong() + 45_000L else 0L
        audios.add(AudioOpt(128, "MP3 128k", "Converted", mp3Size))
    }

    val thumb = js(o, "thumbnail").ifEmpty { null }
    val up = js(o, "uploader").ifEmpty { js(o, "channel") }
    return MediaInfo(
        webUrl = link,
        title = js(o, "title").ifEmpty { "Untitled" },
        uploader = up,
        thumb = thumb,
        duration = dur,
        site = js(o, "extractor_key"),
        videos = videos,
        audios = audios,
        bestAudioUrl = bestAudioUrl,
        reqHeaders = bestAudioHeaders,
        views = o.optLong("view_count", 0L),
        uploadDate = js(o, "upload_date")
    )
}

fun fmtViews(n: Long): String = when {
    n <= 0L -> ""
    n >= 1_000_000_000L -> String.format("%.1fB views", n / 1e9).replace(".0B", "B")
    n >= 1_000_000L -> String.format("%.1fM views", n / 1e6).replace(".0M", "M")
    n >= 1_000L -> String.format("%.1fK views", n / 1e3).replace(".0K", "K")
    else -> "$n views"
}

fun fmtAgo(yyyymmdd: String): String {
    if (yyyymmdd.length != 8) return ""
    return try {
        val d = java.time.LocalDate.parse(yyyymmdd, java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
        val days = java.time.temporal.ChronoUnit.DAYS.between(d, java.time.LocalDate.now())
        when {
            days < 1 -> "today"
            days < 30 -> "$days day${if (days == 1L) "" else "s"} ago"
            days < 365 -> "${days / 30} month${if (days / 30 == 1L) "" else "s"} ago"
            else -> "${days / 365} year${if (days / 365 == 1L) "" else "s"} ago"
        }
    } catch (e: Exception) { "" }
}

private inline fun Double.ifZero(block: () -> Double): Double = if (this > 0.0) this else block()

// Parallel HTTP HEAD Content-Length probe for sites like Instagram that omit filesize in JSON
suspend fun enrichTrueSizes(mi: MediaInfo): MediaInfo = coroutineScope {
    val needAudioProbe = mi.bestAudioUrl.isNotEmpty() && (mi.audios.firstOrNull()?.size ?: 0L) <= 0L
    val needVideoProbe = mi.videos.any { it.size <= 0L && it.probeUrl.isNotEmpty() }
    if (!needAudioProbe && !needVideoProbe) return@coroutineScope mi

    val audioDeferred = if (mi.bestAudioUrl.isNotEmpty()) {
        async(Dispatchers.IO) { probeContentLength(mi.bestAudioUrl, mi.reqHeaders) }
    } else null

    val videoDeferreds = mi.videos.map { v ->
        async(Dispatchers.IO) {
            if (v.size > 0L || v.probeUrl.isEmpty()) v.size
            else probeContentLength(v.probeUrl, mi.reqHeaders)
        }
    }

    val probedAudio = audioDeferred?.await() ?: 0L
    val probedVideos = videoDeferreds.awaitAll()

    val updatedVideos = mi.videos.mapIndexed { idx, v ->
        val p = probedVideos[idx]
        if (v.size > 0L) v
        else if (p > 0L) v.copy(size = p + (if (v.needsAudio) probedAudio else 0L))
        else v
    }

    val updatedAudios = if (probedAudio > 0L && mi.audios.isNotEmpty()) {
        mi.audios.mapIndexed { idx, a ->
            if (idx == 0) a.copy(size = probedAudio) else a
        }
    } else mi.audios

    mi.copy(videos = updatedVideos, audios = updatedAudios)
}


private const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

private fun resolveUrl(baseUrl: String, raw: String): String? {
    val clean = raw.trim()
        .replace("\\/", "/")
        .replace("\\u0026", "&")
        .replace("&amp;", "&")
        .trim('"', '\'', ' ')
    if (clean.isEmpty() || clean.startsWith("data:") || clean.startsWith("blob:") || clean.startsWith("javascript:")) return null
    return try {
        URL(URL(baseUrl), clean).toString()
    } catch (_: Exception) {
        if (clean.startsWith("http://") || clean.startsWith("https://")) clean else null
    }
}

internal fun isVideoUrl(u: String): Boolean =
    Regex("\\.(mp4|m3u8|mpd|webm|mov|m4v)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(u)

internal fun isAudioUrl(u: String): Boolean =
    Regex("\\.(mp3|m4a|aac|ogg|opus|wav|flac)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(u)

private fun decodeHtmlTitle(raw: String): String =
    raw.replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("\\s+"), " ")
        .trim()

// Universal fallback sniffer: extracts direct video/audio/HLS streams or embedded players from ANY webpage
fun sniffWebpageMedia(pageUrl: String): MediaInfo? {
    val headers = mapOf("User-Agent" to BROWSER_UA, "Referer" to pageUrl)
    val host = try { URL(pageUrl).host.removePrefix("www.").removePrefix("m.") } catch (_: Exception) { "Web" }

    // 1. Direct media URL pasted directly
    if (isVideoUrl(pageUrl) || isAudioUrl(pageUrl)) {
        val audioOnly = isAudioUrl(pageUrl)
        val rawName = try {
            URL(pageUrl).path.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim()
        } catch (_: Exception) { "" }.ifEmpty { host }
        val videos = if (audioOnly) emptyList() else listOf(VideoOpt(0, "Best", "Direct", 0L, pageUrl, false))
        val audios = listOf(
            AudioOpt(0, "Best MP3", "Direct MP3", 0L),
            AudioOpt(320, "MP3 320k", "Converted", 0L),
            AudioOpt(192, "MP3 192k", "Converted", 0L),
            AudioOpt(128, "MP3 128k", "Converted", 0L)
        )
        return MediaInfo(
            webUrl = pageUrl,
            title = rawName,
            uploader = host,
            thumb = null,
            duration = 0,
            site = host,
            videos = videos,
            audios = audios,
            bestAudioUrl = if (audioOnly) pageUrl else "",
            reqHeaders = headers,
            referer = pageUrl
        )
    }

    // 2. Fetch webpage HTML (max 1.5 MB)
    var conn: HttpURLConnection? = null
    val html = try {
        conn = (URL(pageUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("User-Agent", BROWSER_UA)
            setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
        }
        if (conn.responseCode !in 200..399) return null
        val ct = conn.contentType.orEmpty().lowercase()
        if (ct.startsWith("video/") || ct.startsWith("audio/")) {
            val isAud = ct.startsWith("audio/")
            return MediaInfo(
                webUrl = conn.url.toString(),
                title = host,
                uploader = host,
                thumb = null,
                duration = 0,
                site = host,
                videos = if (isAud) emptyList() else listOf(VideoOpt(0, "Best", "Direct", conn.contentLengthLong.coerceAtLeast(0L), conn.url.toString(), false)),
                audios = listOf(AudioOpt(0, "Best MP3", "Direct MP3", if (isAud) conn.contentLengthLong.coerceAtLeast(0L) else 0L), AudioOpt(192, "MP3 192k", "Converted", 0L)),
                bestAudioUrl = if (isAud) conn.url.toString() else "",
                reqHeaders = headers,
                referer = pageUrl
            )
        }
        conn.inputStream.bufferedReader().use { r ->
            val buf = CharArray(8192)
            val sb = StringBuilder()
            var total = 0
            while (total < 1_500_000) {
                val n = r.read(buf)
                if (n <= 0) break
                sb.append(buf, 0, n)
                total += n
            }
            sb.toString()
        }
    } catch (_: Exception) {
        return null
    } finally {
        conn?.disconnect()
    }

    // 3. Extract title & thumbnail
    val ogTitle = Regex("""<meta[^>]+(?:property|name)=["'](?:og:title|twitter:title)["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        .find(html)?.groupValues?.getOrNull(1)
        ?: Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.getOrNull(1)
        ?: host
    val title = decodeHtmlTitle(ogTitle).ifEmpty { host }

    val thumbRaw = Regex("""<meta[^>]+(?:property|name)=["'](?:og:image|twitter:image)["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        .find(html)?.groupValues?.getOrNull(1)
    val thumb = thumbRaw?.let { resolveUrl(pageUrl, it) }

    // 4. Check for embedded known video iframes (YouTube, Vimeo, Dailymotion, Streamable, etc.)
    val iframeRegex = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    for (m in iframeRegex.findAll(html)) {
        val srcUrl = resolveUrl(pageUrl, m.groupValues[1]) ?: continue
        if (Regex("(youtube\\.com|youtu\\.be|vimeo\\.com|dailymotion\\.com|streamable\\.com|rumble\\.com|tiktok\\.com|instagram\\.com)", RegexOption.IGNORE_CASE).containsMatchIn(srcUrl)) {
            try {
                val req = YoutubeDLRequest(srcUrl)
                req.addOption("-J")
                req.addOption("--no-playlist")
                req.addOption("--no-warnings")
                req.addOption("--no-check-certificates")
                req.addOption("--geo-bypass")
                req.addOption("--referer", pageUrl)
                req.addOption("--socket-timeout", "20")
                val resp = YoutubeDL.getInstance().execute(req)
                val parsed = parseInfo(resp.out, srcUrl)
                return parsed.copy(referer = pageUrl)
            } catch (_: Exception) {
            }
        }
    }

    // 5. Sniff meta tags, <video>/<audio>/<source> tags, JSON-LD contentUrl, and raw media URLs in JS/HTML
    val foundVideos = LinkedHashSet<String>()
    val foundAudios = LinkedHashSet<String>()

    fun addCandidate(raw: String, forceVideo: Boolean = false, forceAudio: Boolean = false) {
        val u = resolveUrl(pageUrl, raw) ?: return
        val low = u.lowercase()
        if (low.contains("doubleclick") || low.contains("googlesyndication") || low.contains("analytics")) return
        when {
            forceAudio || isAudioUrl(u) -> foundAudios.add(u)
            forceVideo || isVideoUrl(u) -> foundVideos.add(u)
        }
    }

    val metaVidRegex = Regex("""<meta[^>]+(?:property|name)=["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    metaVidRegex.findAll(html).forEach { addCandidate(it.groupValues[1], forceVideo = true) }

    val metaAudRegex = Regex("""<meta[^>]+(?:property|name)=["']og:audio(?::secure_url|:url)?["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    metaAudRegex.findAll(html).forEach { addCandidate(it.groupValues[1], forceAudio = true) }

    val tagSrcRegex = Regex("""<(video|audio|source)[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    tagSrcRegex.findAll(html).forEach {
        val tag = it.groupValues[1].lowercase()
        addCandidate(it.groupValues[2], forceVideo = (tag == "video"), forceAudio = (tag == "audio"))
    }

    val jsonUrlRegex = Regex("\"(?:contentUrl|video_url|videoUrl|stream_url|streamUrl|audio_url|audioUrl|mp4|hls|src)\"\\s*:\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    jsonUrlRegex.findAll(html).forEach { addCandidate(it.groupValues[1]) }

    val unescaped = html.replace("\\/", "/").replace("\\u0026", "&")
    val directMediaRegex = Regex("""https?://[^\s"'<>\\]+?\.(?:mp4|m3u8|mpd|webm|mov|mp3|m4a|aac|ogg|wav)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
    directMediaRegex.findAll(unescaped).forEach { addCandidate(it.value) }

    if (foundVideos.isEmpty() && foundAudios.isEmpty()) return null

    // Prioritize direct MP4 over HLS/M3U8 for cleaner downloads
    val orderedVideos = foundVideos.sortedBy {
        when {
            it.contains(".mp4", ignoreCase = true) -> 0
            it.contains(".m3u8", ignoreCase = true) -> 1
            else -> 2
        }
    }
    val orderedAudios = foundAudios.toList()
    val primaryUrl = orderedVideos.firstOrNull() ?: orderedAudios.first()

    val videoOpts = orderedVideos.take(4).mapIndexed { idx, u ->
        val kind = when {
            u.contains(".m3u8", ignoreCase = true) -> "HLS Stream"
            u.contains(".mpd", ignoreCase = true) -> "DASH Stream"
            u.contains(".webm", ignoreCase = true) -> "WebM"
            else -> "MP4"
        }
        val lbl = if (idx == 0) "Best" else "Source ${idx + 1}"
        VideoOpt(0, lbl, kind, 0L, u, false)
    }

    val audioOpts = listOf(
        AudioOpt(0, "Best MP3", "Extracted MP3", 0L),
        AudioOpt(320, "MP3 320k", "Converted", 0L),
        AudioOpt(192, "MP3 192k", "Converted", 0L),
        AudioOpt(128, "MP3 128k", "Converted", 0L)
    )

    return MediaInfo(
        webUrl = primaryUrl,
        title = title,
        uploader = host,
        thumb = thumb,
        duration = 0,
        site = host,
        videos = videoOpts,
        audios = audioOpts,
        bestAudioUrl = orderedAudios.firstOrNull().orEmpty(),
        reqHeaders = headers,
        referer = pageUrl
    )
}

fun sanitizeFilename(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimStart('.', ' ')
        .trimEnd('.', ' ')
        .take(100)
        .let { full ->
            // Android filename limit bytes me hota hai (Hindi/emoji = 3-4 bytes)
            var s = full
            while (s.toByteArray().size > 180) s = s.dropLast(1)
            if (s.isNotEmpty() && s.last().isHighSurrogate()) s.dropLast(1) else s
        }

private fun extractDurationMs(f: File): Long {
    val mmr = MediaMetadataRetriever()
    return try {
        mmr.setDataSource(f.absolutePath)
        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
        0L
    } finally {
        try { mmr.release() } catch (_: Exception) { }
    }
}

fun saveToMedia(
    ctx: Context,
    f: File,
    isAudio: Boolean,
    customTitle: String? = null,
    artist: String? = null,
    album: String = "GetIn"
): Pair<Uri, String> {
    val ext = f.extension.lowercase().ifEmpty { if (isAudio) "mp3" else "mp4" }
    val mime = when (ext) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "jpg" -> "image/jpeg"
        "webm" -> if (isAudio) "audio/webm" else "video/webm"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (isAudio) "audio/mpeg" else "video/mp4"
    }
    val cleanTitle = customTitle?.let { sanitizeFilename(it) }.orEmpty()
        .ifEmpty { "GetIn_${System.currentTimeMillis() / 1000L}" }
    val displayName = "$cleanTitle ${System.currentTimeMillis() % 1000000L}.$ext"
    val isImage = ext == "jpg"
    val targetUri = if (isImage) {
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    } else if (isAudio) {
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    } else {
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
    val relPath = if (isImage) {
        Environment.DIRECTORY_PICTURES + "/GetIn"
    } else if (isAudio) {
        Environment.DIRECTORY_MUSIC + "/GetIn"
    } else {
        Environment.DIRECTORY_MOVIES + "/GetIn"
    }
    val nowSec = System.currentTimeMillis() / 1000L
    val durMs = if (isImage) 0L else extractDurationMs(f)
    val cleanArtist = artist?.trim().orEmpty().ifEmpty { "GetIn" }

    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
        put(MediaStore.MediaColumns.DATE_ADDED, nowSec)
        put(MediaStore.MediaColumns.DATE_MODIFIED, nowSec)
        if (f.length() > 0L) put(MediaStore.MediaColumns.SIZE, f.length())
        if (durMs > 0L) put(MediaStore.MediaColumns.DURATION, durMs)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
        if (isAudio) {
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.TITLE, cleanTitle)
            put(MediaStore.Audio.Media.ARTIST, cleanArtist)
            put(MediaStore.Audio.Media.ALBUM, album)
        } else {
            put(MediaStore.Video.Media.TITLE, cleanTitle)
        }
    }
    val uri = ctx.contentResolver.insert(targetUri, values)
        ?: throw Exception("Could not save the file")
    try {
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            f.inputStream().use { it.copyTo(out) }
        }
        val finalSec = System.currentTimeMillis() / 1000L
        val doneValues = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
            put(MediaStore.MediaColumns.DATE_ADDED, finalSec)
            put(MediaStore.MediaColumns.DATE_MODIFIED, finalSec)
            if (durMs > 0L) put(MediaStore.MediaColumns.DURATION, durMs)
            if (isAudio) {
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.TITLE, cleanTitle)
                put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                put(MediaStore.Audio.Media.ALBUM, album)
            }
        }
        ctx.contentResolver.update(uri, doneValues, null, null)

        // Force-scan physical path so OEM Music Players immediately show it in Recently Added
        var realPath: String? = null
        try {
            ctx.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) realPath = c.getString(0)
            }
        } catch (_: Exception) { }
        if (!realPath.isNullOrBlank()) {
            try {
                MediaScannerConnection.scanFile(ctx, arrayOf(realPath), arrayOf(mime), null)
            } catch (_: Exception) { }
        }
    } catch (e: Exception) {
        ctx.contentResolver.delete(uri, null, null)
        throw e
    }
    f.delete()
    return Pair(uri, mime)
}

private val POPULAR = Regex(
    "^https?://(www\\.|m\\.)?((music\\.)?youtube\\.com/(watch\\?|shorts/|live/)|youtu\\.be/|" +
        "instagram\\.com/stories/[^/?]+/\\d+|instagram\\.com/([^/?]+/)?(reels?|p|tv)/|(x|twitter)\\.com/[^/]+/status/|" +
        "facebook\\.com/(reel/|watch|share/[vr]/|[^/]+/videos/)|fb\\.watch/|" +
        "tiktok\\.com/(@[^/]+/video/|t/)|v[mt]\\.tiktok\\.com/)",
    RegexOption.IGNORE_CASE
)

fun isPopularLink(u: String): Boolean = POPULAR.containsMatchIn(u)

private val IG_STORY = Regex("instagram\\.com/stories/(?!highlights/)[^/?]+/(\\d+)")

// yt-dlp ka story extractor toota hai: WebView ke login cookie se seedha Instagram se maango
private suspend fun fetchInstaStory(link: String, mediaId: String, userAgent: String?): MediaInfo {
    val cookie = android.webkit.CookieManager.getInstance().getCookie("https://www.instagram.com").orEmpty()
    check(cookie.contains("sessionid=")) { "Instagram login needed" }
    val ua = userAgent ?: "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    val csrf = cookie.substringAfter("csrftoken=", "").substringBefore(';')
    val desktop = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    val tries = listOf("i.instagram.com" to ua, "www.instagram.com" to desktop, "i.instagram.com" to desktop, "www.instagram.com" to ua)
    val item = withContext(Dispatchers.IO) {
        var why = ""
        var found: JSONObject? = null
        for ((host, agent) in tries) {
            val c = URL("https://$host/api/v1/media/$mediaId/info/").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 8_000
                c.readTimeout = 8_000
                c.instanceFollowRedirects = false
                c.setRequestProperty("Cookie", cookie)
                c.setRequestProperty("User-Agent", agent)
                c.setRequestProperty("X-IG-App-ID", "936619743392459")
                c.setRequestProperty("X-CSRFToken", csrf)
                c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                c.setRequestProperty("Accept", "*/*")
                c.setRequestProperty("Referer", "https://www.instagram.com/")
                val ok = c.responseCode == 200
                val body = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
                val json = if (body.trimStart().startsWith("{")) JSONObject(body) else null
                if (ok && json != null) found = json.optJSONArray("items")?.optJSONObject(0)
                if (found == null) why = "Instagram ${c.responseCode} " + (json?.optString("message") ?: "sent a web page")
            } catch (e: Exception) {
                why = e.message.orEmpty()
            } finally {
                c.disconnect()
            }
            if (found != null) break
        }
        found ?: throw Exception(why)
    }
    return instaItem(item, mediaId, ua)
}

fun instaItem(item: JSONObject, mediaId: String, ua: String): MediaInfo {
    val versions = item.optJSONArray("video_versions")
    if (versions == null || versions.length() == 0) return photoStory(item, mediaId, ua)
    val list = (0 until versions.length()).map { versions.getJSONObject(it) }
        .sortedByDescending { it.optInt("width") }
        .distinctBy { it.optInt("width") }
    val best = list.first().getString("url")
    val user = item.optJSONObject("user")?.optString("username").orEmpty()
    return MediaInfo(
        webUrl = best,
        title = "Instagram story $user $mediaId",
        uploader = user,
        thumb = item.optJSONObject("image_versions2")?.optJSONArray("candidates")?.optJSONObject(0)?.optString("url"),
        duration = item.optDouble("video_duration", 0.0).toInt(),
        site = "Instagram",
        videos = list.map {
            val w = it.optInt("width")
            VideoOpt(0, if (w > 0) "${w}p" else "Video", "Story", 0L, it.getString("url"))
        } + listOfNotNull(
            item.optJSONObject("image_versions2")?.optJSONArray("candidates")?.optJSONObject(0)?.optString("url")
                ?.takeIf { it.startsWith("http") }
                ?.let { VideoOpt(0, "Original", "JPG", 0L, it, kind = "photo") }
        ),
        audios = listOf(AudioOpt(0, "Best MP3", "Story audio")),
        bestAudioUrl = best,
        reqHeaders = mapOf("User-Agent" to ua),
        referer = "https://www.instagram.com/"
    )
}

private fun photoStory(item: JSONObject, mediaId: String, ua: String): MediaInfo {
    val photo = item.getJSONObject("image_versions2").getJSONArray("candidates").getJSONObject(0).getString("url")
    val user = item.optJSONObject("user")?.optString("username").orEmpty()
    val sticker = item.optJSONArray("story_music_stickers")?.optJSONObject(0)
    val meta = item.optJSONObject("music_metadata")?.optJSONObject("music_info")
    val asset = sticker?.optJSONObject("music_asset_info") ?: meta?.optJSONObject("music_asset_info")
    val use = sticker?.optJSONObject("music_consumption_info") ?: meta?.optJSONObject("music_consumption_info")
    val music = asset?.optString("progressive_download_url").orEmpty().takeIf { it.startsWith("http") }.orEmpty()
    val start = use?.optLong("audio_asset_start_time_in_ms") ?: sticker?.optLong("audio_asset_start_time_in_ms") ?: 0L
    val length = use?.optLong("overlap_duration_in_ms")?.takeIf { it > 0L } ?: 15_000L
    val videos = mutableListOf<VideoOpt>()
    if (music.isNotEmpty()) videos.add(VideoOpt(0, "Photo + Music", "MP4", 0L, kind = "slide"))
    videos.add(VideoOpt(0, "Original", "JPG", 0L, photo, kind = "photo"))
    return MediaInfo(
        webUrl = photo,
        title = "Instagram story $user $mediaId",
        uploader = user,
        thumb = photo,
        duration = if (music.isNotEmpty()) (length / 1000L).toInt() else 0,
        site = "Instagram",
        videos = videos,
        audios = if (music.isNotEmpty()) listOf(AudioOpt(0, "Best MP3", "Story music")) else emptyList(),
        reqHeaders = mapOf("User-Agent" to ua),
        referer = "https://www.instagram.com/",
        musicUrl = music,
        musicStartMs = start,
        musicMs = length
    )
}

// YouTube: yt-dlp ka default client kabhi kabhi fail hota hai (JS runtime Android par nahi),
// isliye alag alag player_client baari baari try karte hain aur jo chale use yaad rakhte hain
object FetchErr { @Volatile var last: String = "" }

// Chhute hue fetch peeche na chalte rahein: ek baar me ek hi fetch, aur rokte hi uska process band
object FetchCtl {
    @Volatile var current: String = ""
    fun cancelCurrent() {
        val id = current
        current = ""
        if (id.isNotEmpty()) runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
    }
}

object YtHint {
    // "tv" kai videos me asli formats deta hai, par kabhi galti se "DRM" bolta hai: isliye har tareeka
    // baari baari try hota hai, aur Failed me har tareeke ka natija likha aata hai
    @Volatile var client: String = ""
    val clients = listOf("", "android_vr", "web_embedded", "web_safari", "mweb", "tv")
    fun isYoutube(u: String) = u.contains("youtube.com", true) || u.contains("youtu.be", true)
}

suspend fun fetchInfo(link: String, headers: Map<String, String> = emptyMap(), pid: String? = null): MediaInfo {
    IG_STORY.find(link)?.let { return enrichTrueSizes(fetchInstaStory(link, it.groupValues[1], headers["User-Agent"])) }
    FetchErr.last = ""
    val yt = YtHint.isYoutube(link)
    // Pichla chala hua client pehle, phir baaki
    val order = if (yt) (listOf(YtHint.client) + YtHint.clients).distinct() else listOf("")
    var lastErr: Exception? = null
    var weakResult: MediaInfo? = null
    var weakClient = ""
    for (client in order) {
        if (pid != null && FetchCtl.current != pid) throw Exception("Cancelled")
        val req = YoutubeDLRequest(link)
        req.addOption("-J")
        req.addOption("--no-playlist")
        req.addOption("--no-warnings")
        req.addOption("--no-check-certificates")
        req.addOption("--geo-bypass")
        req.addOption("--extractor-retries", "2")
        req.addOption("--socket-timeout", if (yt) "12" else "25")
        if (yt && client.isNotEmpty()) req.addOption("--extractor-args", "youtube:player_client=$client")
        headers["Referer"]?.let { req.addOption("--referer", it) }
        headers["User-Agent"]?.let { req.addOption("--user-agent", it) }
        headers["Cookie"]?.let { req.addOption("--add-header", "Cookie:$it") }
        try {
            val out = if (pid != null) YoutubeDL.getInstance().execute(req, pid) { _, _, _ -> }.out else YoutubeDL.getInstance().execute(req).out
            val parsed = parseInfo(out, link)
            if (yt) {
                // Kuch clients sirf 1 format (360p) dete hain: aise result ko aakhri option rakho
                if (parsed.videos.size <= 1 && client != order.last()) {
                    if (weakResult == null) { weakResult = parsed; weakClient = client }
                    continue
                }
                YtHint.client = client
            }
            return enrichTrueSizes(if (yt) parsed.copy(ytClient = client.ifEmpty { "default" }) else parsed)
        } catch (e: Exception) {
            lastErr = e
            if (!yt) break
        }
    }
    weakResult?.let { YtHint.client = weakClient; return enrichTrueSizes(it.copy(ytClient = weakClient.ifEmpty { "default" })) }
    if (!yt) sniffWebpageMedia(link)?.let { return enrichTrueSizes(it) }
    FetchErr.last = cleanErr(lastErr?.message)
    throw lastErr ?: Exception("Could not fetch")
}

private fun isOnline(ctx: Context): Boolean {
    val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

fun cleanErr(m: String?): String {
    val msg = m ?: "Unknown error"
    val line = msg.lines().lastOrNull { it.contains("ERROR") }
        ?: msg.lines().lastOrNull { it.isNotBlank() } ?: msg
    return line.replace("ERROR:", "").trim().take(220)
}

class MainVM(private val app: Application) : AndroidViewModel(app) {
    var url by mutableStateOf("")
    var phase by mutableStateOf(Phase.IDLE)
    var info by mutableStateOf<MediaInfo?>(null)
    var customTitle by mutableStateOf("")
    var editingTitle by mutableStateOf(false)
    var tab by mutableIntStateOf(0)          // 0 = Video, 1 = Audio MP3
    var viewTab by mutableIntStateOf(0)      // 0 = Ready/Now, 1 = Saved
    var savedFilter by mutableIntStateOf(0)  // 0 = All, 1 = Video, 2 = MP3
    var error by mutableStateOf("")
    var browserLink by mutableStateOf<String?>(null)
    var noRestart = false
    var engineReady by mutableStateOf(false)
    var engineMsg by mutableStateOf("Preparing engine…")
    private var updating = false
    private var autoStart = false
    private var seq = 0 // cancel ke baad purana result ignore
    private val prefs = app.getSharedPreferences("getin", Context.MODE_PRIVATE)
    private var lastClip: String = prefs.getString("last_clip", "") ?: ""

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                Engine.init(app)
            } catch (e: Exception) {
                engineMsg = "Engine error: ${e.message}"
                withContext(Dispatchers.Main) {
                    if (autoStart) {
                        autoStart = false
                        error = engineMsg
                        phase = Phase.ERROR
                    }
                }
                return@launch
            }
            val now = System.currentTimeMillis()
            // Update har open par, lekin fetch ko roke bina (max 6 sec intezaar)
            val upd = kotlinx.coroutines.CompletableDeferred<Unit>()
            launch {
                engineMsg = "Updating engine…"
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(app)
                    prefs.edit().putLong("upd", now).apply()
                } catch (e: Exception) {
                }
                engineMsg = ""
                upd.complete(Unit)
            }
            kotlinx.coroutines.withTimeoutOrNull(6_000L) { upd.await() }
            withContext(Dispatchers.Main) {
                engineReady = true
                engineMsg = ""
                if (autoStart) {
                    autoStart = false
                    analyze()
                }
            }
        }
    }

    fun updateEngine() {
        if (!engineReady || updating) return
        updating = true
        engineMsg = "Updating engine…"
        viewModelScope.launch(Dispatchers.IO) {
            val r: String? = try {
                YoutubeDL.getInstance().updateYoutubeDL(app)?.toString()
            } catch (e: Exception) {
                "FAIL"
            }
            if (r != "FAIL") prefs.edit().putLong("upd", System.currentTimeMillis()).apply()
            engineMsg = when (r) {
                "ALREADY_UP_TO_DATE" -> "Engine already latest ✓"
                "DONE" -> "Engine updated ✓"
                "FAIL" -> "Update failed — check your internet"
                else -> "Update check done ✓"
            }
            updating = false
        }
    }

    fun onClipboard(text: String) {
        val link = extractUrl(text) ?: return
        if (link == lastClip || phase == Phase.LOADING) return
        receiveShared(link)
    }

    fun receiveShared(text: String) {
        extractUrl(text)?.let {
            lastClip = it
            prefs.edit().putString("last_clip", it).apply()
        }
        url = text
        info = null
        customTitle = ""
        editingTitle = false
        error = ""
        viewTab = 0
        phase = Phase.IDLE
        analyze()
    }

    fun dismiss() {
        FetchCtl.cancelCurrent()
        seq++
        autoStart = false
        browserLink = null
        url = ""
        info = null
        customTitle = ""
        editingTitle = false
        error = ""
        phase = Phase.IDLE
    }

    fun analyze() {
        val link = extractUrl(url)
        if (link == null) {
            error = "Enter a valid link (https://...)"
            phase = Phase.ERROR
            return
        }
        editingTitle = false
        viewTab = 0
        phase = Phase.LOADING
        error = ""
        browserLink = null
        if (!engineReady) {
            // Engine tayyar hote hi fetching khud chalu hogi
            if (engineMsg.startsWith("Engine error")) {
                error = engineMsg
                phase = Phase.ERROR
            } else autoStart = true
            return
        }
        FetchCtl.cancelCurrent()
        val my = ++seq
        val pid = "fetch-$my"
        FetchCtl.current = pid
        // Slow ya fail: error dikhane ke bajay browser
        viewModelScope.launch {
            kotlinx.coroutines.delay(if (YtHint.isYoutube(link)) 75_000L else if (isPopularLink(link)) 40_000L else 10_000L)
            if (my == seq && phase == Phase.LOADING) fallBack(link)
        }
        viewModelScope.launch(Dispatchers.IO) {
            val agent = if (IG_STORY.containsMatchIn(link))
                mapOf("User-Agent" to android.webkit.WebSettings.getDefaultUserAgent(app).replace("; wv", ""))
            else emptyMap()
            val result = runCatching { fetchInfo(link, agent, pid) }
            withContext(Dispatchers.Main) {
                if (my != seq) return@withContext
                val mi = result.getOrNull()
                if (mi == null) fallBack(link) else {
                    tab = if (mi.videos.isEmpty()) 1 else 0
                    info = mi
                    customTitle = mi.title
                    editingTitle = false
                    phase = Phase.READY
                }
            }
        }
    }

    private val softTried = mutableSetOf<String>()

    private fun fallBack(link: String) {
        FetchCtl.cancelCurrent()
        seq++
        // YouTube: pehle purani yaadasht saaf karke ek baar andar hi dobara try
        if (YtHint.isYoutube(link) && isOnline(app) && softTried.add(link)) {
            YtHint.client = ""
            url = link
            analyze()
            return
        }
        // YouTube: browser kholne se pehle ek baar app khud band-khul ke dobara try karta hai
        if (!noRestart && YtHint.isYoutube(link) && isOnline(app) && Restart.retryFetch(app, link)) return
        if (isOnline(app)) {
            browserLink = link
        } else {
            error = "No internet connection"
            phase = Phase.ERROR
        }
    }

    fun enqueueDirect(audio: Boolean, index: Int) {
        val i = info ?: return
        val finalTitle = customTitle.trim().ifEmpty { i.title }
        val finalInfo = i.copy(title = finalTitle)
        val v = if (audio || finalInfo.videos.isEmpty()) null else finalInfo.videos[index.coerceIn(0, finalInfo.videos.size - 1)]
        val a = if (audio || finalInfo.videos.isEmpty()) finalInfo.audios[index.coerceIn(0, finalInfo.audios.size - 1)] else null
        Queue.add(app, finalInfo, audio || finalInfo.videos.isEmpty(), v, a)
        url = ""
        info = null
        customTitle = ""
        editingTitle = false
        error = ""
        phase = Phase.IDLE
        viewTab = 1
    }
}
