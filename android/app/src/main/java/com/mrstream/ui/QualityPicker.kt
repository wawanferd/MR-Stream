package com.mrstream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mrstream.net.Media
import com.mrstream.net.Quality

/**
 * Pill showing this phone's quality; tapping it opens the list of qualities the
 * movie offers. Only this phone changes, everyone else keeps their own choice.
 */
@Composable
fun QualityButton(media: Media, requested: String, onSelect: (String) -> Unit, overVideo: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(shape)
                .background(if (overVideo) Color.Black.copy(alpha = 0.55f) else Palette.Surface)
                .border(1.dp, if (overVideo) Color.White.copy(alpha = 0.2f) else Palette.Outline, shape)
                .clickable { open = true }
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Icon(Icons.Filled.HighQuality, contentDescription = null, tint = Palette.Indigo, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "Kualitas: ${Quality.label(media.quality)}",
                style = MaterialTheme.typography.labelLarge,
                color = if (overVideo) Color.White else Palette.Text,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Pilih kualitas", tint = Palette.TextMuted)
        }

        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = Palette.SurfaceHigh,
        ) {
            Text(
                "Hanya untuk HP ini",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            media.qualities.forEach { quality ->
                val selected = quality == media.quality
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(Quality.label(quality), color = if (selected) Palette.Indigo else Palette.Text)
                            Text(Quality.description(quality), style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
                        }
                    },
                    trailingIcon = {
                        if (selected) Icon(Icons.Filled.Check, contentDescription = "Dipakai", tint = Palette.Indigo)
                    },
                    onClick = {
                        open = false
                        if (quality != requested || quality != media.quality) onSelect(quality)
                    },
                )
            }
        }
    }
}

/** Shown after repeated stalls: offers to switch this phone to a lighter stream. */
@Composable
fun QualityHintBanner(hint: String, onAccept: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Palette.SurfaceHigh)
            .border(1.dp, Palette.Indigo.copy(alpha = 0.5f), shape)
            .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
    ) {
        Icon(Icons.Filled.SignalCellularAlt, contentDescription = null, tint = Palette.Warning, modifier = Modifier.size(20.dp))
        Text(
            "Koneksi tersendat. Turunkan ke ${Quality.label(hint)}?",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDismiss) { Text("Nanti", color = Palette.TextMuted) }
        TextButton(onClick = onAccept) { Text("Turunkan") }
    }
}
