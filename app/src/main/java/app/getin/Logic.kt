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
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val KEY_ENGINE_TS = "engine_ts"
private const val ENGINE_TTL_MS = 12L * 60L * 60L * 1000L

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
        VideoOpt(e.value[0].toInt(), "${q}p", tag, e.value[1])
    }
    if (videos.isEmpty() && !(anyAudioOnly && !anyVideo)) {
        videos = listOf(VideoOpt(0, "Best available", "Auto", 0L))
    }

    val audios = ArrayList<AudioOpt>()
    val origSub = if (srcAbr > 0) "${srcExt.uppercase()} · ~$srcAbr kbps · no re-encode" else "Source quality · no re-encode"
    audios.add(AudioOpt(0, "Original", origSub))
    for (t in listOf(320, 192, 160, 128)) {
        if (srcAbr == 0 || t <= srcAbr + 8) audios.add(AudioOpt(t, "MP3 $t kbps", "Converted"))
    }
    if (audios.size == 1) audios.add(AudioOpt(128, "MP3 128 kbps", "Converted"))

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

fun saveToDownloads(ctx: Context, f: File): Pair<Uri, String> {
    val ext = f.extension.lowercase()
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/GetIn")
    }
    val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: throw Exception("Downloads me save nahi ho paya")
    ctx.contentResolver.openOutputStream(uri)?.use { out ->
        f.inputStream().use { it.copyTo(out) }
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
    var tab by mutableIntStateOf(0)
    var selVideo by mutableIntStateOf(0)
    var selAudio by mutableIntStateOf(0)
    var error by mutableStateOf("")
    var engineReady by mutableStateOf(false)
    var engineMsg by mutableStateOf("Preparing engine…")
    private var updating = false
    private var autoStart = false
    private var lastAuto = ""

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                Engine.init(app)
            } catch (e: Exception) {
                engineMsg = "Engine error: ${e.message}"
                return@launch
            }
            val sp = app.getSharedPreferences("getin", Context.MODE_PRIVATE)
            val last = sp.getLong(KEY_ENGINE_TS, 0L)
            val fresh = System.currentTimeMillis() - last < ENGINE_TTL_MS
            if (!fresh) {
                engineMsg = "Updating engine…"
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(app)
                    sp.edit().putLong(KEY_ENGINE_TS, System.currentTimeMillis()).apply()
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
            if (r != "FAIL") {
                app.getSharedPreferences("getin", Context.MODE_PRIVATE).edit()
                    .putLong(KEY_ENGINE_TS, System.currentTimeMillis()).apply()
            }
            engineMsg = when (r) {
                "ALREADY_UP_TO_DATE" -> "Engine already latest ✓"
                "DONE" -> "Engine updated ✓"
                "FAIL" -> "Update failed — internet check karo"
                else -> "Update check done ✓"
            }
            updating = false
        }
    }

    fun autoFromClipboard(raw: String?) {
        val link = extractUrl(raw ?: "") ?: return
        if (link == lastAuto) return
        lastAuto = link
        if (phase == Phase.LOADING) return
        if (info != null && url.isNotBlank()) return
        url = link
        info = null
        phase = Phase.IDLE
        if (engineReady) analyze() else autoStart = true
    }

    fun receiveShared(text: String) {
        lastAuto = extractUrl(text) ?: ""
        url = text
        info = null
        phase = Phase.IDLE
        if (engineReady) analyze() else autoStart = true
    }

    fun analyze() {
        val link = extractUrl(url)
        if (link == null) {
            error = "Valid link daalo (https://...)"
            phase = Phase.ERROR
            return
        }
        phase = Phase.LOADING
        error = ""
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val req = YoutubeDLRequest(link)
                req.addOption("-J")
                req.addOption("--no-playlist")
                req.addOption("--no-warnings")
                req.addOption("--socket-timeout", "8")
                req.addOption("--retries", "1")
                req.addOption("--extractor-retries", "1")
                req.addOption("--retry-sleep", "1")
                val resp = YoutubeDL.getInstance().execute(req)
                val mi = parseInfo(resp.out, link)
                selVideo = 0
                selAudio = 0
                tab = if (mi.videos.isEmpty()) 1 else 0
                info = mi
                phase = Phase.READY
            } catch (e: Exception) {
                error = cleanErr(e.message)
                phase = Phase.ERROR
            }
        }
    }

    fun enqueue() {
        val i = info ?: return
        val audio = i.videos.isEmpty() || tab == 1
        val v = if (audio) null else i.videos[selVideo.coerceIn(0, i.videos.size - 1)]
        val a = if (audio) i.audios[selAudio.coerceIn(0, i.audios.size - 1)] else null
        Queue.add(app, i, audio, v, a)
        url = ""
        info = null
        phase = Phase.IDLE
    }
}
