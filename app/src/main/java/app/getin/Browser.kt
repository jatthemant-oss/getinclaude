package app.getin

import androidx.compose.material3.Text
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import android.annotation.SuppressLint
import android.content.Intent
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
        if (u !in found) found.add(0, u)
        if (found.size > 25) found.removeAt(found.lastIndex)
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

    private fun openList() {
        val js = "(function(){return Array.from(document.querySelectorAll('video,audio,source'))" +
            ".map(function(e){return e.currentSrc||e.src}).filter(Boolean)})()"
        web.evaluateJavascript(js) { r ->
            runCatching { JSONArray(r).let { a -> for (i in 0 until a.length()) addMedia(a.getString(i)) } }
            showList = true
        }
    }

    private fun download(media: String, audio: Boolean) {
        val page = web.url ?: return
        val title = web.title?.takeIf { it.isNotBlank() } ?: "Web media"
        val headers = mutableMapOf("User-Agent" to web.settings.userAgentString)
        CookieManager.getInstance().getCookie(media)?.let { headers["Cookie"] = it }
        val js = "(function(){var m=document.querySelector('meta[property=\"og:image\"]');return m?m.content:''})()"
        web.evaluateJavascript(js) { r ->
            val thumb = runCatching { JSONArray("[$r]").getString(0) }.getOrNull()?.takeIf { it.startsWith("http") }
            val v = VideoOpt(0, "Video", "Web", 0L, media)
            val a = AudioOpt(0, "Best MP3", "Web")
            val info = MediaInfo(
                webUrl = media, title = title, uploader = android.net.Uri.parse(page).host.orEmpty(),
                thumb = thumb, duration = 0, site = "Web", videos = listOf(v), audios = listOf(a),
                bestAudioUrl = media, reqHeaders = headers, referer = page
            )
            Queue.add(this, info, audio, if (audio) null else v, if (audio) a else null)
            Toast.makeText(this, "Added to queue. Check Saved.", Toast.LENGTH_SHORT).show()
        }
    }

    // YouTube / Instagram jaisi sites: page link normal GetIn flow me bhejo
    private fun sendPage() {
        val u = web.url ?: return
        startActivity(
            Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND)
                .putExtra(Intent.EXTRA_TEXT, u)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    @Composable
    private fun Screen() {
        val ua = remember { web.settings.userAgentString }
        var typed by remember(address) { mutableStateOf(address) }
        BackHandler {
            if (showList) showList = false else if (web.canGoBack()) web.goBack() else finish()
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
            AndroidView(factory = { web }, modifier = Modifier.weight(1f).fillMaxWidth())
            if (showList) {
                LazyColumn(Modifier.heightIn(max = 260.dp).padding(horizontal = 14.dp)) {
                    if (found.isEmpty()) item {
                        Text("No files found. Play the video, or tap Get all formats.", color = Dim, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                    }
                    items(found.toList()) { u ->
                        Column(Modifier.padding(vertical = 7.dp)) {
                            Text(u.substringBefore('?').substringAfterLast('/'), color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val size by produceState(-1L, u) {
                                value = withContext(Dispatchers.IO) {
                                    val h = mutableMapOf("User-Agent" to ua, "Referer" to address)
                                    CookieManager.getInstance().getCookie(u)?.let { h["Cookie"] = it }
                                    probeContentLength(u, h)
                                }
                            }
                            val ext = u.substringBefore('?').substringAfterLast('.').uppercase()
                            Text(
                                ext + " · " + when { size < 0L -> "checking size…"; size == 0L -> "size unknown"; else -> fmtSize(size) },
                                color = Dim, fontSize = 11.sp
                            )
                            Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!isAudioUrl(u)) Pill("Video") { download(u, false) }
                                Pill("MP3") { download(u, true) }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Pill("Files (${found.size})") { if (showList) showList = false else openList() }
                Pill("Get all formats", filled = true) { sendPage() }
            }
        }
    }

    @Composable
    private fun HorizontalLine() = Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
