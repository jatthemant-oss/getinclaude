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
import androidx.compose.animation.core.FastOutSlowInEasing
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

// Compact iOS Dark OLED Palette (#000000 canvas + inset grouped dark surfaces)
private val Bg = Color(0xFF000000)
private val CardBg = Color(0xFF111216)
private val TrackBg = Color(0xFF171921)
private val ActiveSeg = Color(0xFF252834)
private val CardBorder = Color(0xFF1E222D)
private val Hairline = Color(0xFF1B1F29)
private val Fg = Color(0xFFFFFFFF)
private val Dim = Color(0xFF8B93A5)
private val Muted = Color(0xFF5D6475)
private val Accent = Color(0xFF60A5FA)
private val AccentSoft = Color(0x2160A5FA)
private val AccentBorder = Color(0x4760A5FA)
private val AccentFg = Color(0xFF030712)
private val Ok = Color(0xFF4ADE80)
private val Err = Color(0xFFF87171)
private val ErrSoft = Color(0x26F87171)

private val SideInset = 22.dp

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

private fun extractHostLabel(rawUrl: String): String {
    return try {
        val host = Uri.parse(rawUrl).host.orEmpty().removePrefix("www.").removePrefix("m.")
        host.ifEmpty { "Clipboard link" }
    } catch (_: Exception) {
        "Clipboard link"
    }
}

@Composable
fun GetInApp(vm: MainVM) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = AccentFg,
            background = Bg,
            surface = CardBg,
            onSurface = Fg
        )
    ) {
        OledIosCompactScreen(vm)
    }
}

@Composable
private fun TopIosSegmentedBar(vm: MainVM, activeCount: Int, totalCount: Int) {
    val isReady = vm.phase == Phase.READY
    val isLoading = vm.phase == Phase.LOADING
    val nowLabel = when {
        isLoading -> "Reading"
        isReady -> "Ready"
        else -> "Now"
    }
    val savedLabel = if (activeCount > 0) "Saved ($activeCount↓)" else "Saved ($totalCount)"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SideInset, vertical = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(TrackBg)
            .border(0.6.dp, CardBorder, RoundedCornerShape(12.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        IosSegTab(
            label = nowLabel,
            dot = isReady || isLoading,
            selected = vm.viewTab == 0,
            modifier = Modifier.weight(1f),
            onClick = { vm.viewTab = 0 }
        )
        IosSegTab(
            label = savedLabel,
            dot = false,
            selected = vm.viewTab == 1,
            modifier = Modifier.weight(1f),
            onClick = { vm.viewTab = 1 }
        )
    }
}

@Composable
private fun IosSegTab(
    label: String,
    dot: Boolean,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) ActiveSeg else Color.Transparent)
            .then(
                if (selected) Modifier.border(0.5.dp, Color(0x22FFFFFF), shape) else Modifier
            )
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
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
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
            .background(if (selected) Accent else TrackBg)
            .then(
                if (!selected) Modifier.border(0.6.dp, CardBorder, RoundedCornerShape(50)) else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) AccentFg else Dim,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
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
        Text(text = text, color = fg, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HeaderMiniPill(
    text: String,
    bg: Color = TrackBg,
    fg: Color = Dim,
    borderColor: Color = CardBorder,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(0.6.dp, borderColor, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun LinkReadingCard(rawUrl: String) {
    val transition = rememberInfiniteTransition(label = "linkReading")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val hostLabel = extractHostLabel(rawUrl)
    val cardShape = RoundedCornerShape(18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(cardShape)
            .background(CardBg)
            .border(0.6.dp, CardBorder, cardShape)
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(78.dp)
                    .height(58.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(TrackBg)
                    .border(0.5.dp, Color(0x18FFFFFF), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .alpha(pulse)
                        .clip(CircleShape)
                        .background(AccentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Accent)
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .alpha(pulse)
                            .clip(CircleShape)
                            .background(Accent)
                    )
                    Text(
                        text = "Reading link",
                        color = Fg,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(AccentSoft)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = hostLabel,
                            color = Accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .height(8.dp)
                        .alpha(pulse)
                        .clip(RoundedCornerShape(50))
                        .background(ActiveSeg)
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.52f)
                        .height(7.dp)
                        .alpha(pulse * 0.75f)
                        .clip(RoundedCornerShape(50))
                        .background(TrackBg)
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(50)),
            color = Accent,
            trackColor = TrackBg
        )

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Fetching thumbnail & qualities…",
                color = Dim,
                fontSize = 11.sp
            )
            Text(
                text = "yt-dlp",
                color = Muted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun NowView(vm: MainVM, ctx: Context) {
    val clip = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SideInset)
    ) {
        when (vm.phase) {
            Phase.LOADING -> {
                LinkReadingCard(rawUrl = vm.url)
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

                    // Compact iOS Inset Media Header Card with bigger 78x58 thumbnail, inline name edit & Change pill
                    val headerShape = RoundedCornerShape(18.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                            .clip(headerShape)
                            .background(CardBg)
                            .border(0.6.dp, CardBorder, headerShape)
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(78.dp)
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(TrackBg)
                                    .border(0.5.dp, Color(0x22FFFFFF), RoundedCornerShape(11.dp))
                            ) {
                                if (info.thumb != null) {
                                    AsyncImage(
                                        model = info.thumb,
                                        contentDescription = "Thumbnail",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                if (dur.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(Color(0xCC000000))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = dur,
                                            color = Fg,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(Modifier.weight(1f)) {
                                if (vm.editingTitle) {
                                    val editShape = RoundedCornerShape(9.dp)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(editShape)
                                            .background(TrackBg)
                                            .border(0.8.dp, AccentBorder, editShape)
                                            .padding(horizontal = 9.dp, vertical = 6.dp)
                                    ) {
                                        if (vm.customTitle.isEmpty()) {
                                            Text("File name…", color = Muted, fontSize = 12.5.sp)
                                        }
                                        BasicTextField(
                                            value = vm.customTitle,
                                            onValueChange = { vm.customTitle = it },
                                            singleLine = true,
                                            textStyle = TextStyle(
                                                color = Fg,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            cursorBrush = SolidColor(Accent),
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(onDone = { vm.editingTitle = false }),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                } else {
                                    Text(
                                        text = vm.customTitle.ifBlank { info.title },
                                        color = Fg,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 17.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { vm.editingTitle = true }
                                    )
                                }
                                if (sub.isNotEmpty()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = sub,
                                        color = Dim,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = Hairline, thickness = 0.6.dp)
                        Spacer(Modifier.height(8.dp))

                        // Compact pill controls: Edit name / Done + Change
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (vm.editingTitle) {
                                HeaderMiniPill(
                                    text = "Done",
                                    bg = Accent,
                                    fg = AccentFg,
                                    borderColor = Accent,
                                    onClick = { vm.editingTitle = false }
                                )
                            } else {
                                HeaderMiniPill(
                                    text = "Edit name",
                                    bg = TrackBg,
                                    fg = Dim,
                                    borderColor = CardBorder,
                                    onClick = { vm.editingTitle = true }
                                )
                            }

                            HeaderMiniPill(
                                text = "Change",
                                bg = AccentSoft,
                                fg = Accent,
                                borderColor = AccentBorder,
                                onClick = { vm.dismiss() }
                            )
                        }
                    }

                    // Compact iOS format toggle row
                    if (!audioOnly) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(TrackBg)
                                    .border(0.6.dp, CardBorder, RoundedCornerShape(10.dp))
                                    .padding(2.5.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                MiniToggleChip("Video", !isAudio) { vm.tab = 0 }
                                MiniToggleChip("Audio MP3", isAudio) { vm.tab = 1 }
                            }
                            Spacer(Modifier.weight(1f))
                            Text("Tap to save", color = Muted, fontSize = 11.sp)
                        }
                    } else {
                        Spacer(Modifier.height(10.dp))
                    }

                    // iOS Inset Grouped Quality List Card
                    val listShape = RoundedCornerShape(16.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(listShape)
                            .background(CardBg)
                            .border(0.6.dp, CardBorder, listShape)
                    ) {
                        if (!isAudio) {
                            info.videos.forEachIndexed { idx, v ->
                                QualityRow(
                                    label = v.label,
                                    sub = v.tag,
                                    sizeText = if (v.size > 0L) fmtSize(v.size) else "",
                                    showDivider = idx < info.videos.lastIndex,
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
                                    sizeText = "",
                                    showDivider = idx < info.audios.lastIndex,
                                    onClick = {
                                        vm.enqueueDirect(audio = true, index = idx)
                                        Toast.makeText(ctx, "Downloading ${a.label}", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                }
            }

            Phase.IDLE, Phase.ERROR -> {
                // Premium compact iOS empty link box with Paste option
                val cardShape = RoundedCornerShape(18.dp)
                val inputShape = RoundedCornerShape(13.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(cardShape)
                        .background(CardBg)
                        .border(0.6.dp, CardBorder, cardShape)
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AccentSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "↓",
                                    color = Accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = if (!vm.engineReady) "Preparing engine…" else "Paste link",
                                color = Fg,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = if (vm.engineReady) "Auto-fetch" else "Loading…",
                            color = Muted,
                            fontSize = 10.5.sp
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    // Sleek iOS Dark OLED link box with inline Paste / Go pill
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(inputShape)
                            .background(TrackBg)
                            .border(0.8.dp, CardBorder, inputShape)
                            .padding(start = 12.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (vm.url.isEmpty()) {
                                Text(
                                    text = "YouTube, Reel, or any link…",
                                    color = Muted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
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

                        if (vm.url.isBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (vm.engineReady) Accent else ActiveSeg)
                                    .clickable(enabled = vm.engineReady) {
                                        val raw = clip.getText()?.text?.trim().orEmpty()
                                        val found = extractUrl(raw)
                                        if (found != null) {
                                            vm.receiveShared(found)
                                        } else if (raw.isNotEmpty()) {
                                            vm.url = raw
                                        } else {
                                            Toast.makeText(ctx, "Clipboard me koi link nahi hai", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Paste",
                                    color = if (vm.engineReady) AccentFg else Dim,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(ActiveSeg)
                                        .clickable { vm.url = ""; vm.error = "" },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("×", color = Dim, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (vm.engineReady) Accent else ActiveSeg)
                                        .clickable(enabled = vm.engineReady) { vm.analyze() }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Grab",
                                        color = if (vm.engineReady) AccentFg else Dim,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = "Copy any link before opening GetIn — it fetches automatically.",
                        color = Muted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )

                    if (vm.phase == Phase.ERROR && vm.error.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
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
private fun MiniToggleChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) ActiveSeg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) Fg else Dim,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun QualityRow(
    label: String,
    sub: String,
    sizeText: String,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = Fg,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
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
            if (sizeText.isNotEmpty()) {
                Text(
                    text = sizeText,
                    color = Dim,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.width(8.dp))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(AccentSoft)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "↓",
                    color = Accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 14.dp),
                color = Hairline,
                thickness = 0.6.dp
            )
        }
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
            .padding(horizontal = SideInset)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 10.dp),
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
                    color = Dim,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { Queue.clearFinished() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

        if (filtered.isEmpty()) {
            val emptyShape = RoundedCornerShape(16.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(emptyShape)
                    .background(CardBg)
                    .border(0.6.dp, CardBorder, emptyShape)
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("No saved files yet.", color = Dim, fontSize = 12.sp)
            }
        } else {
            val groupShape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(groupShape)
                    .background(CardBg)
                    .border(0.6.dp, CardBorder, groupShape)
            ) {
                filtered.forEachIndexed { idx, job ->
                    key(job.id) {
                        SavedJobRow(job, ctx, showDivider = idx < filtered.lastIndex)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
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
        targetValue = j.progress.coerceIn(0.03f, 1f),
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "dlProgress"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TrackBg)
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
                            SmallActionPill("Remove", TrackBg, Dim) { Queue.remove(j) }
                        }
                        else -> {
                            SmallActionPill("Remove", TrackBg, Dim) { Queue.remove(j) }
                        }
                    }
                }
            }

            if (j.state == JobState.RUNNING) {
                Spacer(Modifier.height(9.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(TrackBg)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(smoothProgress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color(0xFF3B82F6), Accent, Color(0xFF93C5FD))
                                )
                            )
                    )
                }
            }

            if (j.state == JobState.FAILED && j.error.isNotEmpty()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = j.error,
                    color = Err,
                    fontSize = 10.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 66.dp),
                color = Hairline,
                thickness = 0.6.dp
            )
        }
    }
}

@Composable
fun OledIosCompactScreen(vm: MainVM) {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val activeCount = Queue.jobs.count { it.state == JobState.RUNNING || it.state == JobState.QUEUED }

    val pillLabel = when {
        !vm.engineReady -> "Preparing…"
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
                .padding(top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Image(
                painter = painterResource(id = R.drawable.getin_wordmark),
                contentDescription = "geTin",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(30.dp)
            )

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (vm.engineReady) TrackBg else CardBg)
                    .border(
                        0.6.dp,
                        if (vm.engineReady) AccentBorder else CardBorder,
                        RoundedCornerShape(50)
                    )
                    .clickable(enabled = vm.engineReady) { vm.updateEngine() }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                !vm.engineReady -> Muted
                                vm.engineMsg.contains("✓") -> Ok
                                else -> Accent
                            }
                        )
                )
                Text(
                    text = pillLabel,
                    color = if (vm.engineReady) Fg else Muted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        TopIosSegmentedBar(vm = vm, activeCount = activeCount, totalCount = Queue.jobs.size)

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
    }
}
