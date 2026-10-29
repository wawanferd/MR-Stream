package com.mrstream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mrstream.DetailsUi
import com.mrstream.net.Episode

/** Synopsis and play button for a movie, or the episode list for a series. */
@Composable
fun DetailsScreen(
    ui: DetailsUi,
    posterUrl: (String?) -> String?,
    onBack: () -> Unit,
    onPlay: (mediaId: String, title: String) -> Unit,
) {
    val details = ui.details
    val seasons = details?.episodes.orEmpty().groupBy { it.season }
    var season by remember(details?.id) { mutableStateOf(seasons.keys.firstOrNull()) }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        item {
            Header(
                title = details?.title ?: ui.item.title,
                image = posterUrl(details?.backdropUrl ?: details?.posterUrl ?: ui.item.posterUrl),
                onBack = onBack,
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 20.dp)) {
                val meta = listOfNotNull(
                    details?.provider ?: ui.item.provider,
                    (details?.year ?: ui.item.year)?.toString(),
                    details?.takeIf { it.type == "series" }?.let { "${it.episodes.size} episode" },
                ).joinToString(" · ")
                Eyebrow(meta)
                Text(details?.title ?: ui.item.title, style = MaterialTheme.typography.headlineSmall)
                when {
                    ui.loading -> Text("Memuat detail…", color = Palette.TextMuted)
                    ui.error != null -> Text(ui.error, color = Palette.Danger, style = MaterialTheme.typography.bodyMedium)
                    details != null && details.type != "series" -> GradientButton(
                        text = "Putar di room",
                        onClick = { onPlay(details.id, details.title) },
                        leading = { Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                details?.plot?.let { Plot(it) }
            }
        }

        if (details != null && details.type == "series") {
            if (seasons.size > 1) {
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(seasons.keys.toList()) { key ->
                            SeasonChip(if (key == null) "Lainnya" else "Season $key", selected = key == season) { season = key }
                        }
                    }
                }
            } else {
                item { Spacer(Modifier.height(12.dp)) }
            }
            items(seasons[season].orEmpty(), key = { it.id }) { episode ->
                EpisodeRow(episode) { onPlay(episode.id, "${details.title} · ${episode.title}") }
            }
        }
    }
}

@Composable
private fun Header(title: String, image: String?, onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
            .background(Palette.SurfaceHigh),
    ) {
        if (image != null) {
            AsyncImage(model = image, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        // Fade the picture into the page so the title below reads well.
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent, Palette.Background))),
        )
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(8.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.4f)),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = Color.White)
        }
    }
}

@Composable
private fun Plot(text: String) {
    var expanded by remember { mutableStateOf(false) }
    Text(
        text,
        color = Palette.TextMuted,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable { expanded = !expanded },
    )
}

@Composable
private fun SeasonChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color.White else Palette.TextMuted,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Palette.Indigo else Palette.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun EpisodeRow(episode: Episode, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Palette.Surface),
        ) {
            Text(episode.episode?.toString() ?: "•", style = MaterialTheme.typography.titleMedium, color = Palette.Indigo)
        }
        Spacer(Modifier.width(14.dp))
        Text(
            episode.title,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.Filled.PlayArrow, contentDescription = "Putar", tint = Palette.TextMuted)
    }
}
