package com.mrstream.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LobbyScreen(
    displayName: String,
    busy: Boolean,
    onJoin: (code: String, password: String) -> Unit,
    onCreate: (password: String) -> Unit,
    onSolo: () -> Unit,
    onSettings: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Palette.Accent),
            ) {
                Text("MR", style = TextStyle(fontWeight = FontWeight.Black, fontSize = 13.sp, color = Color.White))
            }
            Text("  MR Stream", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onSettings) {
                Icon(Icons.Filled.Settings, contentDescription = "Pengaturan", tint = Palette.TextMuted)
            }
        }

        Spacer(Modifier.height(40.dp))
        Eyebrow("Halo, $displayName")
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                append("Nonton bareng,\n")
                withStyle(SpanStyle(color = Palette.Indigo)) { append("detik yang sama.") }
            },
            style = MaterialTheme.typography.displaySmall,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Saat host di 1:25, semua orang di room juga di 1:25. Play, pause, dan geser ikut semua.",
            color = Palette.TextMuted,
        )

        Spacer(Modifier.height(32.dp))
        SegmentedTabs(listOf("Gabung", "Buat room", "Sendiri"), selected = tab, onSelect = { tab = it })
        Spacer(Modifier.height(16.dp))

        AnimatedContent(targetState = tab, label = "lobby-tab") { selected ->
            when (selected) {
                0 -> JoinCard(busy, onJoin)
                1 -> CreateCard(busy, onCreate)
                else -> SoloCard(busy, onSolo)
            }
        }
    }
}

@Composable
private fun SegmentedTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Palette.Surface)
            .border(1.dp, Palette.Outline, RoundedCornerShape(50))
            .padding(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (active) Palette.SurfaceHigh else Color.Transparent)
                    .clickable { onSelect(index) },
            ) {
                Text(label, color = if (active) Palette.Text else Palette.TextMuted, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@Composable
private fun JoinCard(busy: Boolean, onJoin: (String, String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    LobbyCard {
        Eyebrow("Kode room")
        OutlinedTextField(
            value = code,
            onValueChange = { v -> code = v.uppercase().filter { it.isLetterOrDigit() }.take(6) },
            placeholder = { Text("ABC123", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
            singleLine = true,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 8.sp,
                textAlign = TextAlign.Center,
                color = Palette.Text,
            ),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        PasswordField(password) { password = it }
        GradientButton(
            text = "Gabung",
            enabled = code.length == 6 && password.isNotEmpty(),
            loading = busy,
            onClick = { onJoin(code, password) },
            leading = { Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, tint = Color.White) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CreateCard(busy: Boolean, onCreate: (String) -> Unit) {
    var password by rememberSaveable { mutableStateOf("") }
    LobbyCard {
        Text("Room privat", style = MaterialTheme.typography.titleMedium)
        Text(
            "Buat password, lalu bagikan kode room dan password hanya ke pasangan atau teman dekat.",
            color = Palette.TextMuted,
        )
        PasswordField(password) { password = it }
        GradientButton(
            text = "Buat room",
            enabled = password.length >= 4,
            loading = busy,
            onClick = { onCreate(password) },
            leading = { Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SoloCard(busy: Boolean, onSolo: () -> Unit) {
    LobbyCard {
        Text("Nonton sendiri", style = MaterialTheme.typography.titleMedium)
        Text(
            "Pilih film lalu tonton sendiri, tanpa kode room dan password. Tidak ada orang lain yang bisa ikut masuk.",
            color = Palette.TextMuted,
        )
        GradientButton(
            text = "Mulai nonton",
            loading = busy,
            onClick = onSolo,
            leading = { Icon(Icons.Filled.Person, contentDescription = null, tint = Color.White) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("Password room") },
        supportingText = { Text("Minimal 4 karakter") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        colors = fieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun LobbyCard(content: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Palette.Surface)
            .border(1.dp, Palette.Outline, CardShape)
            .padding(20.dp),
    ) {
        content()
    }
}
