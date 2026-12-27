package app.getin

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.offset

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

// Ultra-Minimalist Pure OLED Monochrome Palette (zero heavy boxes)
private val Bg = Color(0xFF000000)
private val SubtleSurface = Color(0xFF0B0B0D)
private val Hairline = Color(0xFF151518)
private val PillBorder = Color(0xFF1E1E22)
private val Fg = Color(0xFFFFFFFF)
private val FgInv = Color(0xFF000000)
private val Dim = Color(0xFF8A8A93)
private val Muted = Color(0xFF52525B)
private val Ok = Color(0xFF4ADE80)
private val Err = Color(0xFFF87171)
private val ErrSoft = Color(0x22F87171)

private val SideInset = 26.dp

fun openUri(ctx: Context, uri: Uri, mime: String) {
    try {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    } catch (e: Exception) {
        Toast.makeText(ctx, "Could not open. Check Movies/GetIn or Music/GetIn", Toast.LENGTH_LONG).show()
    }
}

private fun extractHostLabel(rawUrl: String): String {
    return try {
        val host = Uri.parse(rawUrl).host.orEmpty().removePrefix("www.").removePrefix("m.")
        host.ifEmpty { "link" }
    } catch (_: Exception) {
        "link"
    }
}

@Composable
fun GetInApp(vm: MainVM) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Fg,
            onPrimary = FgInv,
            background = Bg,
            surface = Bg,
            onSurface = Fg
        )
    ) {
        var splash by rememberSaveable { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            withTimeoutOrNull(4000) { snapshotFlow { vm.engineReady }.first { it } }
            delay(400)
            splash = false
        }
        Box(Modifier.fillMaxSize()) {
            MinimalOledScreen(vm)
            if (splash) Column(
                Modifier.fillMaxSize().background(Bg).clickable { },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                val logoCtx = androidx.compose.ui.platform.LocalContext.current
                Image(
                    painterResource(R.drawable.getin_wordmark), "getIn",
                    Modifier.height(56.dp).pointerInput(Unit) {
                        detectTapGestures(onLongPress = { Gate.showId(logoCtx) })
                    }
                )
            }
        }
    }
}

@Composable
internal fun GPill(text: String, selected: Boolean, small: Boolean = false, color: Color = Fg, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) Fg else Color.Transparent)
            .border(1.dp, if (selected) Fg else Color(0xFF2A2A30), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = if (small) 11.dp else 15.dp, vertical = if (small) 4.dp else 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected) FgInv else color, fontSize = if (small) 11.sp else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun CompactMonoPillBar(vm: MainVM, activeCount: Int, totalCount: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        GPill("Now", vm.viewTab == 0) { vm.viewTab = 0 }
        GPill("Saved", vm.viewTab == 1) { vm.viewTab = 1 }
    }
}

@Composable
private fun CompactSegTab(
    label: String,
    dot: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Fg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (dot) {
                Box(
                    Modifier
                        .size(4.5.dp)
                        .background(if (selected) FgInv else Fg, CircleShape)
                )
            }
            Text(
                text = label,
                color = if (selected) FgInv else Dim,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    GPill(text, selected, small = true, onClick = onClick)
}

@Composable
private fun SmallActionPill(text: String, bg: Color, fg: Color, onClick: () -> Unit) {
    GPill(text, selected = bg == Fg, small = true, onClick = onClick)
}

@Composable
private fun MicroPill(
    text: String,
    filled: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) Fg else SubtleSurface)
            .border(0.6.dp, if (filled) Fg else PillBorder, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (filled) FgInv else Dim,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SwipeBar() {
    val t by rememberInfiniteTransition(label = "swipe").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "x"
    )
    Box(Modifier.width(190.dp).height(3.dp).clip(RoundedCornerShape(50)).background(Hairline)) {
        Box(Modifier.offset(x = (t * 276f - 86f).dp).width(86.dp).fillMaxHeight().background(Fg))
    }
}

@Composable
private fun GettingMinimalView(label: String, note: String, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Fg, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (note.isNotEmpty()) Text(note, color = Dim, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, start = 24.dp, end = 24.dp))
        Spacer(Modifier.height(18.dp))
        SwipeBar()
        Spacer(Modifier.height(24.dp))
        SmallActionPill("Cancel", SubtleSurface, Dim, onCancel)
    }
}

@Composable
internal fun MinimalQualityRow(label: String, sub: String, sizeText: String, showDivider: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Fg, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.width(92.dp))
            Text(sub, color = Dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Text(sizeText.ifEmpty { "—" }, color = Dim, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(68.dp), fontWeight = FontWeight.Bold)
            Box(Modifier.width(28.dp).padding(end = 5.dp), contentAlignment = Alignment.CenterEnd) {
                Canvas(Modifier.size(width = 11.dp, height = 14.dp)) {
                    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(
                        Fg, Offset(x1.dp.toPx(), y1.dp.toPx()), Offset(x2.dp.toPx(), y2.dp.toPx()),
                        1.9.dp.toPx(), StrokeCap.Round
                    )
                    line(5.5f, 1.5f, 5.5f, 12.5f)
                    line(1.5f, 8.5f, 5.5f, 12.5f)
                    line(9.5f, 8.5f, 5.5f, 12.5f)
                }
            }
        }
        if (showDivider) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = Hairline, thickness = 0.6.dp)
    }
}

@Composable
private fun NowView(vm: MainVM, ctx: Context) {
    val clip = LocalClipboardManager.current

    BackHandler(enabled = vm.phase != Phase.IDLE) { vm.dismiss() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SideInset)
    ) {
        when (vm.phase) {
            Phase.LOADING -> {
                val link = vm.browserLink
                LaunchedEffect(link) {
                    if (link != null) {
                        delay(900)
                        ctx.startActivity(Intent(ctx, BrowserActivity::class.java).putExtra("url", link))
                    }
                }
                GettingMinimalView(if (link == null) "Fetching" else "Opening in browser…", if (link == null) "" else FetchErr.last.take(110)) { vm.dismiss() }
            }

            Phase.READY -> {
                val info = vm.info
                if (info != null) {
                    val audioOnly = info.videos.isEmpty()
                    val isAudio = audioOnly || vm.tab == 1
                    val dur = fmtDur(info.duration)
                    val sub = listOf(info.site, info.uploader)
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .joinToString(" · ")

                    val focus = remember { FocusRequester() }
                    LaunchedEffect(vm.editingTitle) { if (vm.editingTitle) focus.requestFocus() }
                    val shown = vm.customTitle.ifBlank { info.title }
                    val channel = info.uploader
                    val meta = listOf(info.site, fmtViews(info.views), fmtAgo(info.uploadDate)).filter { it.isNotEmpty() }.joinToString(" · ")
                    var field by remember(vm.editingTitle) {
                        mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(vm.customTitle, androidx.compose.ui.text.TextRange(0, vm.customTitle.length)))
                    }
                    Box(
                        Modifier.fillMaxWidth()
                            .border(1.dp, Color(0xFF1E1E23), RoundedCornerShape(20.dp))
                            .padding(12.dp)
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Spacer(Modifier.height(30.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(SubtleSurface)) {
                                    if (info.thumb != null) AsyncImage(
                                        model = info.thumb, contentDescription = "Thumbnail",
                                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                                    )
                                    if (dur.isNotEmpty()) Text(
                                        dur, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                                            .clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    if (vm.editingTitle) BasicTextField(
                                        value = field,
                                        onValueChange = { field = it; vm.customTitle = it.text },
                                        maxLines = 4,
                                        textStyle = TextStyle(color = Fg, fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                                        cursorBrush = SolidColor(Fg),
                                        modifier = Modifier.fillMaxWidth().focusRequester(focus)
                                    ) else HalfLinesText(shown)
                                    if (channel.isNotEmpty()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(channel, color = Dim, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(meta, color = Dim, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                GPill(if (vm.editingTitle) "Done" else "✎ Edit name", vm.editingTitle, small = true) {
                                    if (!vm.editingTitle && vm.customTitle.isBlank()) vm.customTitle = info.title
                                    vm.editingTitle = !vm.editingTitle
                                }
                            }
                        }
                        Box(
                            Modifier.align(Alignment.TopEnd).size(30.dp).clip(CircleShape)
                                .background(Color(0x99000000)).border(1.dp, Color(0x40FFFFFF), CircleShape)
                                .clickable { vm.dismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(Modifier.size(12.dp)) {
                                val w = size.width
                                drawLine(Color.White, Offset(0f, 0f), Offset(w, w), 2.2.dp.toPx(), StrokeCap.Round)
                                drawLine(Color.White, Offset(w, 0f), Offset(0f, w), 2.2.dp.toPx(), StrokeCap.Round)
                            }
                        }
                    }

                    val hasPhoto = info.videos.any { it.kind == "photo" }
                    val hasVideo = info.videos.any { it.kind != "photo" }
                    val isPhoto = hasPhoto && !isAudio && (vm.tab == 2 || !hasVideo)

                    // Video / Photo / MP3 toggle
                    if (!audioOnly) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (hasVideo) MiniToggleChip("Video", !isAudio && !isPhoto) { vm.tab = 0 }
                            if (hasPhoto) MiniToggleChip("Photo", isPhoto) { vm.tab = 2 }
                            if (info.audios.isNotEmpty()) MiniToggleChip("MP3", isAudio) { vm.tab = 1 }
                        }
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }

                    // Pure borderless hairline quality rows directly on #000000
                    if (!isAudio) {
                        info.videos.forEachIndexed { idx, v ->
                            if ((v.kind == "photo") == isPhoto) MinimalQualityRow(
                                label = v.label,
                                sub = v.tag,
                                sizeText = if (v.size > 0L) fmtSize(v.size) else "",
                                showDivider = !hasPhoto && idx < info.videos.lastIndex,
                                onClick = {
                                    vm.enqueueDirect(audio = false, index = idx)
                                    Toast.makeText(ctx, "Downloading ${v.label}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    } else {
                        info.audios.forEachIndexed { idx, a ->
                            MinimalQualityRow(
                                label = a.label,
                                sub = a.sub,
                                sizeText = if (a.size > 0L) fmtSize(a.size) else "",
                                showDivider = idx < info.audios.lastIndex,
                                onClick = {
                                    vm.enqueueDirect(audio = true, index = idx)
                                    Toast.makeText(ctx, "Downloading ${a.label}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(20.dp))
                }
            }

            Phase.IDLE, Phase.ERROR -> {
                // #08 Editorial Big-Type minimal link input (zero box)
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(48.dp))
                    Row {
                        Text(
                            text = "Drop link",
                            color = Fg,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-1).sp,
                            modifier = Modifier.alignByBaseline()
                        )
                        Text(
                            ".", color = Ok, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.alignByBaseline()
                        )
                    }

                    Spacer(Modifier.height(20.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (vm.url.isEmpty()) {
                                Text(
                                    text = "Copy link, paste here",
                                    color = Muted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold
                                )
                            }
                            BasicTextField(
                                value = vm.url,
                                onValueChange = { vm.url = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Fg, fontSize = 13.sp),
                                cursorBrush = SolidColor(Fg),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { vm.analyze() }),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Spacer(Modifier.width(10.dp))

                        if (vm.url.isBlank()) {
                            Text(
                                text = "Paste",
                                color = Fg,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        val raw = clip.getText()?.text?.trim().orEmpty()
                                        val found = extractUrl(raw)
                                        if (found != null) {
                                            vm.receiveShared(found)
                                        } else if (raw.isNotEmpty()) {
                                            vm.url = raw
                                        } else {
                                            Toast.makeText(ctx, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "×",
                                    color = Dim,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { vm.url = ""; vm.error = "" }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                                Text(
                                    text = "Get →",
                                    color = Fg,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { vm.analyze() }
                                        .padding(horizontal = 4.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        color = if (vm.url.isNotBlank()) Fg else PillBorder,
                        thickness = 0.8.dp
                    )

                    Spacer(Modifier.height(96.dp))
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                val i = Intent(ctx, BrowserActivity::class.java)
                                extractUrl(vm.url)?.let { i.putExtra("url", it) }
                                ctx.startActivity(i)
                            }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Browser", color = Dim, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("↗", color = Dim, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }

                    if (vm.phase == Phase.ERROR && vm.error.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ErrSoft)
                                .padding(horizontal = 11.dp, vertical = 8.dp)
                        ) {
                            Text(vm.error, color = Err, fontSize = 11.sp, lineHeight = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MiniToggleChip(text: String, selected: Boolean, onClick: () -> Unit) {
    GPill(text, selected, small = true, onClick = onClick)
}

@Composable
private fun SavedView(vm: MainVM, ctx: Context) {
    val allJobs = Queue.jobs.toList()
    val filtered = when (vm.savedFilter) {
        1 -> allJobs.filter { !it.audio }
        2 -> allJobs.filter { it.audio }
        else -> allJobs
    }
    val hasFinished = allJobs.any { it.state != JobState.QUEUED && it.state != JobState.RUNNING }

    var askClear by remember { mutableStateOf(false) }
    if (askClear) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { askClear = false }) {
            Column(
                Modifier.width(248.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black)
                    .border(1.dp, Color(0xFF2A2A30), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Clear history?", color = Fg, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GPill("Cancel", false, small = true) { askClear = false }
                    GPill("Clear", true, small = true) {
                        Queue.clearFinished()
                        askClear = false
                    }
                }
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SideInset)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterPill("All", vm.savedFilter == 0) { vm.savedFilter = 0 }
            Spacer(Modifier.width(5.dp))
            FilterPill("Video", vm.savedFilter == 1) { vm.savedFilter = 1 }
            Spacer(Modifier.width(5.dp))
            FilterPill("MP3", vm.savedFilter == 2) { vm.savedFilter = 2 }
            Spacer(Modifier.weight(1f))
            if (hasFinished) {
                Text(
                    text = "Clear",
                    color = Dim,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { askClear = true }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }

        if (filtered.isEmpty()) {
            Text(
                text = "No saved files yet.",
                color = Muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 24.dp), fontWeight = FontWeight.Bold
            )
        } else {
            filtered.forEachIndexed { idx, job ->
                key(job.id) {
                    SavedJobRow(job, ctx, showDivider = idx < filtered.lastIndex)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SavedJobRow(j: Job, ctx: Context, showDivider: Boolean) {
    val statusColor = when (j.state) {
        JobState.DONE -> Ok
        JobState.FAILED, JobState.CANCELLED -> Err
        else -> Dim
    }
    val subtitleText = when (j.state) {
        JobState.RUNNING -> j.label
        JobState.QUEUED -> "${j.label} · Queued"
        JobState.DONE -> "${j.label} · Saved"
        JobState.FAILED -> "${j.label} · Failed"
        JobState.CANCELLED -> "${j.label} · Cancelled"
    }
    val smoothProgress by animateFloatAsState(
        targetValue = j.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 600, easing = LinearEasing),
        label = "dlProgress"
    )
    val starting = j.progress <= 0f
    val sweep by rememberInfiniteTransition(label = "start").animateFloat(
        initialValue = -0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep"
    )
    val pctText = if (starting) "…" else "${(smoothProgress * 100).toInt().coerceIn(0, 100)}%"

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(SubtleSurface)
                ) {
                    if (j.info.thumb != null) {
                        AsyncImage(
                            model = j.info.thumb,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(Modifier.width(10.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = j.info.title,
                        color = Fg,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitleText,
                        color = statusColor,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold
                    )
                }

                Spacer(Modifier.width(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (j.state) {
                        JobState.QUEUED, JobState.RUNNING -> {
                            SmallActionPill("Cancel", ErrSoft, Err) { Queue.cancel(j) }
                        }
                        JobState.DONE -> {
                            SmallActionPill("Open", Fg, FgInv) {
                                j.savedUri?.let { openUri(ctx, it, j.savedMime) }
                            }
                            SmallActionPill("Remove", SubtleSurface, Dim) { Queue.remove(j) }
                        }
                        else -> {
                            SmallActionPill("Remove", SubtleSurface, Dim) { Queue.remove(j) }
                        }
                    }
                }
            }

            if (j.state == JobState.RUNNING) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Hairline)
                    ) {
                        if (starting) {
                            BoxWithConstraints(Modifier.fillMaxSize()) {
                                Box(
                                    Modifier
                                        .offset(x = maxWidth * sweep)
                                        .width(maxWidth * 0.3f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(50))
                                        .background(Fg)
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(smoothProgress)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(50))
                                    .background(Fg)
                            )
                        }
                    }
                    Text(
                        text = pctText,
                        color = Fg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            if (j.state == JobState.FAILED && j.error.isNotEmpty()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = j.error,
                    color = Err,
                    fontSize = 10.5.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (j.state == JobState.FAILED && YtHint.isYoutube(j.info.webUrl)) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Tip: Close the app and retry once.",
                    color = Dim,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (showDivider) {
            HorizontalDivider(color = Hairline, thickness = 0.6.dp)
        }
    }
}

@Composable
fun MinimalOledScreen(vm: MainVM) {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val activeCount = Queue.jobs.count { it.state == JobState.RUNNING || it.state == JobState.QUEUED }
    val pillLabel = when {
        vm.engineMsg.contains("Updating") -> "Updating…"
        vm.engineMsg.contains("latest") -> "Latest ✓"
        vm.engineMsg.contains("updated") -> "Updated ✓"
        vm.engineMsg.contains("failed") -> "Retry update"
        else -> "Update engine"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top header row: exact geTin wordmark + Update engine pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SideInset)
                .padding(top = 18.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Image(
                painter = painterResource(id = R.drawable.getin_wordmark),
                contentDescription = "geTin",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(38.dp)
            )

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(SubtleSurface)
                    .border(
                        0.6.dp,
                        if (vm.engineReady) PillBorder else Hairline,
                        RoundedCornerShape(50)
                    )
                    .clickable(enabled = vm.engineReady) { vm.updateEngine() }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(4.5.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                !vm.engineReady -> Muted
                                vm.engineMsg.contains("✓") -> Ok
                                else -> Fg
                            }
                        )
                )
                Text(
                    text = pillLabel,
                    color = if (vm.engineReady) Fg else Muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Clean OneUI-style OLED breathing space pushing Ready | Saved just above screen middle
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(88.dp))
            CompactMonoPillBar(vm = vm, activeCount = activeCount, totalCount = Queue.jobs.size)
            Spacer(Modifier.height(22.dp))
            if (vm.viewTab == 0) {
                NowView(vm, ctx)
            } else {
                SavedView(vm, ctx)
            }
        }
    }
}

// Title ~1.5 line: pehli line poori, doosri aadhi, phir "…"
@Composable
private fun HalfLinesText(text: String) {
    val style = TextStyle(color = Fg, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widthPx = constraints.maxWidth
        val cut = remember(text, widthPx) {
            val r = measurer.measure(text, style, constraints = Constraints(maxWidth = widthPx))
            val fits = r.lineCount == 1 || (r.lineCount == 2 && r.getLineRight(1) <= widthPx * 0.5f)
            if (fits) text else {
                val y = (r.getLineTop(1) + r.getLineBottom(1)) / 2f
                val off = r.getOffsetForPosition(Offset(widthPx * 0.5f - 24f, y)).coerceIn(r.getLineEnd(0), text.length)
                text.substring(0, off).trimEnd() + "…"
            }
        }
        Text(cut, style = style, maxLines = 2)
    }
}
