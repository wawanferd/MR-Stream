package com.mrstream.ui

import android.content.Intent
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.mrstream.UiState
import com.mrstream.net.ConnectionState
import com.mrstream.net.Member

@Composable
fun RoomScreen(
    ui: UiState,
    player: Player,
    fullscreen: Boolean,
    onFullscreen: (Boolean) -> Unit,
    onLeave: () -> Unit,
    onPickMovie: () -> Unit,
    onRetry: () -> Unit,
    onQuality: (String) -> Unit,
    onDismissQualityHint: () -> Unit,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    // The player stays at the same place in the tree in both layouts so it is never recreated.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (fullscreen) Color.Black else Palette.Background),
    ) {
        if (!fullscreen) {
            RoomTopBar(ui, onLeave)
        }
        Box(
            modifier = if (fullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black)
            },
        ) {
            if (ui.media != null) {
                VideoPlayer(player, fullscreen, onFullscreen, onControlsVisible = { controlsVisible = it })
            } else {
                EmptyPlayer(isHost = ui.isHost)
            }
            ui.playerError?.let { PlayerErrorOverlay(it, onRetry) }
            if (fullscreen && ui.media != null) {
                // In fullscreen the details are hidden, so quality lives on top of the video.
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .width(360.dp),
                ) {
                    AnimatedVisibility(visible = controlsVisible) {
                        QualityButton(ui.media, ui.quality, onQuality, overVideo = true)
                    }
                    ui.qualityHint?.let { hint ->
                        QualityHintBanner(hint, onAccept = { onQuality(hint) }, onDismiss = onDismissQualityHint)
                    }
                }
            }
        }
        if (!fullscreen) {
            RoomDetails(ui, onPickMovie, onQuality, onDismissQualityHint)
        }
    }
}

@Composable
private fun RoomTopBar(ui: UiState, onLeave: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val roomId = ui.roomId.orEmpty()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        IconButton(onClick = onLeave) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Keluar room", tint = Palette.Text)
        }
        if (ui.solo) {
            Column(Modifier.weight(1f)) {
                Eyebrow("Mode")
                Text("Nonton sendiri", style = MaterialTheme.typography.titleLarge)
            }
            ConnectionPill(ui.connection)
        } else {
            Column(Modifier.weight(1f)) {
                Eyebrow("Kode room")
                Text(
                    roomId,
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                )
            }
            ConnectionPill(ui.connection)
            IconButton(onClick = { clipboard.setText(AnnotatedString(roomId)) }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Salin kode", tint = Palette.TextMuted)
            }
            IconButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Yuk nonton bareng di MR Stream! Kode room: $roomId (password aku kirim terpisah)")
                }
                context.startActivity(Intent.createChooser(send, "Bagikan kode room"))
            }) {
                Icon(Icons.Filled.Share, contentDescription = "Bagikan", tint = Palette.TextMuted)
            }
        }
    }
}

@Composable
private fun ConnectionPill(connection: ConnectionState) {
    val (label, color) = when (connection) {
        ConnectionState.Connected -> "Live" to Palette.Success
        ConnectionState.Connecting, ConnectionState.Reconnecting -> "Menyambung" to Palette.Warning
        ConnectionState.Closed -> "Terputus" to Palette.Danger
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(
    player: Player,
    fullscreen: Boolean,
    onFullscreen: (Boolean) -> Unit,
    onControlsVisible: (Boolean) -> Unit,
) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                this.player = player
                keepScreenOn = true
                setShowNextButton(false)
                setShowPreviousButton(false)
                setShowSubtitleButton(true)
                controllerShowTimeoutMs = 3_500
                setFullscreenButtonClickListener { onFullscreen(it) }
                setControllerVisibilityListener(
                    PlayerView.ControllerVisibilityListener { visibility -> onControlsVisible(visibility == View.VISIBLE) },
                )
            }
        },
        update = { view ->
            view.player = player
            view.setFullscreenButtonState(fullscreen)
        },
        onRelease = { view -> view.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun EmptyPlayer(isHost: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Palette.SurfaceHigh, Palette.Background))),
    ) {
        Icon(Icons.Filled.Movie, contentDescription = null, tint = Palette.Indigo, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            if (isHost) "Pilih film untuk mulai" else "Menunggu host memilih film…",
            color = Palette.TextMuted,
        )
    }
}

@Composable
private fun PlayerErrorOverlay(message: String, onRetry: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
            .padding(16.dp),
    ) {
        Text(message, color = Palette.Danger)
        TextButton(onClick = onRetry) { Text("Coba lagi") }
    }
}

@Composable
private fun RoomDetails(
    ui: UiState,
    onPickMovie: () -> Unit,
    onQuality: (String) -> Unit,
    onDismissQualityHint: () -> Unit,
) {
    val host = ui.members.firstOrNull { it.isHost }
    Column(
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ui.roomState.playing) {
                    LiveBadge()
                    Spacer(Modifier.width(8.dp))
                }
                Eyebrow(
                    when {
                        ui.solo -> "Nonton sendiri"
                        host != null -> "Hosted by ${host.name}"
                        else -> "Room privat"
                    },
                )
            }
            Text(
                ui.media?.title ?: "Belum ada film",
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            ui.media?.let { media ->
                Spacer(Modifier.height(4.dp))
                QualityButton(media, ui.quality, onQuality)
            }
        }

        ui.qualityHint?.let { hint ->
            QualityHintBanner(hint, onAccept = { onQuality(hint) }, onDismiss = onDismissQualityHint)
        }

        AnimatedVisibility(visible = ui.roomState.waitingFor.isNotEmpty()) {
            WaitingBanner(ui.roomState.waitingFor)
        }

        if (!ui.solo) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Eyebrow("Penonton · ${ui.members.size}")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(ui.members, key = { it.id }) { MemberChip(it) }
                }
            }
        }

        if (ui.isHost) {
            GradientButton(
                text = if (ui.media == null) "Pilih film" else "Ganti film",
                onClick = onPickMovie,
                leading = { Icon(Icons.Filled.Movie, contentDescription = null, tint = Color.White) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                "Semua orang di room bisa play, pause, dan geser. Host yang memilih film.",
                color = Palette.TextMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun LiveBadge() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Palette.Danger)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
        Spacer(Modifier.width(4.dp))
        Text("LIVE", color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun WaitingBanner(names: List<String>) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Warning.copy(alpha = 0.12f))
            .border(1.dp, Palette.Warning.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Text(
            "Menunggu ${names.joinToString(", ")} selesai memuat…",
            color = Palette.Warning,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun MemberChip(member: Member) {
    val ring = when {
        member.stalled -> Palette.Danger
        member.buffering -> Palette.Warning
        else -> Palette.Success
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
        Box {
            Avatar(member.name, ring)
            if (member.isHost) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = "Host",
                    tint = Palette.Warning,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Palette.Background),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(member.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        Text(
            when {
                member.stalled -> "macet"
                member.buffering -> "memuat"
                else -> "siap"
            },
            color = ring,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        )
    }
}
