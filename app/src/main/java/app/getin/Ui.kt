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
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private val Bg = Color(0xFF090B09)
private val Surf = Color(0xFF121512)
private val SurfRaised = Color(0xFF191D19)
private val Line = Color(0xFF282D28)
private val Dim = Color(0xFF969D96)
private val Wht = Color(0xFFF5F7F2)
private val Accent = Color(0xFFC7F36B)
private val AccentSoft = Color(0xFF29351B)
private val Err = Color(0xFFFF8178)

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
            onPrimary = Bg,
            background = Bg,
            surface = Surf,
            onSurface = Wht
        )
    ) {
        Screen(vm)
    }
}

@Composable
fun PillButton(text: String, enabled: Boolean = true, filled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = PaddingValues(horizontal = 20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (filled) Accent else Surf,
            contentColor = if (filled) Bg else Wht,
            disabledContainerColor = if (filled) Color(0xFF30382A) else Surf,
            disabledContentColor = Dim
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .then(if (!filled) Modifier.border(1.dp, Line, shape) else Modifier)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (enabled && !text.startsWith("Detecting")) {
                Spacer(Modifier.width(10.dp))
                Text("↗", fontSize = 20.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
fun OptionRow(title: String, sub: String, trailing: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(shape)
            .background(if (selected) AccentSoft.copy(alpha = 0.48f) else Surf)
            .border(1.dp, if (selected) Accent.copy(alpha = 0.8f) else Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Wht, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (sub.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(sub, color = if (selected) Accent.copy(alpha = 0.86f) else Dim, fontSize = 12.sp)
            }
        }
        if (trailing.isNotEmpty()) {
            Text(trailing, color = Dim, fontSize = 12.sp, modifier = Modifier.padding(end = 12.dp))
        }
        Box(
            Modifier
                .size(22.dp)
                .border(1.5.dp, if (selected) Accent else Color(0xFF51584F), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(Modifier.size(10.dp).background(Accent, CircleShape))
            }
        }
    }
}

@Composable
fun TabPill(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (selected) Bg else Dim,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
    }
}

@Composable
fun JobCard(j: Job, ctx: Context) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(shape)
            .background(Surf)
            .border(1.dp, Line, shape)
            .padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    j.info.title,
                    color = Wht,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val stateLabel = when (j.state) {
                    JobState.QUEUED -> "Waiting in queue"
                    JobState.RUNNING -> j.status
                    JobState.DONE -> "Saved to Downloads  ✓"
                    JobState.FAILED -> "Download failed"
                    JobState.CANCELLED -> "Cancelled"
                }
                Text(
                    "${j.label}  ·  $stateLabel",
                    color = if (j.state == JobState.FAILED) Err else Dim,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            when (j.state) {
                JobState.QUEUED, JobState.RUNNING ->
                    TextButton(onClick = { Queue.cancel(j) }) {
                        Text("Cancel", color = Dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                JobState.DONE -> {
                    TextButton(onClick = { j.savedUri?.let { openUri(ctx, it, j.savedMime) } }) {
                        Text("Open", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { Queue.remove(j) }) { Text("×", color = Dim, fontSize = 20.sp) }
                }
                else -> TextButton(onClick = { Queue.remove(j) }) { Text("×", color = Dim, fontSize = 20.sp) }
            }
        }
        if (j.state == JobState.RUNNING) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { j.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = Accent,
                trackColor = Line
            )
        }
        if (j.state == JobState.FAILED) {
            Spacer(Modifier.height(7.dp))
            Text(j.error, color = Err.copy(alpha = 0.85f), fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp))
        }
    }
}

@Composable
fun Screen(vm: MainVM) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val busy = vm.phase == Phase.LOADING

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(top = 18.dp, bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Accent),
                    contentAlignment = Alignment.Center
                ) {
                    Image(painterResource(R.drawable.ic_logo), null, Modifier.size(34.dp))
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("getin", color = Wht, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.7).sp)
                    Text("MEDIA, MADE SIMPLE", color = Dim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.35.sp)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Surf)
                        .border(1.dp, Line, RoundedCornerShape(50))
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(6.dp).background(if (vm.engineReady) Accent else Color(0xFFE3B76A), CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text(if (vm.engineReady) "READY" else "STARTING", color = Dim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
                }
            }

            Spacer(Modifier.height(42.dp))
            Text("YOUR MEDIA,", color = Dim, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.2.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "ready to\nkeep.",
                color = Wht,
                fontSize = 46.sp,
                lineHeight = 48.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-2.4).sp
            )
            Spacer(Modifier.height(13.dp))
            Text(
                "One link in. Your favourite moments,\nright where you want them.",
                color = Dim,
                fontSize = 14.sp,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(30.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("PASTE A LINK", color = Wht, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, modifier = Modifier.weight(1f))
                Text("YouTube · Instagram · more", color = Dim, fontSize = 10.sp)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = vm.url,
                onValueChange = {
                    vm.url = it
                    if (!busy && vm.phase != Phase.IDLE) {
                        vm.phase = Phase.IDLE
                        vm.info = null
                    }
                },
                placeholder = { Text("Paste your video or audio link", color = Color(0xFF727971), fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (vm.engineReady && !busy) vm.analyze() }),
                trailingIcon = {
                    TextButton(
                        onClick = {
                            clip.getText()?.text?.let {
                                vm.url = it
                                vm.phase = Phase.IDLE
                                vm.info = null
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 11.dp)
                    ) {
                        Text("PASTE", color = Accent, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 0.8.sp)
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Line,
                    focusedContainerColor = Surf,
                    unfocusedContainerColor = Surf,
                    focusedTextColor = Wht,
                    unfocusedTextColor = Wht,
                    cursorColor = Accent
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(13.dp))

            val ph = vm.phase
            if (ph == Phase.IDLE || ph == Phase.ERROR || ph == Phase.LOADING) {
                PillButton(
                    text = if (ph == Phase.LOADING) "Detecting qualities…" else "Find best quality",
                    enabled = vm.engineReady && ph != Phase.LOADING && vm.url.isNotBlank()
                ) { vm.analyze() }
            }

            if (vm.engineMsg.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(vm.engineMsg, color = Dim, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 2.dp))
            }

            if (ph == Phase.ERROR) {
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF241514))
                        .border(1.dp, Err.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(16.dp)
                ) {
                    Text(vm.error, color = Err, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }

            val info = vm.info
            if (info != null && ph == Phase.READY) {
                val audioOnly = info.videos.isEmpty()
                val tab = if (audioOnly) 1 else vm.tab

                Spacer(Modifier.height(22.dp))
                Column(Modifier.animateContentSize()) {
                    if (info.thumb != null) {
                        Box {
                            AsyncImage(
                                model = info.thumb,
                                contentDescription = "Media thumbnail",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Surf)
                            )
                            if (info.duration > 0) {
                                Text(
                                    fmtDur(info.duration),
                                    color = Wht,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(11.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(Color.Black.copy(alpha = 0.78f))
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(17.dp))
                    }
                    Text(
                        info.title,
                        color = Wht,
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOf(info.uploader, info.site).filter { it.isNotEmpty() }.joinToString("  ·  ")
                    if (meta.isNotEmpty()) {
                        Spacer(Modifier.height(5.dp))
                        Text(meta, color = Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(22.dp))

                    if (!audioOnly) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(17.dp))
                                .background(Surf)
                                .border(1.dp, Line, RoundedCornerShape(17.dp))
                                .padding(4.dp)
                        ) {
                            TabPill("Video", tab == 0, Modifier.weight(1f)) { vm.tab = 0 }
                            TabPill("Audio", tab == 1, Modifier.weight(1f)) { vm.tab = 1 }
                        }
                        Spacer(Modifier.height(15.dp))
                    }

                    if (tab == 0 && info.videos.isNotEmpty()) {
                        info.videos.forEachIndexed { index, video ->
                            OptionRow(video.label, video.tag, if (video.size > 0) "~${fmtSize(video.size)}" else "", vm.selVideo == index) {
                                vm.selVideo = index
                            }
                        }
                    } else {
                        info.audios.forEachIndexed { index, audio ->
                            OptionRow(audio.label, audio.sub, "", vm.selAudio == index) { vm.selAudio = index }
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    val selectedLabel = if (tab == 0 && info.videos.isNotEmpty()) {
                        info.videos[vm.selVideo.coerceIn(0, info.videos.size - 1)].label
                    } else {
                        info.audios[vm.selAudio.coerceIn(0, info.audios.size - 1)].label
                    }
                    PillButton("Add $selectedLabel to queue") {
                        vm.enqueue()
                        Toast.makeText(ctx, "Queue me add ho gaya ✓", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            val jobs = Queue.jobs
            if (jobs.isNotEmpty()) {
                Spacer(Modifier.height(34.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Your queue", color = Wht, fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
                        Spacer(Modifier.height(2.dp))
                        Text("${jobs.size} ${if (jobs.size == 1) "item" else "items"}", color = Dim, fontSize = 11.sp)
                    }
                    if (jobs.any { it.state != JobState.QUEUED && it.state != JobState.RUNNING }) {
                        TextButton(onClick = { Queue.clearFinished() }) {
                            Text("Clear finished", color = Dim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                jobs.toList().forEach { job -> key(job.id) { JobCard(job, ctx) } }
            }

            Spacer(Modifier.height(34.dp))
            HorizontalDivider(color = Line.copy(alpha = 0.75f), thickness = 1.dp)
            Spacer(Modifier.height(15.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "For personal use. Respect copyright & platform terms.",
                    color = Color(0xFF737A72),
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { vm.updateEngine() }, enabled = vm.engineReady) {
                    Text("Update engine", color = Dim, fontSize = 10.sp)
                }
            }
        }
    }
}
