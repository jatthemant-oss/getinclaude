package app.getin

import androidx.compose.material3.Text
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
        val host = android.net.Uri.parse(page).host.orEmpty()
        val base = got ?: MediaInfo(
            webUrl = target, title = title, uploader = host, thumb = null, duration = 0, site = "Web",
            videos = if (isAudioUrl(target)) emptyList() else listOf(VideoOpt(0, "Video", "Web", 0L, target)),
            audios = listOf(AudioOpt(0, "Best MP3", "Web")), bestAudioUrl = target
        )
        return base.copy(title = title, uploader = host, reqHeaders = base.reqHeaders + headers, referer = page)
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
        Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("✕") { finish() }
                BasicTextField(
                    value = typed, onValueChange = { typed = it }, singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go(typed) }),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                )
                Pill("↻") { web.reload() }
            }
            HorizontalLine()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
                Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (label.isNotEmpty()) {
                        Text(
                            label, color = Color.Black, fontSize = 12.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Box(
                        Modifier.size(56.dp).clip(CircleShape)
                            .background(if (info != null) Color(0xFFFF3B3B) else Color(0xFF52525B))
                            .clickable(enabled = info != null) { showList = !showList },
                        contentAlignment = Alignment.Center
                    ) {
                        if (target != null && info == null) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text("↓", color = Color.White, fontSize = 24.sp)
                    }
                }
            }
            val ready = info
            if (showList && ready != null) {
                LazyColumn(Modifier.heightIn(max = 280.dp).padding(horizontal = 14.dp)) {
                    items(ready.videos) { v -> QualityRow(v.label, v.size) { add(ready, v, null) } }
                    items(ready.audios) { a -> QualityRow("Audio · " + a.label, a.size) { add(ready, null, a) } }
                }
            }
        }
    }

    @Composable
    private fun QualityRow(label: String, size: Long, onClick: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 13.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White, fontSize = 13.sp)
            Text((if (size > 0L) fmtSize(size) + "  " else "") + "↓", color = Dim, fontSize = 12.sp)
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
