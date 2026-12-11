package app.getin

import android.Manifest
import android.content.Context
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage

val Bg = Color(0xFF000000)
val Surf = Color(0xFF0D0D0F)
val Line = Color(0xFF26262B)
val Dim = Color(0xFF8E8E96)
val Wht = Color(0xFFFFFFFF)
val Err = Color(0xFFFF6B6B)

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
    MaterialTheme(colorScheme = darkColorScheme(primary = Wht, background = Bg, surface = Surf)) {
        Screen(vm)
    }
}

@Composable
fun PillButton(text: String, enabled: Boolean = true, filled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (filled) Wht else Color.Transparent,
            contentColor = if (filled) Color.Black else Wht,
            disabledContainerColor = Color(0xFF1A1A1D),
            disabledContentColor = Dim
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .then(if (!filled) Modifier.border(1.dp, Line, RoundedCornerShape(16.dp)) else Modifier)
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun OptionRow(title: String, sub: String, trailing: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Surf)
            .border(1.dp, if (selected) Wht else Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Wht, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (sub.isNotEmpty()) Text(sub, color = Dim, fontSize = 13.sp)
        }
        if (trailing.isNotEmpty()) {
            Text(trailing, color = Dim, fontSize = 13.sp, modifier = Modifier.padding(end = 12.dp))
        }
        Box(
            Modifier
                .size(20.dp)
                .border(2.dp, if (selected) Wht else Line, CircleShape)
                .padding(4.dp)
                .background(if (selected) Wht else Color.Transparent, CircleShape)
        )
    }
}

@Composable
fun TabPill(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Wht else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected) Color.Black else Dim, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

fun readClip(ctx: Context): String? = try {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val c = cm?.primaryClip
    if (c != null && c.itemCount > 0) c.getItemAt(0).coerceToText(ctx)?.toString() else null
} catch (e: Exception) {
    null
}

@Composable
fun ThumbBox(thumb: String?) {
    val sh = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .size(58.dp)
            .clip(sh)
            .background(Color(0xFF17171A))
            .border(1.dp, Line, sh),
        contentAlignment = Alignment.Center
    ) {
        Image(painterResource(R.drawable.ic_logo), null, Modifier.size(22.dp))
        if (!thumb.isNullOrEmpty()) {
            AsyncImage(
                model = thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun JobCard(j: Job, ctx: Context) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(shape)
            .background(Surf)
            .border(1.dp, Line, shape)
            .padding(start = 14.dp, top = 10.dp, end = 6.dp, bottom = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbBox(j.info.thumb)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    j.info.title, color = Wht, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                val st = when (j.state) {
                    JobState.QUEUED -> "In queue"
                    JobState.RUNNING -> j.status
                    JobState.DONE -> "Saved ✓"
                    JobState.FAILED -> "Failed"
                    JobState.CANCELLED -> "Cancelled"
                }
                Text(j.label + " · " + st, color = Dim, fontSize = 12.sp)
            }
            when (j.state) {
                JobState.QUEUED, JobState.RUNNING ->
                    TextButton(onClick = { Queue.cancel(j) }) { Text("Cancel", color = Wht) }
                JobState.DONE -> {
                    TextButton(onClick = { j.savedUri?.let { openUri(ctx, it, j.savedMime) } }) { Text("Open", color = Wht) }
                    TextButton(onClick = { Queue.remove(j) }) { Text("✕", color = Dim) }
                }
                else -> TextButton(onClick = { Queue.remove(j) }) { Text("✕", color = Dim) }
            }
        }
        if (j.state == JobState.RUNNING) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { j.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = Wht,
                trackColor = Line
            )
            Spacer(Modifier.height(4.dp))
        }
        if (j.state == JobState.FAILED) {
            Text(j.error, color = Err, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp, bottom = 4.dp))
        }
    }
}

@Composable
fun Screen(vm: MainVM) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val busy = vm.phase == Phase.LOADING

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) vm.autoFromClipboard(readClip(ctx))
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_logo), null, Modifier.size(52.dp))
            Text("getin", color = Wht, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
        }
        Spacer(Modifier.height(4.dp))
        Text("Paste. Pick quality. Done.", color = Dim, fontSize = 14.sp)
        Spacer(Modifier.height(28.dp))

        OutlinedTextField(
            value = vm.url,
            onValueChange = {
                vm.url = it
                if (!busy && vm.phase != Phase.IDLE) {
                    vm.phase = Phase.IDLE
                    vm.info = null
                }
            },
            placeholder = { Text("Paste link — YouTube, Instagram, X…", color = Dim, fontSize = 14.sp) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (vm.engineReady && !busy) vm.analyze() }),
            trailingIcon = {
                TextButton(onClick = { clip.getText()?.text?.let { vm.url = it; vm.phase = Phase.IDLE; vm.info = null } }) {
                    Text("Paste", color = Wht, fontWeight = FontWeight.SemiBold)
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Wht,
                unfocusedBorderColor = Line,
                focusedContainerColor = Surf,
                unfocusedContainerColor = Surf,
                focusedTextColor = Wht,
                unfocusedTextColor = Wht,
                cursorColor = Wht
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))

        if (vm.engineMsg.isNotEmpty()) {
            Text(vm.engineMsg, color = Dim, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
        }

        val ph = vm.phase
        if (ph == Phase.IDLE || ph == Phase.ERROR || ph == Phase.LOADING) {
            PillButton(
                text = if (ph == Phase.LOADING) "Detecting qualities…" else "Analyze",
                enabled = vm.engineReady && ph != Phase.LOADING && vm.url.isNotBlank()
            ) { vm.analyze() }
        }

        if (ph == Phase.ERROR) {
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surf)
                    .border(1.dp, Err.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) { Text(vm.error, color = Err, fontSize = 14.sp) }
        }

        val i = vm.info
        if (i != null && ph == Phase.READY) {
            val audioOnly = i.videos.isEmpty()
            val tab = if (audioOnly) 1 else vm.tab

            if (i.thumb != null) {
                AsyncImage(
                    model = i.thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surf)
                )
                Spacer(Modifier.height(12.dp))
            }
            Text(i.title, color = Wht, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
            val meta = listOf(i.uploader, fmtDur(i.duration), i.site).filter { it.isNotEmpty() }.joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, color = Dim, fontSize = 13.sp)
            Spacer(Modifier.height(20.dp))

            if (!audioOnly) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surf)
                        .border(1.dp, Line, RoundedCornerShape(14.dp))
                        .padding(4.dp)
                ) {
                    TabPill("Video", tab == 0, Modifier.weight(1f)) { vm.tab = 0 }
                    TabPill("Audio", tab == 1, Modifier.weight(1f)) { vm.tab = 1 }
                }
                Spacer(Modifier.height(16.dp))
            }

            if (tab == 0) {
                i.videos.forEachIndexed { idx, v ->
                    OptionRow(v.label, v.tag, if (v.size > 0) "~" + fmtSize(v.size) else "", vm.selVideo == idx) {
                        vm.selVideo = idx
                    }
                }
            } else {
                i.audios.forEachIndexed { idx, a ->
                    OptionRow(a.label, a.sub, "", vm.selAudio == idx) { vm.selAudio = idx }
                }
            }
            Spacer(Modifier.height(10.dp))

            val label = if (tab == 0) {
                i.videos[vm.selVideo.coerceIn(0, i.videos.size - 1)].label
            } else {
                i.audios[vm.selAudio.coerceIn(0, i.audios.size - 1)].label
            }
            PillButton("Add to queue · $label") {
                vm.enqueue()
                Toast.makeText(ctx, "Queue me add ho gaya ✓", Toast.LENGTH_SHORT).show()
            }
        }

        val jobs = Queue.jobs
        if (jobs.isNotEmpty()) {
            Spacer(Modifier.height(30.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Downloads", color = Wht, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (jobs.any { it.state != JobState.QUEUED && it.state != JobState.RUNNING }) {
                    TextButton(onClick = { Queue.clearFinished() }) { Text("Clear finished", color = Dim) }
                }
            }
            Spacer(Modifier.height(6.dp))
            jobs.toList().forEach { j -> key(j.id) { JobCard(j, ctx) } }
        }

        Spacer(Modifier.height(30.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Personal use only. Respect copyrights & platform terms.",
                color = Color(0xFF55555C), fontSize = 11.sp, modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { vm.updateEngine() }, enabled = vm.engineReady) {
                Text("Update engine", color = Dim, fontSize = 12.sp)
            }
        }
    }
}
