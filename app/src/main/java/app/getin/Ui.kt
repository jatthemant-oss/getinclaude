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

// Exact #01 Pure OLED Segmented Palette
private val Bg = Color(0xFF000000)
private val S1 = Color(0xFF101218)
private val S2 = Color(0xFF181C26)
private val Line = Color(0xFF161922)
private val Fg = Color(0xFFFFFFFF)
private val Dim = Color(0xFF7C8599)
private val Accent = Color(0xFF60A5FA)
private val AccentFg = Color(0xFF030712)
private val Ok = Color(0xFF4ADE80)
private val Err = Color(0xFFF87171)
private val ErrSoft = Color(0x29F87171)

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
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = AccentFg,
            background = Bg,
            surface = S1,
            onSurface = Fg
        )
    ) {
        OledSegmentedScreen(vm)
    }
}

@Composable
private fun TopSegmentedBar(vm: MainVM, activeCount: Int, totalCount: Int) {
    val isReady = vm.phase == Phase.READY
    val savedLabel = if (activeCount > 0) "Saved ($activeCount↓)" else "Saved ($totalCount)"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(50))
            .background(S1)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SegTab(
            label = if (isReady) "Ready" else "Now",
            dot = isReady,
            selected = vm.viewTab == 0,
            modifier = Modifier.weight(1f),
            onClick = { vm.viewTab = 0 }
        )
        SegTab(
            label = savedLabel,
            dot = false,
            selected = vm.viewTab == 1,
            modifier = Modifier.weight(1f),
            onClick = { vm.viewTab = 1 }
        )
    }
}

@Composable
private fun SegTab(
    label: String,
    dot: Boolean,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) S2 else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (dot) {
                Box(Modifier.size(5.5.dp).background(Accent, CircleShape))
            }
            Text(
                text = label,
                color = if (selected) Fg else Dim,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CompactPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Accent else S1)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) AccentFg else Dim,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SmallActionPill(text: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = fg, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun NowView(vm: MainVM, ctx: Context) {
    val clip = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        when (vm.phase) {
            Phase.LOADING -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Accent,
                        trackColor = S2
                    )
                    Spacer(Modifier.width(9.dp))
                    Text("Reading clipboard…", color = Dim, fontSize = 12.5.sp)
                }
            }

            Phase.READY -> {
                val info = vm.info
                if (info != null) {
                    val audioOnly = info.videos.isEmpty()
                    val isAudio = audioOnly || vm.tab == 1

                    // Exact compact 46dp media header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(S1)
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
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = info.title,
                                color = Fg,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val dur = fmtDur(info.duration)
                            val sub = listOf(info.site, dur).filter { it.isNotEmpty() }.joinToString(" · ")
                            if (sub.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = sub,
                                    color = Dim,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(S1)
                                .clickable { vm.dismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("×", color = Dim, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    HorizontalDivider(color = Line, thickness = 1.dp)

                    // Compact Video / Audio MP3 pill toggle
                    if (!audioOnly) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CompactPill("Video", !isAudio) { vm.tab = 0 }
                            Spacer(Modifier.width(6.dp))
                            CompactPill("Audio MP3", isAudio) { vm.tab = 1 }
                            Spacer(Modifier.weight(1f))
                            Text("Tap to download", color = Dim, fontSize = 10.5.sp)
                        }
                    } else {
                        Spacer(Modifier.height(6.dp))
                    }

                    // Tight 1-tap quality rows
                    if (!isAudio) {
                        info.videos.forEachIndexed { idx, v ->
                            QualityRow(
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
                            QualityRow(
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
                        .padding(top = 48.dp, bottom = 20.dp, start = 16.dp, end = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (!vm.engineReady) "Preparing engine…" else "No link copied",
                        color = Fg,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.2).sp
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = "Copy any YouTube or Reel link and open GetIn — it loads automatically.",
                        color = Dim,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(15.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (vm.engineReady) Accent else S2)
                            .clickable(enabled = vm.engineReady) {
                                val found = clip.getText()?.text?.let { extractUrl(it) }
                                if (found != null && !vm.pasteOpen) {
                                    vm.receiveShared(found)
                                } else {
                                    vm.pasteOpen = !vm.pasteOpen
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "+ Paste Link",
                            color = if (vm.engineReady) AccentFg else Dim,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (vm.pasteOpen) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(50))
                                .background(S1)
                                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.weight(1f)) {
                                if (vm.url.isEmpty()) {
                                    Text("Paste URL…", color = Dim, fontSize = 12.sp)
                                }
                                BasicTextField(
                                    value = vm.url,
                                    onValueChange = { vm.url = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = Fg, fontSize = 12.sp),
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
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Grab", color = AccentFg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (vm.phase == Phase.ERROR && vm.error.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ErrSoft)
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(vm.error, color = Err, fontSize = 11.5.sp, lineHeight = 16.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityRow(label: String, sub: String, trailing: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = Fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold
            )
            if (sub.isNotEmpty()) {
                Spacer(Modifier.width(7.dp))
                Text(
                    text = sub,
                    color = Dim,
                    fontSize = 11.sp,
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
                fontSize = 11.sp,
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
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactPill("All", vm.savedFilter == 0) { vm.savedFilter = 0 }
            Spacer(Modifier.width(5.dp))
            CompactPill("Video", vm.savedFilter == 1) { vm.savedFilter = 1 }
            Spacer(Modifier.width(5.dp))
            CompactPill("MP3", vm.savedFilter == 2) { vm.savedFilter = 2 }
            Spacer(Modifier.weight(1f))
            if (hasFinished) {
                Text(
                    text = "Clear",
                    color = Dim,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { Queue.clearFinished() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 38.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("No files here.", color = Dim, fontSize = 12.sp)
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
            .padding(top = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = j.info.title,
                    color = Fg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${j.label} · $statusText",
                    color = statusColor,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (j.state) {
                    JobState.QUEUED, JobState.RUNNING -> {
                        SmallActionPill("Cancel", ErrSoft, Err) { Queue.cancel(j) }
                    }
                    JobState.DONE -> {
                        SmallActionPill("Open", Accent, AccentFg) {
                            j.savedUri?.let { openUri(ctx, it, j.savedMime) }
                        }
                        SmallActionPill("Remove", S1, Dim) { Queue.remove(j) }
                    }
                    else -> {
                        SmallActionPill("Remove", S1, Dim) { Queue.remove(j) }
                    }
                }
            }
        }

        if (j.state == JobState.RUNNING) {
            Spacer(Modifier.height(7.dp))
            LinearProgressIndicator(
                progress = { j.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(RoundedCornerShape(50)),
                color = Accent,
                trackColor = S2
            )
        }

        if (j.state == JobState.FAILED && j.error.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = j.error,
                color = Err,
                fontSize = 10.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = Line, thickness = 1.dp)
    }
}

@Composable
fun OledSegmentedScreen(vm: MainVM) {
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
        TopSegmentedBar(vm = vm, activeCount = activeCount, totalCount = Queue.jobs.size)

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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (vm.engineMsg.isNotEmpty()) vm.engineMsg else "getin · Downloads/GetIn",
                color = Dim,
                fontSize = 10.sp
            )
            Text(
                text = "Update engine",
                color = if (vm.engineReady) Accent else Dim,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = vm.engineReady) { vm.updateEngine() }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}
