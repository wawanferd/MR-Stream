package com.mrstream.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mrstream.LibraryController
import com.mrstream.LibraryPage
import com.mrstream.LibraryState
import com.mrstream.net.LibraryItem

/**
 * The host's movie picker. Own files (Jellyfin / R2) play right away; extension
 * items open a details page first, where a movie or an episode is picked.
 */
@Composable
fun LibraryScreen(
    state: LibraryState,
    library: LibraryController,
    posterUrl: (String?) -> String?,
    onPlay: (mediaId: String, title: String) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { if (!library.back()) onClose() }

    val pick: (LibraryItem) -> Unit = { item ->
        if (item.fromExtension) library.openDetails(item) else onPlay(item.id, item.title)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Background),
    ) {
        when (state.page) {
            LibraryPage.Browse -> BrowsePage(state, library, posterUrl, pick, onClose)
            LibraryPage.AllOwn -> AllOwnPage(state, library, posterUrl, pick)
            LibraryPage.Details -> state.details?.let { DetailsScreen(it, posterUrl, onBack = { library.back() }, onPlay = onPlay) }
            LibraryPage.Extensions -> ExtensionsScreen(state.extensions, library, onBack = { library.back() })
        }
    }
}

@Composable
private fun BrowsePage(
    state: LibraryState,
    library: LibraryController,
    posterUrl: (String?) -> String?,
    pick: (LibraryItem) -> Unit,
    onClose: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val query = state.query.trim()
    val ownMatches = state.ownItems.filter { query.isEmpty() || it.title.contains(query, ignoreCase = true) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Tutup", tint = Palette.Text) }
            Column(Modifier.weight(1f)) {
                Eyebrow("Koleksi & extension")
                Text("Pilih film", style = MaterialTheme.typography.titleLarge)
            }
            IconButton(onClick = library::openExtensions) {
                Icon(Icons.Filled.Extension, contentDescription = "Extension", tint = Palette.Indigo)
            }
            IconButton(onClick = library::load) {
                Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang", tint = Palette.TextMuted)
            }
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = library::setQuery,
            placeholder = { Text("Cari di koleksi & extension…") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Palette.TextMuted) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { library.setQuery("") }) { Icon(Icons.Filled.Close, contentDescription = "Hapus", tint = Palette.TextMuted) }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(50),
            colors = fieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                library.search()
            }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        if (state.loading || state.searching) {
            LinearProgressIndicator(color = Palette.Indigo, trackColor = Color.Transparent, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }

        LazyColumn(
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            if (state.errors.isNotEmpty()) {
                item { NoticeCard(state.errors.joinToString("\n"), Palette.Warning) }
            }

            if (query.isEmpty()) {
                if (ownMatches.isNotEmpty()) {
                    item {
                        PosterRow("Koleksi kamu", "Mini PC & Cloud", ownMatches, posterUrl, pick, onSeeAll = library::openAllOwn)
                    }
                }
                items(state.sections, key = { "${it.provider}/${it.name}" }) { section ->
                    PosterRow(section.name, section.providerName, section.items, posterUrl, pick)
                }
                if (!state.loading && state.sections.isEmpty()) {
                    item { ExtensionPromo(onOpen = library::openExtensions) }
                }
            } else {
                if (ownMatches.isNotEmpty()) {
                    item { PosterRow("Koleksi kamu", "Cocok dengan \"$query\"", ownMatches, posterUrl, pick, onSeeAll = library::openAllOwn) }
                }
                val results = state.searchResults
                if (results == null) {
                    item {
                        Text(
                            "Tekan cari di keyboard untuk mencari juga di extension.",
                            color = Palette.TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                } else {
                    items(results, key = { it.provider }) { group ->
                        PosterRow(group.providerName, "Hasil extension", group.items, posterUrl, pick)
                    }
                    if (results.isEmpty() && ownMatches.isEmpty() && !state.searching) {
                        item { Text("Tidak ditemukan", color = Palette.TextMuted, modifier = Modifier.padding(horizontal = 20.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AllOwnPage(
    state: LibraryState,
    library: LibraryController,
    posterUrl: (String?) -> String?,
    pick: (LibraryItem) -> Unit,
) {
    val query = state.query.trim()
    val visible = state.ownItems.filter { query.isEmpty() || it.title.contains(query, ignoreCase = true) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            IconButton(onClick = { library.back() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = Palette.Text)
            }
            Column(Modifier.weight(1f)) {
                Eyebrow("Mini PC & Cloud")
                Text("Koleksi kamu", style = MaterialTheme.typography.titleLarge)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 108.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            items(visible, key = { it.id }) { item -> PosterCard(item, posterUrl(item.posterUrl)) { pick(item) } }
        }
    }
}

@Composable
private fun PosterRow(
    title: String,
    subtitle: String,
    items: List<LibraryItem>,
    posterUrl: (String?) -> String?,
    pick: (LibraryItem) -> Unit,
    onSeeAll: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(horizontal = 20.dp)) {
            Column(Modifier.weight(1f)) {
                Eyebrow(subtitle)
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (onSeeAll != null) TextButton(onClick = onSeeAll) { Text("Lihat semua") }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items, key = { it.id }) { item ->
                Box(Modifier.width(118.dp)) { PosterCard(item, posterUrl(item.posterUrl)) { pick(item) } }
            }
        }
    }
}

@Composable
private fun ExtensionPromo(onOpen: () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .background(Brush.linearGradient(listOf(Palette.Indigo.copy(alpha = 0.22f), Palette.Blue.copy(alpha = 0.12f))))
            .border(1.dp, Palette.Indigo.copy(alpha = 0.4f), CardShape)
            .padding(20.dp),
    ) {
        Icon(Icons.Filled.Extension, contentDescription = null, tint = Palette.Indigo)
        Text("Tambah sumber film dengan extension", style = MaterialTheme.typography.titleMedium)
        Text(
            "Seperti CloudStream: pasang extension dari repository, lalu filmnya muncul di sini. Coba \"Internet Archive\" untuk film klasik gratis.",
            color = Palette.TextMuted,
            style = MaterialTheme.typography.bodySmall,
        )
        GradientButton(text = "Buka extension", onClick = onOpen, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun NoticeCard(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        color = color,
        style = MaterialTheme.typography.bodySmall,
        modifier = modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = 0.1f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(14.dp),
    )
}

@Composable
fun PosterCard(item: LibraryItem, poster: String?, onClick: () -> Unit) {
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
                when (item.source) {
                    "jellyfin" -> "Mini PC"
                    "r2" -> "Cloud"
                    else -> if (item.type == "series") "Serial" else (item.provider ?: "Extension")
                },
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
fun SourceChip(label: String, modifier: Modifier = Modifier) {
    Text(
        label,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun CenteredProgress() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Indigo) }
}

fun formatDuration(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60}j ${minutes % 60}m" else "${minutes}m"
}
