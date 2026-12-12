package app.getin

import android.app.Application
import android.content.ContentValues
import android.content.Context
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
    val needsAudio: Boolean = false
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
    val reqHeaders: Map<String, String> = emptyMap()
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

private fun probeContentLength(rawUrl: String, headers: Map<String, String>): Long {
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
        reqHeaders = bestAudioHeaders
    )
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

fun sanitizeFilename(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(100)

fun saveToMedia(
    ctx: Context,
    f: File,
    isAudio: Boolean,
    customTitle: String? = null,
    artist: String? = null
): Pair<Uri, String> {
    val ext = f.extension.lowercase().ifEmpty { if (isAudio) "mp3" else "mp4" }
    val mime = when (ext) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "webm" -> if (isAudio) "audio/webm" else "video/webm"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (isAudio) "audio/mpeg" else "video/mp4"
    }
    val cleanTitle = customTitle?.let { sanitizeFilename(it) }.orEmpty()
    val displayName = if (cleanTitle.isNotEmpty()) "$cleanTitle.$ext" else f.name
    val targetUri = if (isAudio) {
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    } else {
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
    val relPath = if (isAudio) {
        Environment.DIRECTORY_MUSIC + "/GetIn"
    } else {
        Environment.DIRECTORY_MOVIES + "/GetIn"
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
        if (isAudio) {
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            if (cleanTitle.isNotEmpty()) put(MediaStore.Audio.Media.TITLE, cleanTitle)
            val cleanArtist = artist?.trim().orEmpty()
            if (cleanArtist.isNotEmpty()) put(MediaStore.Audio.Media.ARTIST, cleanArtist)
            put(MediaStore.Audio.Media.ALBUM, "GetIn")
        } else {
            if (cleanTitle.isNotEmpty()) put(MediaStore.Video.Media.TITLE, cleanTitle)
        }
    }
    val uri = ctx.contentResolver.insert(targetUri, values)
        ?: throw Exception("Save nahi ho paya")
    try {
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            f.inputStream().use { it.copyTo(out) }
        }
        val doneValues = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        ctx.contentResolver.update(uri, doneValues, null, null)
    } catch (e: Exception) {
        ctx.contentResolver.delete(uri, null, null)
        throw e
    }
    f.delete()
    return Pair(uri, mime)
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
    var engineReady by mutableStateOf(false)
    var engineMsg by mutableStateOf("Preparing engine…")
    private var updating = false
    private var autoStart = false
    private val prefs = app.getSharedPreferences("getin", Context.MODE_PRIVATE)
    private var lastClip: String = prefs.getString("last_clip", "") ?: ""

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                Engine.init(app)
            } catch (e: Exception) {
                engineMsg = "Engine error: ${e.message}"
                return@launch
            }
            val now = System.currentTimeMillis()
            if (now - prefs.getLong("upd", 0L) > 12 * 3600 * 1000L) {
                engineMsg = "Updating engine…"
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(app)
                    prefs.edit().putLong("upd", now).apply()
                } catch (e: Exception) {
                }
            }
            engineReady = true
            engineMsg = ""
            if (autoStart) {
                autoStart = false
                analyze()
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
                "FAIL" -> "Update failed — internet check karo"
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
        if (engineReady) analyze() else autoStart = true
    }

    fun dismiss() {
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
            error = "Valid link daalo (https://...)"
            phase = Phase.ERROR
            return
        }
        editingTitle = false
        viewTab = 0
        phase = Phase.LOADING
        error = ""
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val req = YoutubeDLRequest(link)
                req.addOption("-J")
                req.addOption("--no-playlist")
                req.addOption("--no-warnings")
                req.addOption("--no-check-certificates")
                req.addOption("--geo-bypass")
                req.addOption("--extractor-retries", "3")
                req.addOption("--socket-timeout", "25")
                val resp = YoutubeDL.getInstance().execute(req)
                val parsed = parseInfo(resp.out, link)
                val mi = enrichTrueSizes(parsed)
                tab = if (mi.videos.isEmpty()) 1 else 0
                info = mi
                customTitle = mi.title
                editingTitle = false
                phase = Phase.READY
            } catch (e: Exception) {
                error = cleanErr(e.message)
                phase = Phase.ERROR
            }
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
