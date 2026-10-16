package com.mrstream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mrstream.LibraryUi
import com.mrstream.net.LibraryItem

@Composable
fun LibraryScreen(
    library: LibraryUi,
    posterUrl: (LibraryItem) -> String?,
    onSelect: (LibraryItem) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val visible = library.items.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Background)
            .statusBarsPadding(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Tutup", tint = Palette.Text) }
            Column(Modifier.weight(1f)) {
                Eyebrow("Koleksi kamu")
                Text("Pilih film", style = MaterialTheme.typography.titleLarge)
            }
            IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang", tint = Palette.TextMuted) }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Cari judul…") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Palette.TextMuted) },
            singleLine = true,
            shape = RoundedCornerShape(50),
            colors = fieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        when {
            library.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Palette.Indigo)
            }

            visible.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    library.error ?: if (query.isBlank()) "Belum ada film. Tambahkan film ke Jellyfin atau R2." else "Tidak ditemukan",
                    color = if (library.error != null) Palette.Danger else Palette.TextMuted,
                )
            }

            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                library.error?.let { error ->
                    item(span = { GridItemSpan(maxLineSpan) }) { Text(error, color = Palette.Warning) }
                }
                items(visible, key = { it.id }) { item ->
                    PosterCard(item, posterUrl(item)) { onSelect(item) }
                }
            }
        }
    }
}

@Composable
private fun PosterCard(item: LibraryItem, poster: String?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(modifier = Modifier.clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(Palette.SurfaceHigh, Palette.Surface))),
        ) {
            Icon(
                Icons.Filled.Movie,
                contentDescription = null,
                tint = Palette.Outline,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(36.dp),
            )
            if (poster != null) {
                AsyncImage(
                    model = poster,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            SourceChip(
                if (item.source == "jellyfin") "Mini PC" else "Cloud",
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        val meta = listOfNotNull(item.year?.toString(), item.durationMs?.let(::formatDuration)).joinToString(" · ")
        if (meta.isNotEmpty()) Text(meta, color = Palette.TextMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SourceChip(label: String, modifier: Modifier = Modifier) {
    Text(
        label,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private fun formatDuration(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60}j ${minutes % 60}m" else "${minutes}m"
}
