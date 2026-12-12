package app.getin

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

// #04 Pure White iOS Palette
private val Bg = Color(0xFFFFFFFF)
private val Surf1 = Color(0xFFF1F5F9)
private val Surf2 = Color(0xFFE2E8F0)
private val Line = Color(0xFFEEF2F6)
private val Ink = Color(0xFF0F172A)
private val Dim = Color(0xFF64748B)
private val Accent = Color(0xFF007AFF)
private val AccentSoft = Color(0x1F007AFF)
private val Ok = Color(0xFF16A34A)
private val Err = Color(0xFFDC2626)
private val ErrSoft = Color(0xFFFEE2E2)

fun openUri(ctx: Context, uri: Uri, mime: String) {
    try {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    } catch (e: Exception) {
        Toast.makeText(ctx, "Open nahi ho paya — Downloads/GetIn me dekho", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun GetInApp(vm: MainVM) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Accent,
            onPrimary = Bg,
            background = Bg,
            surface = Bg,
            onSurface = Ink
        )
    ) {
        PureWhiteScreen(vm)
    }
}

@Composable
private fun SegmentedTopBar(vm: MainVM, activeCount: Int, totalCount: Int) {
    val isReady = vm.phase == Phase.READY
    val savedLabel = if (activeCount > 0) "Saved ($activeCount↓)" else "Saved ($totalCount)"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(50))
            .background(Surf1)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SegTabItem(
            label = if (isReady) "Ready" else "Now",
            showDot = isReady,
            selected = vm.viewTab == 0,
            modifier = Modifier.weight(1f),
            onClick = { vm.viewTab = 0 }
        )
        SegTabItem(
            label = savedLabel,
            showDot = false,
            selected = vm.viewTab == 1,
            modifier = Modifier.weight(1f),
            onClick = { vm.viewTab = 1 }
        )
    }
}

@Composable
private fun SegTabItem(
    label: String,
    showDot: Boolean,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .then(
                if (selected) Modifier.shadow(1.5.dp, RoundedCornerShape(50), clip = false)
                else Modifier
            )
            .clip(RoundedCornerShape(50))
            .background(if (selected) Bg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (showDot) {
                Box(Modifier.size(6.dp).background(Accent, CircleShape))
            }
            Text(
                text = label,
                color = if (selected) Ink else Dim,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Accent else Surf1)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) Bg else Dim,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ActionPill(text: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun NowView(vm: MainVM, ctx: Context) {
    val clip = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
    ) {
        when (vm.phase) {
            Phase.LOADING -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 42.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Accent,
                        trackColor = Surf2
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Reading link…",
                        color = Dim,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Phase.READY -> {
                val info = vm.info
                if (info != null) {
                    val audioOnly = info.videos.isEmpty()
                    val isAudio = audioOnly || vm.tab == 1

                    // Compact media header row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Surf1)
                        ) {
                            if (info.thumb != null) {
                                AsyncImage(
                                    model = info.thumb,
                                    contentDescription = "Thumbnail",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = info.title,
                                color = Ink,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val durStr = fmtDur(info.duration)
                            val sub = listOf(info.site, durStr).filter { it.isNotEmpty() }.joinToString(" · ")
                            if (sub.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = sub,
                                    color = Dim,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Surf1)
                                .clickable { vm.dismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("×", color = Dim, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    HorizontalDivider(color = Line, thickness = 1.dp)

                    // Video / Audio MP3 pill toggle
                    if (!audioOnly) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterPill("Video", !isAudio) { vm.tab = 0 }
                            Spacer(Modifier.width(7.dp))
                            FilterPill("Audio MP3", isAudio) { vm.tab = 1 }
                            Spacer(Modifier.weight(1f))
                            Text("Tap to download", color = Dim, fontSize = 11.sp)
                        }
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }

                    // 1-Tap Quality Rows
                    if (!isAudio) {
                        info.videos.forEachIndexed { idx, v ->
                            QualityTapRow(
                                label = v.label,
                                sub = v.tag,
                                trailing = if (v.size > 0L) "${fmtSize(v.size)} ↓" else "↓",
                                onClick = {
                                    vm.enqueueDirect(audio = false, index = idx)
                                    Toast.makeText(ctx, "Downloading ${v.label}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    } else {
                        info.audios.forEachIndexed { idx, a ->
                            QualityTapRow(
                                label = a.label,
                                sub = a.sub,
                                trailing = "↓",
                                onClick = {
                                    vm.enqueueDirect(audio = true, index = idx)
                                    Toast.makeText(ctx, "Downloading ${a.label}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }
            }

            Phase.IDLE, Phase.ERROR -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 54.dp, bottom = 24.dp, start = 12.dp, end = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (!vm.engineReady) "Starting engine…" else "No link copied",
                        color = Ink,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.3).sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Copy any YouTube or Reel link and open GetIn — it loads automatically.",
                        color = Dim,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (vm.engineReady) Accent else Surf2)
                            .clickable(enabled = vm.engineReady) {
                                val clipText = clip.getText()?.text
                                val found = clipText?.let { extractUrl(it) }
                                if (found != null && !vm.pasteOpen) {
                                    vm.receiveShared(found)
                                } else {
                                    vm.pasteOpen = !vm.pasteOpen
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "+ Paste Link",
                            color = if (vm.engineReady) Bg else Dim,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Optional slim inline paste bar (only if user taps + Paste Link when clipboard is empty)
                    if (vm.pasteOpen) {
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(50))
                                .background(Surf1)
                                .padding(start = 16.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.weight(1f)) {
                                if (vm.url.isEmpty()) {
                                    Text("Paste URL…", color = Dim, fontSize = 12.5.sp)
                                }
                                BasicTextField(
                                    value = vm.url,
                                    onValueChange = { vm.url = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = Ink, fontSize = 12.5.sp),
                                    cursorBrush = SolidColor(Accent),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(onGo = { if (vm.engineReady) vm.analyze() }),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Accent)
                                    .clickable(enabled = vm.engineReady && vm.url.isNotBlank()) { vm.analyze() }
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            ) {
                                Text("Grab", color = Bg, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (vm.phase == Phase.ERROR && vm.error.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ErrSoft)
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(vm.error, color = Err, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }

                    if (vm.engineMsg.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Text(vm.engineMsg, color = Dim, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityTapRow(label: String, sub: String, trailing: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 13.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            if (sub.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = sub,
                    color = Dim,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Text(
                text = trailing,
                color = Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        HorizontalDivider(color = Line, thickness = 1.dp)
    }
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
    ) {
        // Filter row + Clear button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterPill("All", vm.savedFilter == 0) { vm.savedFilter = 0 }
            Spacer(Modifier.width(6.dp))
            FilterPill("Video", vm.savedFilter == 1) { vm.savedFilter = 1 }
            Spacer(Modifier.width(6.dp))
            FilterPill("MP3", vm.savedFilter == 2) { vm.savedFilter = 2 }
            Spacer(Modifier.weight(1f))
            if (hasFinished) {
                Text(
                    text = "Clear",
                    color = Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { Queue.clearFinished() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 44.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("No files here.", color = Dim, fontSize = 12.5.sp)
            }
        } else {
            filtered.forEach { job ->
                key(job.id) {
                    SavedJobRow(job, ctx)
                }
            }
        }
    }
}

@Composable
private fun SavedJobRow(j: Job, ctx: Context) {
    val statusColor = when (j.state) {
        JobState.DONE -> Ok
        JobState.FAILED, JobState.CANCELLED -> Err
        else -> Dim
    }
    val statusText = when (j.state) {
        JobState.QUEUED -> "Queued"
        JobState.RUNNING -> j.status
        JobState.DONE -> "Saved"
        JobState.FAILED -> "Failed"
        JobState.CANCELLED -> "Cancelled"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 11.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = j.info.title,
                    color = Ink,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${j.label} · $statusText",
                    color = statusColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                when (j.state) {
                    JobState.QUEUED, JobState.RUNNING -> {
                        ActionPill("Cancel", ErrSoft, Err) { Queue.cancel(j) }
                    }
                    JobState.DONE -> {
                        ActionPill("Open", AccentSoft, Accent) {
                            j.savedUri?.let { openUri(ctx, it, j.savedMime) }
                        }
                        ActionPill("Remove", Surf1, Dim) { Queue.remove(j) }
                    }
                    else -> {
                        ActionPill("Remove", Surf1, Dim) { Queue.remove(j) }
                    }
                }
            }
        }

        if (j.state == JobState.RUNNING) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { j.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(50)),
                color = Accent,
                trackColor = Surf2
            )
        }

        if (j.state == JobState.FAILED && j.error.isNotEmpty()) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = j.error,
                color = Err,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(11.dp))
        HorizontalDivider(color = Line, thickness = 1.dp)
    }
}

@Composable
fun PureWhiteScreen(vm: MainVM) {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val activeCount = Queue.jobs.count { it.state == JobState.RUNNING || it.state == JobState.QUEUED }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SegmentedTopBar(vm = vm, activeCount = activeCount, totalCount = Queue.jobs.size)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            if (vm.viewTab == 0) {
                NowView(vm, ctx)
            } else {
                SavedView(vm, ctx)
            }
        }

        // Minimal understated footer for manual yt-dlp engine update
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (vm.engineMsg.isNotEmpty()) vm.engineMsg else "GetIn · Downloads/GetIn",
                color = Dim,
                fontSize = 10.5.sp
            )
            Text(
                text = "Update engine",
                color = if (vm.engineReady) Accent else Dim,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = vm.engineReady) { vm.updateEngine() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
