package app.getin

import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray

private val Dim = Color(0xFF8A8A93)
private val Line = Color(0xFF1E1E22)

@Composable
private fun Pill(text: String, filled: Boolean = false, onClick: () -> Unit) {
    Text(
        text, color = if (filled) Color.Black else Color.White, fontSize = 12.sp,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (filled) Color.White else Line)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

class BrowserActivity : ComponentActivity() {
    private val found = mutableStateListOf<String>()
    private var address by mutableStateOf("")
    private var showList by mutableStateOf(false)
    private lateinit var web: WebView

    private fun addMedia(u: String) {
        if (!u.startsWith("http") || u.contains("bytestart=")) return
        // Alag folder ki nayi manifest = user ne doosra video chalaya
        val first = found.lastOrNull { isManifest(it) }
        if (first != null && isManifest(u) && !u.substringBefore('?').startsWith(first.substringBefore('?').substringBeforeLast('/'))) found.clear()
        if (u !in found) found.add(0, u)
        if (found.size > 25) found.removeAt(0) // master (aakhri) bacha rahe
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Queue.load(this)
        web = WebView(this).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    found.clear()
                    address = url
                }
                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    if (url.substringBefore('#') != address.substringBefore('#')) found.clear()
                    address = url
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url.toString()
                    if (isVideoUrl(u) || isAudioUrl(u)) view.post { addMedia(u) }
                    return null
                }
                // Sirf http/https; intent:// wale app-redirect ads block
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.url.scheme !in listOf("http", "https")
            }
            loadUrl(intent.getStringExtra("url") ?: "https://www.google.com")
        }
        setContent { Screen() }
    }

    private fun go(text: String) {
        val t = text.trim()
        web.loadUrl(
            when {
                t.startsWith("http") -> t
                t.contains('.') && !t.contains(' ') -> "https://$t"
                else -> "https://www.google.com/search?q=" + android.net.Uri.encode(t)
            }
        )
    }

    private fun add(info: MediaInfo, v: VideoOpt?, a: AudioOpt?) {
        Queue.add(this, info, v == null, v, a)
        Toast.makeText(this, "Added to queue. Check Saved.", Toast.LENGTH_SHORT).show()
        showList = false
    }

    private suspend fun load(target: String, isPage: Boolean): MediaInfo? {
        val page = web.url ?: return null
        val title = web.title?.takeIf { it.isNotBlank() } ?: "Web media"
        val headers = mutableMapOf("User-Agent" to web.settings.userAgentString, "Referer" to page)
        CookieManager.getInstance().getCookie(target)?.let { headers["Cookie"] = it }
        val got = withContext(Dispatchers.IO) {
            runCatching { fetchInfo(target, if (isPage) emptyMap() else headers) }.getOrNull()
        }
        if (isPage) return got
        val js = "(function(){var m=document.querySelector('meta[property=\"og:image\"]');return m?m.content:''})()"
        val thumb = suspendCoroutine<String?> { c ->
            web.evaluateJavascript(js) { r ->
                c.resume(runCatching { JSONArray("[$r]").getString(0) }.getOrNull()?.takeIf { it.startsWith("http") })
            }
        }
        val host = android.net.Uri.parse(page).host.orEmpty()
        val base = got ?: MediaInfo(
            webUrl = target, title = title, uploader = host, thumb = null, duration = 0, site = "Web",
            videos = if (isAudioUrl(target)) emptyList() else listOf(VideoOpt(0, "Video", "Web", 0L, target)),
            audios = listOf(AudioOpt(0, "Best MP3", "Web")), bestAudioUrl = target
        )
        return base.copy(thumb = base.thumb ?: thumb, title = title, uploader = host, reqHeaders = base.reqHeaders + headers, referer = page)
    }

    @Composable
    private fun Screen() {
        var typed by remember(address) { mutableStateOf(address) }
        var info by remember { mutableStateOf<MediaInfo?>(null) }
        var failedPage by remember { mutableStateOf("") }
        var hint by remember { mutableStateOf("") }
        val haptic = LocalHapticFeedback.current
        // Master playlist pehle load hoti hai, aur list me sabse aakhir me hoti hai
        val stream = found.lastOrNull { isManifest(it) } ?: found.lastOrNull { isVideoUrl(it) } ?: found.lastOrNull()
        val pageTarget = address.takeIf { isPopularLink(it) && it != failedPage }
        val target = pageTarget ?: stream

        LaunchedEffect(target) {
            info = null
            showList = false
            if (target == null) return@LaunchedEffect
            hint = "Getting qualities…"
            delay(1200)
            val isPage = target == pageTarget
            val r = load(target, isPage)
            if (r == null) {
                if (isPage) failedPage = target
                return@LaunchedEffect
            }
            info = r
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            hint = "Ready ✓"
            delay(2000)
            hint = ""
        }
        BackHandler {
            if (showList) showList = false else if (web.canGoBack()) web.goBack() else finish()
        }
        val label = when {
            target != null -> hint
            address.contains("google.") -> ""
            else -> "▶ Play the video once"
        }
        val shake = remember { Animatable(0f) }
        LaunchedEffect(info) {
            if (info != null) for (angle in listOf(-14f, 12f, -8f, 5f, 0f)) shake.animateTo(angle, tween(110))
        }
        Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("✕") { finish() }
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(50)).background(Color(0xFF141417))
                        .border(1.dp, Color(0xFF2A2A30), RoundedCornerShape(50)).padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = typed, onValueChange = { typed = it }, singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { go(typed) }),
                        modifier = Modifier.weight(1f)
                    )
                    Text("↻", color = Color.White, fontSize = 18.sp,
                        modifier = Modifier.clip(CircleShape).clickable { web.reload() }.padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
            HorizontalLine()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
                val ready = info
                if (showList && ready != null) {
                    Sheet(ready, Modifier.align(Alignment.BottomCenter))
                } else Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (label.isNotEmpty()) {
                        Text(
                            label, color = Color.White, fontSize = 12.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF0B0B0D))
                                .border(1.dp, Color(0xFF2A2A30), RoundedCornerShape(50))
                                .padding(horizontal = 13.dp, vertical = 8.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Box(
                        Modifier.size(60.dp).graphicsLayer { rotationZ = shake.value; alpha = if (ready != null) 1f else 0.75f }
                            .clip(CircleShape)
                            .background(if (ready != null) Color.White else Color(0xFF27272A))
                            .clickable(enabled = ready != null) { showList = true },
                        contentAlignment = Alignment.Center
                    ) {
                        if (target != null && ready == null) CircularProgressIndicator(Modifier.size(54.dp), color = Color.White, strokeWidth = 2.dp)
                        Text("↓", color = if (ready != null) Color.Black else Color(0xFFA1A1AA), fontSize = 26.sp)
                    }
                }
            }
        }
    }

    // Fetch result jaisa hi look
    @Composable
    private fun Sheet(info: MediaInfo, modifier: Modifier) {
        var name by remember(info) { mutableStateOf(info.title) }
        var editing by remember(info) { mutableStateOf(false) }
        var mp3 by remember(info) { mutableStateOf(false) }
        val isAudio = mp3 || info.videos.isEmpty()
        fun pick(v: VideoOpt?, a: AudioOpt?) = add(info.copy(title = name.trim().ifEmpty { info.title }), v, a)
        Column(
            modifier.fillMaxWidth().heightIn(max = 460.dp)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Color.Black)
                .border(1.dp, Color(0xFF2A2A30), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .verticalScroll(rememberScrollState()).padding(14.dp)
        ) {
            Column(Modifier.fillMaxWidth().border(1.dp, Color(0xFF1E1E23), RoundedCornerShape(20.dp)).padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GPill("✕", false, small = true) { showList = false }
                }
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(86.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF0B0B0D))) {
                        if (info.thumb != null) AsyncImage(
                            model = info.thumb, contentDescription = "Thumbnail",
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        if (editing) BasicTextField(
                            value = name, onValueChange = { name = it }, maxLines = 3,
                            textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                            cursorBrush = SolidColor(Color.White), modifier = Modifier.fillMaxWidth()
                        ) else Text(name, color = Color.White, fontSize = 13.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(info.uploader, fmtDur(info.duration)).filter { it.isNotEmpty() }.joinToString(" · "),
                            color = Dim, fontSize = 10.5.sp, maxLines = 1
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GPill(if (editing) "Done" else "✎ Edit name", editing, small = true) { editing = !editing }
                }
            }
            if (info.videos.isNotEmpty()) Row(
                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MiniToggleChip("Video", !isAudio) { mp3 = false }
                MiniToggleChip("MP3", isAudio) { mp3 = true }
            }
            if (!isAudio) info.videos.forEachIndexed { i, v ->
                MinimalQualityRow(v.label, v.tag, if (v.size > 0L) fmtSize(v.size) else "", i < info.videos.lastIndex) { pick(v, null) }
            } else info.audios.forEachIndexed { i, a ->
                MinimalQualityRow(a.label, a.sub, if (a.size > 0L) fmtSize(a.size) else "", i < info.audios.lastIndex) { pick(null, a) }
            }
        }
    }

    private fun isManifest(u: String) = u.substringBefore('?').let { it.endsWith(".m3u8") || it.endsWith(".mpd") }

    @Composable
    private fun HorizontalLine() = Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
