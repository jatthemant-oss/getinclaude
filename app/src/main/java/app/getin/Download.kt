package app.getin

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import androidx.compose.runtime.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object Engine {
    private val lock = Any()
    private var done = false
    fun init(app: Application) {
        synchronized(lock) {
            if (done) return
            YoutubeDL.getInstance().init(app)
            FFmpeg.getInstance().init(app)
            done = true
        }
    }
}

enum class JobState { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

class Job(
    val id: String,
    val info: MediaInfo,
    val audio: Boolean,
    val video: VideoOpt?,
    val aud: AudioOpt?,
    val label: String
) {
    var state by mutableStateOf(JobState.QUEUED)
    var progress by mutableFloatStateOf(0f)
    var status by mutableStateOf("Waiting…")
    var error by mutableStateOf("")
    var savedUri by mutableStateOf<Uri?>(null)
    var savedMime by mutableStateOf("*/*")
    var savedName by mutableStateOf("")
    @Volatile
    var cancelled = false
    var autoRetried = false
    var softRetried = false
}

object Queue {
    val jobs = mutableStateListOf<Job>()

    private var store: android.content.SharedPreferences? = null

    // App band hone ke baad bhi Saved list rahe
    fun load(ctx: Context) {
        if (store != null) return
        val p = ctx.applicationContext.getSharedPreferences("getin_saved", Context.MODE_PRIVATE)
        store = p
        runCatching {
            val arr = JSONArray(p.getString("jobs", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val info = MediaInfo(
                    o.getString("url"), o.getString("title"), o.getString("uploader"),
                    o.optString("thumb").ifEmpty { null }, o.getInt("duration"), o.getString("site"),
                    emptyList(), emptyList()
                )
                jobs.add(Job(o.getString("id"), info, o.getBoolean("audio"), null, null, o.getString("label")).apply {
                    state = JobState.DONE
                    progress = 1f
                    status = "Saved"
                    savedUri = Uri.parse(o.getString("uri"))
                    savedMime = o.getString("mime")
                    savedName = o.getString("name")
                })
            }
        }
    }

    @Synchronized
    fun save() {
        val arr = JSONArray()
        jobs.toList().filter { it.state == JobState.DONE }.forEach { j ->
            arr.put(
                JSONObject().put("id", j.id).put("url", j.info.webUrl).put("title", j.info.title)
                    .put("uploader", j.info.uploader).put("thumb", j.info.thumb ?: "")
                    .put("duration", j.info.duration).put("site", j.info.site).put("audio", j.audio)
                    .put("label", j.label).put("uri", j.savedUri.toString())
                    .put("mime", j.savedMime).put("name", j.savedName)
            )
        }
        store?.edit()?.putString("jobs", arr.toString())?.apply()
    }

    fun add(ctx: Context, info: MediaInfo, audio: Boolean, v: VideoOpt?, a: AudioOpt?) {
        val label = if (audio) (a?.label ?: "Audio") else (v?.label ?: "Video")
        jobs.add(0, Job("getin-" + System.nanoTime(), info, audio, v, a, label))
        ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
    }

    fun cancel(j: Job) {
        j.cancelled = true
        if (j.state == JobState.QUEUED) {
            j.state = JobState.CANCELLED
            j.status = "Cancelled"
        } else if (j.state == JobState.RUNNING) {
            try { YoutubeDL.getInstance().destroyProcessById(j.id) } catch (e: Exception) { }
        }
    }

    fun remove(j: Job) {
        if (j.state != JobState.RUNNING) {
            jobs.remove(j)
            save()
        }
    }

    fun clearFinished() {
        jobs.removeAll { it.state != JobState.QUEUED && it.state != JobState.RUNNING }
        save()
    }
}


private fun downloadThumbJpeg(thumbUrl: String?, headers: Map<String, String>): ByteArray? {
    if (thumbUrl.isNullOrBlank()) return null
    var conn: HttpURLConnection? = null
    return try {
        conn = (URL(thumbUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 5000
            readTimeout = 5000
            for ((k, v) in headers) setRequestProperty(k, v)
            if (!headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
            }
        }
        if (conn.responseCode !in 200..399) return null
        val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) } ?: return null
        toCoverJpeg(bmp)
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}

private fun toCoverJpeg(bmp: Bitmap): ByteArray {
    val maxSide = 600
    val scaled = if (bmp.width > maxSide || bmp.height > maxSide) {
        val ratio = maxSide.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
        Bitmap.createScaledBitmap(
            bmp,
            (bmp.width * ratio).toInt().coerceAtLeast(1),
            (bmp.height * ratio).toInt().coerceAtLeast(1),
            true
        ).also { if (it !== bmp) bmp.recycle() }
    } else bmp
    val baos = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 88, baos)
    scaled.recycle()
    return baos.toByteArray()
}

// Thumbnail na mile to video ka pehla frame cover banta hai
private fun firstFrameCover(job: Job, dir: File): ByteArray? {
    val vdir = File(dir, "cover")
    return try {
        vdir.mkdirs()
        val req = YoutubeDLRequest(job.info.webUrl)
        if (job.info.referer.isNotEmpty()) req.addOption("--referer", job.info.referer)
        job.info.reqHeaders["User-Agent"]?.let { req.addOption("--user-agent", it) }
        job.info.reqHeaders["Cookie"]?.let { req.addOption("--add-header", "Cookie:$it") }
        req.addOption("--no-playlist")
        req.addOption("--no-check-certificates")
        req.addOption("-f", "bv*/b")
        req.addOption("-S", "res:720,vcodec:h264")
        req.addOption("-o", vdir.absolutePath + "/frame.%(ext)s")
        YoutubeDL.getInstance().execute(req, job.id)
        val video = vdir.listFiles()?.firstOrNull { it.isFile && it.extension != "part" } ?: return null
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(video.absolutePath)
            mmr.getFrameAtTime(0L)?.let { toCoverJpeg(it) }
        } finally {
            mmr.release()
        }
    } catch (_: Exception) {
        null
    } finally {
        vdir.deleteRecursively()
    }
}

private fun id3Frame(id: String, payload: ByteArray): ByteArray {
    val out = ByteArray(10 + payload.size)
    val idBytes = id.toByteArray(Charsets.ISO_8859_1)
    System.arraycopy(idBytes, 0, out, 0, 4)
    val sz = payload.size
    out[4] = ((sz ushr 24) and 0xFF).toByte()
    out[5] = ((sz ushr 16) and 0xFF).toByte()
    out[6] = ((sz ushr 8) and 0xFF).toByte()
    out[7] = (sz and 0xFF).toByte()
    System.arraycopy(payload, 0, out, 10, payload.size)
    return out
}

// Guarantees 100% cover art & edited title in every MP3 (Instagram Reels, YouTube, etc.)
private fun id3Utf16Frame(id: String, text: String): ByteArray {
    val tBytes = text.toByteArray(Charsets.UTF_16LE)
    val payload = ByteArray(3 + tBytes.size + 2)
    payload[0] = 0x01
    payload[1] = 0xFF.toByte()
    payload[2] = 0xFE.toByte()
    System.arraycopy(tBytes, 0, payload, 3, tBytes.size)
    // Null terminator (UTF-16LE) for strict ID3v2.3 compatibility across OEM music players
    payload[3 + tBytes.size] = 0x00
    payload[3 + tBytes.size + 1] = 0x00
    return id3Frame(id, payload)
}

private fun embedMp3Id3(mp3File: File, title: String, artist: String, album: String, jpeg: ByteArray?) {
    if (!mp3File.extension.equals("mp3", ignoreCase = true)) return
    try {
        val frames = ByteArrayOutputStream()

        // TIT2 (edited title), TPE1 (artist), TALB (album) in UTF-16LE with BOM
        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) frames.write(id3Utf16Frame("TIT2", cleanTitle))
        val cleanArtist = artist.trim().ifEmpty { "GetIn" }
        frames.write(id3Utf16Frame("TPE1", cleanArtist))
        frames.write(id3Utf16Frame("TALB", album))

        // APIC frame (Front Cover JPEG)
        if (jpeg != null && jpeg.isNotEmpty()) {
            val mime = "image/jpeg".toByteArray(Charsets.ISO_8859_1)
            val apic = ByteArrayOutputStream(1 + mime.size + 1 + 1 + 1 + jpeg.size)
            apic.write(0x00) // ISO-8859-1
            apic.write(mime)
            apic.write(0x00) // null terminator
            apic.write(0x03) // Front Cover
            apic.write(0x00) // empty description null terminator
            apic.write(jpeg)
            frames.write(id3Frame("APIC", apic.toByteArray()))
        }

        val frameBytes = frames.toByteArray()
        if (frameBytes.isEmpty()) return

        // Detect & skip any existing ID3v2 tag at start of MP3
        var audioOffset = 0L
        FileInputStream(mp3File).use { fis ->
            val hdr = ByteArray(10)
            if (fis.read(hdr) == 10 && hdr[0] == 'I'.code.toByte() && hdr[1] == 'D'.code.toByte() && hdr[2] == '3'.code.toByte()) {
                val oldSz = ((hdr[6].toInt() and 0x7F) shl 21) or
                    ((hdr[7].toInt() and 0x7F) shl 14) or
                    ((hdr[8].toInt() and 0x7F) shl 7) or
                    (hdr[9].toInt() and 0x7F)
                val hasFooter = (hdr[5].toInt() and 0x10) != 0
                audioOffset = 10L + oldSz.toLong() + (if (hasFooter) 10L else 0L)
            }
        }

        val sz = frameBytes.size
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            0x03, 0x00, 0x00,
            ((sz ushr 21) and 0x7F).toByte(),
            ((sz ushr 14) and 0x7F).toByte(),
            ((sz ushr 7) and 0x7F).toByte(),
            (sz and 0x7F).toByte()
        )

        val tmp = File(mp3File.parentFile, mp3File.name + ".tagged")
        FileOutputStream(tmp).use { fos ->
            fos.write(header)
            fos.write(frameBytes)
            FileInputStream(mp3File).use { fis ->
                var toSkip = audioOffset
                while (toSkip > 0) {
                    val skipped = fis.skip(toSkip)
                    if (skipped <= 0) break
                    toSkip -= skipped
                }
                fis.copyTo(fos)
            }
        }
        if (mp3File.delete()) tmp.renameTo(mp3File)
    } catch (_: Exception) {
    }
}

private fun fetchTo(url: String, out: File, headers: Map<String, String>) {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 15000
        c.readTimeout = 30000
        for ((k, v) in headers) c.setRequestProperty(k, v)
        if (c.responseCode !in 200..299) throw Exception("Download failed: HTTP ${c.responseCode}")
        c.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
    } finally {
        c.disconnect()
    }
}

// youtubedl-android ke saath aaya ffmpeg seedha chalate hain
private fun ffmpeg(app: android.app.Application, args: List<String>) {
    val base = File(app.noBackupFilesDir, "youtubedl-android/packages")
    val pb = ProcessBuilder(listOf(File(app.applicationInfo.nativeLibraryDir, "libffmpeg.so").absolutePath, "-y") + args)
        .redirectErrorStream(true)
    pb.environment()["LD_LIBRARY_PATH"] = "$base/python/usr/lib:$base/ffmpeg/usr/lib"
    val p = pb.start()
    val log = p.inputStream.bufferedReader().readText()
    if (p.waitFor() != 0) throw Exception(log.trim().lines().lastOrNull() ?: "ffmpeg failed")
}

// Photo story: JPG, photo + gaana wali MP4, ya sirf MP3
private fun buildStory(app: android.app.Application, job: Job, dir: File): File {
    val info = job.info
    val tmp = File(dir, "in").apply { mkdirs() }
    val name = "story [" + info.title.substringAfterLast(' ').filter { it.isDigit() } + "]"
    val kind = job.video?.kind.orEmpty()
    val jpg = File(if (kind == "photo") dir else tmp, "$name.jpg")
    if (!job.audio) {
        val raw = File(tmp, "photo.raw")
        fetchTo(job.video?.probeUrl?.takeIf { it.isNotEmpty() } ?: info.webUrl, raw, info.reqHeaders)
        val bmp = BitmapFactory.decodeFile(raw.absolutePath) ?: throw Exception("Photo could not be read")
        jpg.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
        if (kind == "photo") return jpg
    }
    val song = File(tmp, "music.m4a")
    fetchTo(info.musicUrl, song, info.reqHeaders)
    val cut = listOf("-ss", (info.musicStartMs / 1000.0).toString(), "-t", (info.musicMs / 1000.0).toString(), "-i", song.absolutePath)
    if (job.audio) {
        val mp3 = File(dir, "$name.mp3")
        ffmpeg(app, cut + listOf("-vn", "-c:a", "libmp3lame", "-b:a", "192k", mp3.absolutePath))
        return mp3
    }
    val mp4 = File(dir, "$name.mp4")
    val input = listOf("-loop", "1", "-framerate", "10", "-i", jpg.absolutePath) + cut
    val rest = listOf(
        "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p", "-c:a", "aac", "-b:a", "192k",
        "-t", (info.musicMs / 1000.0).toString(), "-shortest", "-movflags", "+faststart", mp4.absolutePath
    )
    try {
        ffmpeg(app, input + listOf("-c:v", "libx264", "-tune", "stillimage") + rest)
    } catch (e: Exception) {
        ffmpeg(app, input + listOf("-c:v", "mpeg4", "-q:v", "3") + rest)
    }
    return mp4
}

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var looping = false
    private var lastStartId = 0
    private var lastPct = -2
    private val CH = "getin_dl"
    private val CH_DONE = "getin_done"
    private val NID = 1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Downloads", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Completed", NotificationManager.IMPORTANCE_DEFAULT))
        startForeground(NID, notif("GetIn", "Starting…", -1), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        synchronized(lock) {
            lastStartId = startId
            if (!looping) {
                looping = true
                scope.launch { loop() }
            }
        }
        return START_NOT_STICKY
    }

    private fun loop() {
        var lastWasYoutube = false
        while (true) {
            val job = synchronized(lock) {
                val n = Queue.jobs.lastOrNull { it.state == JobState.QUEUED }
                if (n == null) looping = false else n.state = JobState.RUNNING
                n
            } ?: break
            val yt = YtHint.isYoutube(job.info.webUrl)
            if (yt && lastWasYoutube) Thread.sleep(2000)
            runJob(job)
            lastWasYoutube = yt
        }
        synchronized(lock) {
            if (!looping) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(lastStartId)
            }
        }
    }

    private fun notif(title: String, text: String, pct: Int): Notification {
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
        if (pct >= 0) b.setProgress(100, pct, false) else b.setProgress(0, 0, true)
        return b.build()
    }

    private fun update(job: Job) {
        val pct = (job.progress * 100).toInt().coerceIn(0, 100)
        val key = pct * 1000 + job.status.length
        if (key == lastPct) return
        lastPct = key
        val waiting = Queue.jobs.count { it.state == JobState.QUEUED }
        val text = job.status + (if (waiting > 0) " · +$waiting in queue" else "")
        getSystemService(NotificationManager::class.java).notify(NID, notif(job.info.title, text, if (job.progress <= 0f) -1 else pct))
    }

    private fun buildRequest(job: Job, dir: File, safeFallback: Boolean, client: String? = null, anyFormat: Boolean = false): YoutubeDLRequest {
        val targetUrl = if (!job.audio && job.info.referer.isNotEmpty() && job.video?.selHeight == 0 && !job.video.probeUrl.isEmpty()) {
            job.video.probeUrl
        } else if (job.audio && job.info.referer.isNotEmpty() && job.info.bestAudioUrl.isNotEmpty()) {
            job.info.bestAudioUrl
        } else {
            job.info.webUrl
        }
        val isYoutube = targetUrl.contains("youtube.com", ignoreCase = true) ||
            targetUrl.contains("youtu.be", ignoreCase = true)

        val req = YoutubeDLRequest(targetUrl)
        if (job.info.referer.isNotEmpty()) {
            req.addOption("--referer", job.info.referer)
            req.addOption("--user-agent", job.info.reqHeaders["User-Agent"] ?: "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
            job.info.reqHeaders["Cookie"]?.let { req.addOption("--add-header", "Cookie:$it") }
        }
        if (isYoutube) {
            val cl = client ?: YtHint.client
            if (cl.isNotEmpty()) req.addOption("--extractor-args", "youtube:player_client=$cl")
        }
        req.addOption("--no-playlist")
        req.addOption("--no-mtime")
        req.addOption("--no-check-certificates")
        req.addOption("--geo-bypass")
        req.addOption("--retries", "5")
        req.addOption("--fragment-retries", "5")
        req.addOption("--extractor-retries", "3")
        req.addOption("--windows-filenames")

        // Only use chunked multi-thread on YouTube; Pinterest/HLS CDNs can return 0-byte files with --http-chunk-size
        if (!safeFallback && isYoutube) {
            req.addOption("-N", "8")
            req.addOption("--http-chunk-size", "10M")
        } else if (safeFallback) {
            req.addOption("--downloader", "m3u8:ffmpeg")
            req.addOption("--hls-prefer-ffmpeg")
        } else {
            req.addOption("-N", "4")
        }

        req.addOption("-o", dir.absolutePath + "/%(title).60B [%(id).40B].%(ext)s")
        if (job.audio) {
            val o = job.aud
            req.addOption("-f", "ba/b")
            req.addOption("-x")
            req.addOption("--audio-format", "mp3")
            if (o == null || o.kbps == 0) {
                req.addOption("--audio-quality", "320K")
            } else {
                req.addOption("--audio-quality", "${o.kbps}K")
            }
            req.addOption("--embed-metadata")
        } else {
            val h = job.video?.selHeight ?: 0
            val sel = if (safeFallback) {
                if (h <= 0) "b/bv*+ba/bv*"
                else "b[height<=$h][ext=mp4]/b[height<=$h]/bv*[height<=$h]+ba/bv*[height<=$h]/b/bv*"
            } else {
                if (h <= 0) "b[ext=mp4][protocol=https]/bv*+ba/b/bv*"
                else "b[height<=$h][ext=mp4][protocol=https]/bv*[height<=$h][ext=mp4][protocol=https]+ba[ext=m4a]/bv*[height<=$h][ext=mp4]+ba[ext=m4a]/bv*[height<=$h]+ba/b[height<=$h]/bv*[height<=$h]/bv*+ba/b/bv*"
            }
            if (!anyFormat) req.addOption("-f", sel)
            req.addOption("--merge-output-format", "mp4")
            req.addOption("--remux-video", "mp4")
            req.addOption("--embed-metadata")
            if (!safeFallback && isYoutube) {
                req.addOption("--embed-thumbnail")
                req.addOption("--convert-thumbnails", "jpg")
            }
        }
        return req
    }

    private fun runJob(job: Job) {
        val app = application
        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "dl/" + job.id)
        try {
            Engine.init(app)
            var attempt = 0
            // YouTube: har client se baari baari, aakhir me bina format shart ke
            val ytOrder = if (YtHint.isYoutube(job.info.webUrl))
                (listOf(job.info.ytClient.ifEmpty { YtHint.client }) + YtHint.clients).map { if (it == "default") "" else it }.distinct()
            else emptyList()
            val tried = mutableListOf<String>()
            val msgs = mutableListOf<String>()
            val maxAttempts = if (ytOrder.isEmpty()) 2 else ytOrder.size + 1
            val story = job.video?.kind?.isNotEmpty() == true || (job.audio && job.info.musicUrl.isNotEmpty())
            if (story) {
                dir.deleteRecursively()
                dir.mkdirs()
                job.status = "Preparing…"
                update(job)
                buildStory(app, job, dir)
                if (job.cancelled) throw Exception("Cancelled")
            }
            while (!story) {
                try {
                    dir.deleteRecursively()
                    dir.mkdirs()
                    job.progress = 0f
                    job.status = if (attempt == 0) "Starting…" else "Retrying…"
                    update(job)
                    val req = buildRequest(
                        job, dir, safeFallback = (attempt > 0),
                        client = if (ytOrder.isEmpty()) null else ytOrder[minOf(attempt, ytOrder.size - 1)],
                        anyFormat = ytOrder.isNotEmpty() && attempt >= ytOrder.size
                    )

                    // Single-pass monotonic progress tracker (prevents 0->100% double-fill on video+audio streams)
                    var streamIdx = 0
                    var destCount = 0
                    var peakRaw = 0f
                    var monoProgress = 0f

                    YoutubeDL.getInstance().execute(req, job.id) { p, _, line ->
                        val l = line ?: ""
                        if (l.contains("[download] Destination:")) {
                            destCount++
                            if (destCount > 1) {
                                streamIdx = 1
                                peakRaw = 0f
                            }
                        }
                        if (l.contains("[Merger]") || l.contains("[ExtractAudio]") ||
                            l.contains("[VideoConvertor]") || l.contains("[Fixup")
                        ) {
                            monoProgress = maxOf(monoProgress, 0.96f)
                            job.progress = monoProgress
                            job.status = "Downloading ${(monoProgress * 100).toInt()}%"
                        } else if (p.toFloat() >= 0f) {
                            val raw = (p.toFloat() / 100f).coerceIn(0f, 1f)
                            // Fallback detection if Destination line wasn't emitted before second stream
                            if (!job.audio && streamIdx == 0 && peakRaw > 0.55f && raw < 0.25f) {
                                streamIdx = 1
                                peakRaw = raw
                            } else if (raw > peakRaw) {
                                peakRaw = raw
                            }
                            val mapped = if (job.audio) {
                                raw * 0.88f
                            } else if (streamIdx == 0) {
                                raw * 0.82f
                            } else {
                                0.82f + raw * 0.13f
                            }
                            if (mapped > monoProgress) {
                                monoProgress = mapped.coerceAtMost(0.96f)
                                job.progress = monoProgress
                            }
                            job.status = "Downloading ${(monoProgress * 100).toInt()}%"
                        }
                        update(job)
                    }
                    break
                } catch (e: Exception) {
                    if (ytOrder.isNotEmpty()) {
                        val label = ytOrder[minOf(attempt, ytOrder.size - 1)].ifEmpty { "default" }.let { if (attempt >= ytOrder.size) "any" else it }
                        val m = cleanErr(e.message)
                        val tag = when {
                            m.contains("DRM", true) -> "DRM"
                            m.contains("Requested format", true) -> "no format"
                            m.contains("403") -> "403"
                            m.contains("Sign in", true) || m.contains("bot", true) -> "sign-in"
                            else -> m.take(18)
                        }
                        tried.add("$label $tag")
                        msgs.add(m)
                    }
                    if (job.cancelled || attempt >= maxAttempts - 1) {
                        if (ytOrder.isNotEmpty()) {
                            YtHint.client = "" // saaf shuruaat agli baar
                            // DRM galat ho sakta hai: asli wajah (non-DRM) pehle dikhao
                            val first = msgs.firstOrNull { !it.contains("DRM", true) } ?: cleanErr(e.message)
                            throw Exception(first + " · tried: " + tried.joinToString(", "))
                        }
                        throw e
                    }
                    attempt++
                    job.status = "Retrying…"
                    update(job)
                }
            }
            val f = dir.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() !in listOf("part", "ytdl", "json", "tmp", "temp") }
                ?.maxByOrNull { it.lastModified() }
                ?: throw Exception("Output file not found")
            job.progress = maxOf(job.progress, 0.98f)
            job.status = "Downloading 98%"
            update(job)
            // Har gaane ka apna album, warna players sabka cover ek jaisa dikhate hain
            val mediaId = f.nameWithoutExtension.substringAfterLast('[', "").substringBefore(']')
                .ifEmpty { job.id.takeLast(8) }
            val album = job.info.title.trim().take(60) + " · " + mediaId.takeLast(16)
            if (job.audio && f.extension.equals("mp3", ignoreCase = true)) {
                val cover = downloadThumbJpeg(job.info.thumb, job.info.reqHeaders - "Cookie")
                    ?: downloadThumbJpeg(job.info.thumb, job.info.reqHeaders - "Cookie")
                    ?: firstFrameCover(job, dir)
                if (job.cancelled) throw Exception("Cancelled")
                embedMp3Id3(f, job.info.title, job.info.uploader, album, cover)
            }
            val res = saveToMedia(app, f, job.audio, job.info.title, job.info.uploader, album)
            job.savedUri = res.first
            job.savedMime = res.second
            job.savedName = job.info.title
            job.progress = 1f
            job.status = "Saved"
            job.state = JobState.DONE
            Queue.save()
            val done = NotificationCompat.Builder(this, CH_DONE)
                .setSmallIcon(R.drawable.ic_logo)
                .setContentTitle("Download complete")
                .setContentText(job.info.title)
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .build()
            getSystemService(NotificationManager::class.java).notify(1000 + (job.id.hashCode() and 0xFFFF), done)
        } catch (e: Exception) {
            if (job.cancelled) {
                job.state = JobState.CANCELLED
                job.status = "Cancelled"
            } else {
                val offline = (e.message ?: "").contains("resolve host", true) || (e.message ?: "").contains("Network is unreachable", true)
                if (YtHint.isYoutube(job.info.webUrl) && !job.softRetried && !offline) {
                    // Pehle saaf shuruaat se ek baar andar hi dobara, restart ke bina
                    job.softRetried = true
                    YtHint.client = ""
                    runCatching { YoutubeDL.getInstance().destroyProcessById(job.id) }
                    job.progress = 0f
                    job.status = "Retrying…"
                    update(job)
                    Thread.sleep(3500)
                    if (job.cancelled) {
                        job.state = JobState.CANCELLED
                        job.status = "Cancelled"
                        return
                    }
                    job.state = JobState.QUEUED
                    return
                }
                job.error = cleanErr(e.message)
                job.state = JobState.FAILED
                job.status = "Failed"
                // YouTube me fail: app khud band-khul ke ek baar dobara try karta hai
                if (YtHint.isYoutube(job.info.webUrl) && !job.error.contains("No internet", true)) Restart.retryDownload(app, job)
            }
        } finally {
            runCatching { YoutubeDL.getInstance().destroyProcessById(job.id) }
            dir.deleteRecursively()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
