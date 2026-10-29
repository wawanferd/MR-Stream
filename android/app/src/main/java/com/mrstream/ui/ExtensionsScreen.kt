package com.mrstream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mrstream.ExtensionsUi
import com.mrstream.LibraryController
import com.mrstream.net.InstalledExtension
import com.mrstream.net.PluginInfo
import com.mrstream.net.RepoInfo

/** Installed extensions, repositories and the plugins they offer, CloudStream style. */
@Composable
fun ExtensionsScreen(ui: ExtensionsUi, library: LibraryController, onBack: () -> Unit) {
    val updates = ui.repos.flatMap { it.plugins }.filter { it.updateAvailable }.associateBy { it.internalName }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = Palette.Text) }
            Column(Modifier.weight(1f)) {
                Eyebrow("Berjalan di mini PC")
                Text("Extension", style = MaterialTheme.typography.titleLarge)
            }
            if (ui.loading) {
                CircularProgressIndicator(color = Palette.Indigo, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(14.dp))
            } else {
                IconButton(onClick = library::loadExtensions) { Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang", tint = Palette.TextMuted) }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                NoticeCard(
                    "Extension menjalankan kode di mini PC dan mengambil film dari situs lain. " +
                        "Pasang hanya dari repository yang kamu percaya, dan pastikan kamu berhak menonton kontennya.",
                    Palette.Warning,
                )
            }
            if (ui.errors.isNotEmpty()) item { NoticeCard(ui.errors.joinToString("\n"), Palette.Danger) }

            item { SectionTitle("Terpasang", "${ui.installed.size} extension") }
            if (ui.installed.isEmpty() && !ui.loading) {
                item { Hint("Belum ada. Pasang dari daftar repository di bawah.") }
            }
            items(ui.installed, key = { "installed/${it.internalName}" }) { ext ->
                InstalledCard(ext, update = updates[ext.internalName], busy = ext.internalName in ui.busy, library = library)
            }

            item { SectionTitle("Repository", "Sumber daftar extension") }
            item { AddRepo(busy = ui.busy, onAdd = library::addRepo) }
            ui.repos.forEach { repo ->
                item(key = "repo/${repo.url}") { RepoHeader(repo, busy = repo.url in ui.busy, onRemove = { library.removeRepo(repo.url) }) }
                items(repo.plugins, key = { "plugin/${repo.url}/${it.internalName}" }) { plugin ->
                    PluginCard(plugin, busy = plugin.internalName in ui.busy, onInstall = { library.install(plugin) })
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
        Eyebrow(subtitle)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Palette.TextMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp))
}

@Composable
private fun ExtCard(content: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.Outline, RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun ExtIcon(url: String?) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Palette.SurfaceHigh),
    ) {
        Icon(Icons.Filled.Extension, contentDescription = null, tint = Palette.Indigo, modifier = Modifier.size(20.dp))
        if (url != null) AsyncImage(model = url, contentDescription = null, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun InstalledCard(ext: InstalledExtension, update: PluginInfo?, busy: Boolean, library: LibraryController) {
    ExtCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExtIcon(ext.iconUrl)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(ext.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull("v${ext.version}", ext.language?.uppercase()).joinToString(" · "),
                    color = Palette.TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (busy) {
                CircularProgressIndicator(color = Palette.Indigo, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
                IconButton(onClick = { library.uninstall(ext.internalName, ext.name) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Hapus", tint = Palette.TextMuted)
                }
            }
        }
        if (ext.mainPage.isNotEmpty()) {
            Text("Beranda: ${ext.mainPage.joinToString(", ")}", color = Palette.TextMuted, style = MaterialTheme.typography.bodySmall)
        }
        ext.error?.let { Text("Gagal dimuat: $it", color = Palette.Danger, style = MaterialTheme.typography.bodySmall) }
        if (update != null && !busy) {
            GradientButton(text = "Perbarui ke v${update.version}", onClick = { library.install(update) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AddRepo(busy: Set<String>, onAdd: (String) -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            placeholder = { Text("https://…/repo.json") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            colors = fieldColors(),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        val adding = url.trim() in busy
        TextButton(
            enabled = url.isNotBlank() && !adding,
            onClick = {
                onAdd(url.trim())
                url = ""
            },
        ) { Text(if (adding) "…" else "Tambah") }
    }
}

@Composable
private fun RepoHeader(repo: RepoInfo, busy: Boolean, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(repo.name, style = MaterialTheme.typography.titleSmall)
                if (repo.builtin) {
                    Spacer(Modifier.width(8.dp))
                    Badge("Bawaan", Palette.Success)
                }
            }
            Text(
                repo.description ?: repo.url,
                color = Palette.TextMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!repo.builtin) {
            if (busy) {
                CircularProgressIndicator(color = Palette.Indigo, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
                IconButton(onClick = onRemove) { Icon(Icons.Filled.Delete, contentDescription = "Hapus repository", tint = Palette.TextMuted) }
            }
        }
    }
}

@Composable
private fun PluginCard(plugin: PluginInfo, busy: Boolean, onInstall: () -> Unit) {
    ExtCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExtIcon(plugin.iconUrl)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(plugin.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    statusBadge(plugin.status)?.let { (label, color) ->
                        Spacer(Modifier.width(6.dp))
                        Badge(label, color)
                    }
                }
                Text(
                    listOfNotNull(
                        "v${plugin.version}",
                        plugin.language?.uppercase(),
                        plugin.tvTypes.takeIf { it.isNotEmpty() }?.joinToString("/"),
                        plugin.authors.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    ).joinToString(" · "),
                    color = Palette.TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                busy -> CircularProgressIndicator(color = Palette.Indigo, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                !plugin.compatible -> Badge("Butuh update app", Palette.Danger)
                plugin.installedVersion == null -> OutlinedButton(onClick = onInstall) { Text("Pasang") }
                plugin.updateAvailable -> OutlinedButton(onClick = onInstall) { Text("Perbarui") }
                else -> Badge("Terpasang", Palette.Success)
            }
        }
        plugin.description?.let { Text(it, color = Palette.TextMuted, style = MaterialTheme.typography.bodySmall) }
    }
}

/** CloudStream's plugin status codes: 0 down, 1 ok, 2 slow, 3 beta. */
private fun statusBadge(status: Int): Pair<String, Color>? = when (status) {
    0 -> "Mati" to Palette.Danger
    2 -> "Lambat" to Palette.Warning
    3 -> "Beta" to Palette.Blue
    else -> null
}

@Composable
private fun Badge(label: String, color: Color) {
    Text(
        label,
        color = color,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
