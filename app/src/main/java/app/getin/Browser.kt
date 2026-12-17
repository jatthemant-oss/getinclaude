package app.getin

import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.text.font.FontWeight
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
                    view.evaluateJavascript(IG_HOOK, null)
                    found.clear()
                    address = url
                }
                override fun onPageFinished(view: WebView, url: String) {
                    view.evaluateJavascript(IG_HOOK, null)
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
        showList = false
        // Seedha Saved tab par, jahan progress dikhta hai
        startActivity(
            android.content.Intent(this, MainActivity::class.java)
                .putExtra("saved", true)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    private var lastError = ""

    private suspend fun readPageStory(link: String): MediaInfo? {
        val id = link.substringBefore('?').trimEnd('/').substringAfterLast('/')
        if (id.isEmpty() || !id.all { it.isDigit() }) return null
        val js = "(function(){if(!window.__gi)return '';window.__giScan();return window.__gi['$id']||'';})()"
        val raw = suspendCoroutine<String> { c ->
            web.evaluateJavascript(js) { r -> c.resume(runCatching { JSONArray("[$r]").getString(0) }.getOrDefault("")) }
        }
        if (raw.isEmpty()) return null
        return runCatching {
            val user = link.substringAfter("/stories/").substringBefore('/')
            val info = instaItem(org.json.JSONObject(raw), id, web.settings.userAgentString)
                .copy(uploader = user, title = "Instagram story $user $id")
            // Gaana page data me na mile to API se poochho
            val missingMusic = raw.contains("music_asset_info") && info.videos.all { it.kind == "photo" }
            if (missingMusic) null else withContext(Dispatchers.IO) { enrichTrueSizes(info) }
        }.getOrNull()
    }

    private suspend fun readShownStory(): MediaInfo? {
        val js = """(function(){
            function area(e){var r=e.getBoundingClientRect();
              return Math.max(0,Math.min(r.right,innerWidth)-Math.max(r.left,0))*Math.max(0,Math.min(r.bottom,innerHeight)-Math.max(r.top,0));}
            function big(t){var b=null,m=innerWidth*innerHeight*0.25;
              document.querySelectorAll(t).forEach(function(e){var a=area(e);if(a>m){m=a;b=e;}});return b;}
            var v=big('video');
            if(v){return v.currentSrc.indexOf('http')===0?'v|'+v.currentSrc:'';}
            var i=big('img');
            return i&&i.currentSrc.indexOf('http')===0?'p|'+i.currentSrc:'';
        })()"""
        val got = suspendCoroutine<String> { c ->
            web.evaluateJavascript(js) { r -> c.resume(runCatching { JSONArray("[$r]").getString(0) }.getOrDefault("")) }
        }
        if (got.length < 3) return null
        val url = got.substring(2)
        val photo = got.startsWith("p|")
        val user = address.substringAfter("/stories/").substringBefore('/')
        return MediaInfo(
            webUrl = url,
            title = "Instagram story $user " + address.trimEnd('/').substringBefore('?').substringAfterLast('/'),
            uploader = user,
            thumb = if (photo) url else null,
            duration = 0,
            site = "Instagram",
            videos = listOf(
                if (photo) VideoOpt(0, "Original", "JPG", 0L, url, kind = "photo")
                else VideoOpt(0, "Video", "Story", 0L, url)
            ),
            audios = if (photo) emptyList() else listOf(AudioOpt(0, "Best MP3", "Story audio")),
            bestAudioUrl = if (photo) "" else url,
            reqHeaders = mapOf("User-Agent" to web.settings.userAgentString),
            referer = "https://www.instagram.com/"
        )
    }

    private suspend fun load(target: String, isPage: Boolean): MediaInfo? {
        FetchCtl.cancelCurrent()
        val pid = "b-" + System.nanoTime()
        FetchCtl.current = pid
        val page = web.url ?: return null
        val title = web.title?.takeIf { it.isNotBlank() } ?: "Web media"
        val headers = mutableMapOf("User-Agent" to web.settings.userAgentString, "Referer" to page)
        CookieManager.getInstance().getCookie(target)?.let { headers["Cookie"] = it }
        val got = withContext(Dispatchers.IO) {
            runCatching {
                val story = target.contains("/stories/") && target.contains("instagram.com")
                fetchInfo(target, if (!isPage) headers else if (story) mapOf("User-Agent" to headers.getValue("User-Agent")) else emptyMap(), pid)
            }.onFailure { lastError = it.message.orEmpty() }.getOrNull()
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
        // Insta story khud aage badhti hai: yahan auto fetch nahi, user button se chunta hai
        val isStory = address.contains("instagram.com/stories/") && !address.contains("/highlights/")
        val pageTarget = address.takeIf { !isStory && isPopularLink(it) && it != failedPage }
        val target = if (isStory) null else pageTarget ?: stream
        var picked by remember { mutableStateOf("") }
        var taps by remember { mutableStateOf(0) }
        var busy by remember { mutableStateOf(false) }
        var storyHint by remember(address) { mutableStateOf("") }

        // Login ke baad story dobara try ho
        LaunchedEffect(address) { if (address.contains("/accounts/")) failedPage = "" }

        LaunchedEffect(target) {
            info = null
            showList = false
            if (target == null) return@LaunchedEffect
            hint = "Getting qualities…"
            delay(1200)
            val isPage = target == pageTarget
            var r = load(target, isPage)
            if (r == null && isPage) { delay(2500); r = load(target, isPage) }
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
        LaunchedEffect(taps) {
            if (taps == 0) return@LaunchedEffect
            busy = true
            info = null
            showList = false
            val shown = readShownStory() // tap ke waqt wali, story aage badhne se pehle
            // 1) page ka apna data, 2) Instagram API, 3) screen par dikh rahi file
            val r = readPageStory(picked) ?: load(picked, true) ?: shown
            busy = false
            if (r == null) {
                storyHint = "Failed: " + lastError.take(60).ifEmpty { "unknown error" }
            } else {
                info = r
                showList = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
        BackHandler {
            if (showList) showList = false else if (web.canGoBack()) web.goBack() else finish()
        }
        val label = when {
            isStory && busy -> "Getting this story…"
            isStory -> storyHint.ifEmpty { "Tap to get this story" }
            failedPage.isNotEmpty() && failedPage == address && FetchErr.last.isNotEmpty() -> "⚠ " + FetchErr.last
            target != null -> hint
            address.contains("google.") -> ""
            else -> "▶ Play the video once to activate download"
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
                val active = if (isStory) !busy else ready != null
                val loading = if (isStory) busy else target != null && ready == null
                if (showList && ready != null) {
                    Sheet(ready, Modifier.align(Alignment.BottomCenter))
                } else Row(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 90.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (label.isNotEmpty()) {
                        val pill = RoundedCornerShape(50)
                        Text(
                            label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f, fill = false)
                                .clip(pill).background(Color.White).padding(1.5.dp)
                                .clip(pill).background(Color.Black).padding(2.5.dp)
                                .clip(pill).background(Color(0xFF0B0B0D))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(
                        Modifier.size(84.dp).graphicsLayer { rotationZ = shake.value }
                            .clip(CircleShape).background(Color.White).padding(4.dp)
                            .clip(CircleShape).background(Color.Black).padding(5.dp)
                            .clip(CircleShape)
                            .background(if (active) Color.White else Color(0xFF27272A))
                            .border(5.dp, if (active) Color.White else Color(0xFF3F3F46), CircleShape)
                            .clickable(enabled = active) {
                                if (!isStory) showList = true
                                else if (Regex("/stories/[^/?]+/\\d+").containsMatchIn(address)) {
                                    picked = address
                                    taps++
                                } else storyHint = "Tap next story once"
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (loading) CircularProgressIndicator(Modifier.size(62.dp), color = Color.White, strokeWidth = 4.dp)
                        val ink = if (active) Color.Black else Color(0xFFA1A1AA)
                        Canvas(Modifier.size(28.dp)) {
                            val w = size.width
                            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                                drawLine(ink, Offset(w * x1, w * y1), Offset(w * x2, w * y2), 6.dp.toPx(), StrokeCap.Round)
                            line(0.5f, 0.08f, 0.5f, 0.64f)
                            line(0.22f, 0.38f, 0.5f, 0.66f)
                            line(0.78f, 0.38f, 0.5f, 0.66f)
                            line(0.18f, 0.92f, 0.82f, 0.92f)
                        }
                    }
                }
            }
        }
    }

    // Fetch result jaisa hi look
    @Composable
    private fun Sheet(info: MediaInfo, modifier: Modifier) {
        var mp3 by remember(info) { mutableStateOf(false) }
        var photo by remember(info) { mutableStateOf(false) }
        val isAudio = mp3 || info.videos.isEmpty()
        val hasPhoto = info.videos.any { it.kind == "photo" }
        val hasVideo = info.videos.any { it.kind != "photo" }
        val isPhoto = hasPhoto && !isAudio && (photo || !hasVideo)
        fun pick(v: VideoOpt?, a: AudioOpt?) = add(info, v, a)
        Column(
            modifier.fillMaxWidth().heightIn(max = 460.dp)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Color.Black)
                .border(1.dp, Color(0xFF2A2A30), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .verticalScroll(rememberScrollState()).padding(14.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (info.videos.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (hasVideo) MiniToggleChip("Video", !isAudio && !isPhoto) { mp3 = false; photo = false }
                    if (hasPhoto) MiniToggleChip("Photo", isPhoto) { mp3 = false; photo = true }
                    if (info.audios.isNotEmpty()) MiniToggleChip("MP3", isAudio) { mp3 = true }
                }
                Spacer(Modifier.weight(1f))
                GPill("✕", false, small = true) { showList = false }
            }
            if (!isAudio) info.videos.forEachIndexed { i, v ->
                if ((v.kind == "photo") == isPhoto) MinimalQualityRow(v.label, v.tag, if (v.size > 0L) fmtSize(v.size) else "", !hasPhoto && i < info.videos.lastIndex) { pick(v, null) }
            } else info.audios.forEachIndexed { i, a ->
                MinimalQualityRow(a.label, a.sub, if (a.size > 0L) fmtSize(a.size) else "", i < info.audios.lastIndex) { pick(null, a) }
            }
        }
    }

    private fun isManifest(u: String) = u.substringBefore('?').let { it.endsWith(".m3u8") || it.endsWith(".mpd") }

    @Composable
    private fun HorizontalLine() = Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

    override fun onDestroy() {
        FetchCtl.cancelCurrent()
        web.destroy()
        super.onDestroy()
    }
}

// Instagram page jo data khud load karta hai, use yaad rakhta hai (video, photo, gaana)
private const val IG_HOOK = """(function(){
  if(window.__gi||location.hostname.indexOf('instagram.com')<0)return;
  var m=window.__gi={};
  function walk(o){
    if(!o||typeof o!=='object')return;
    if(o.image_versions2){var k=String(o.id||o.pk||'').split('_')[0];if(k)m[k]=JSON.stringify(o);}
    for(var x in o)walk(o[x]);
  }
  function scan(t){
    if(typeof t!=='string'||t.indexOf('image_versions2')<0)return;
    t.replace('for (;;);','').split(String.fromCharCode(10)).forEach(function(l){try{walk(JSON.parse(l));}catch(e){}});
  }
  window.__giScan=function(){document.querySelectorAll('script[type="application/json"]').forEach(function(s){scan(s.textContent);});};
  var f=window.fetch;
  window.fetch=function(){return f.apply(this,arguments).then(function(r){try{r.clone().text().then(scan);}catch(e){}return r;});};
  var o=XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open=function(){
    this.addEventListener('load',function(){try{scan(this.responseType==='json'?JSON.stringify(this.response):this.responseText);}catch(e){}});
    return o.apply(this,arguments);
  };
})()"""
