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
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Phase { IDLE, LOADING, READY, ERROR }

data class VideoOpt(val selHeight: Int, val label: String, val tag: String, val size: Long)
data class AudioOpt(val kbps: Int, val label: String, val sub: String)
data class MediaInfo(
    val webUrl: String,
    val title: String,
    val uploader: String,
    val thumb: String?,
    val duration: Int,
    val site: String,
    val videos: List<VideoOpt>,
    val audios: List<AudioOpt>
)

private fun js(o: JSONObject, k: String): String {
    val s = o.optString(k, "")
    return if (s == "null") "" else s
}

fun extractUrl(text: String): String? =
    Regex("https?://[^\\s]+").find(text)?.value?.trimEnd(')', ',', '.', '"', '\'')

fun fmtSize(b: Long): String =
    if (b >= 1_000_000_000L) String.format("%.1f GB", b / 1e9) else String.format("%.0f MB", b / 1e6)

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

    var bestAudioSize = 0L
    var srcAbr = 0
    var srcExt = ""
    var anyVideo = false
    var anyAudioOnly = false
    val vq = ArrayList<IntArray>()      // [quality, height, hasAudio]
    val vsz = ArrayList<Long>()

    for (i in 0 until fmts.length()) {
        val f = fmts.optJSONObject(i) ?: continue
        val v = js(f, "vcodec")
        val a = js(f, "acodec")
        val h = f.optInt("height", 0)
        val w = f.optInt("width", 0)
        var size = f.optLong("filesize", 0L)
        if (size <= 0L) size = f.optLong("filesize_approx", 0L)
        if (v == "none" && a.isNotEmpty() && a != "none") {
            anyAudioOnly = true
            if (size > bestAudioSize) bestAudioSize = size
            val d = f.optDouble("abr", 0.0)
            val abr = if (d.isNaN()) 0 else d.toInt()
            if (abr >= srcAbr) { srcAbr = abr; srcExt = js(f, "ext") }
        } else if (v != "none" && h > 0) {
            anyVideo = true
            val q = if (w > 0) minOf(w, h) else h
            vq.add(intArrayOf(q, h, if (a == "none") 0 else 1))
            vsz.add(size)
        }
    }

    val map = java.util.TreeMap<Int, LongArray>()
    for (k in vq.indices) {
        val q = vq[k][0]
        val cur = map.getOrPut(q) { longArrayOf(0L, 0L) }
        cur[0] = maxOf(cur[0], vq[k][1].toLong())
        if (vsz[k] > 0L) {
            val s = vsz[k] + (if (vq[k][2] == 0) bestAudioSize else 0L)
            if (s > cur[1]) cur[1] = s
        }
    }
    var videos: List<VideoOpt> = map.entries.sortedByDescending { it.key }.map { e ->
        val q = e.key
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
        VideoOpt(e.value[0].toInt(), lbl, tag, e.value[1])
    }
    if (videos.isEmpty() && !(anyAudioOnly && !anyVideo)) {
        videos = listOf(VideoOpt(0, "Best", "Auto", 0L))
    }

    val audios = ArrayList<AudioOpt>()
    val origSub = if (srcAbr > 0) "${srcExt.uppercase()} · ~${srcAbr}k · source" else "Source quality"
    audios.add(AudioOpt(0, "Original", origSub))
    for (t in listOf(320, 192, 160, 128)) {
        if (srcAbr == 0 || t <= srcAbr + 8) audios.add(AudioOpt(t, "MP3 ${t}k", "Converted"))
    }
    if (audios.size == 1) audios.add(AudioOpt(128, "MP3 128k", "Converted"))

    val thumb = js(o, "thumbnail").ifEmpty { null }
    val up = js(o, "uploader").ifEmpty { js(o, "channel") }
    val dur = o.optDouble("duration", 0.0).let { if (it.isNaN()) 0 else it.toInt() }
    return MediaInfo(
        webUrl = link,
        title = js(o, "title").ifEmpty { "Untitled" },
        uploader = up,
        thumb = thumb,
        duration = dur,
        site = js(o, "extractor_key"),
        videos = videos,
        audios = audios
    )
}

fun sanitizeFilename(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(100)

fun saveToDownloads(ctx: Context, f: File, customTitle: String? = null): Pair<Uri, String> {
    val ext = f.extension.lowercase()
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    val cleanTitle = customTitle?.let { sanitizeFilename(it) }.orEmpty()
    val displayName = if (cleanTitle.isNotEmpty()) {
        if (ext.isNotEmpty()) "$cleanTitle.$ext" else cleanTitle
    } else {
        f.name
    }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GetIn")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: throw Exception("Downloads me save nahi ho paya")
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
                req.addOption("--socket-timeout", "15")
                val resp = YoutubeDL.getInstance().execute(req)
                val mi = parseInfo(resp.out, link)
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
