package com.mrstream.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun SetupScreen(
    serverUrl: String,
    displayName: String,
    accessCode: String,
    defaultServerUrl: String,
    onSave: (serverUrl: String, name: String, accessCode: String) -> Unit,
) {
    var url by rememberSaveable { mutableStateOf(serverUrl) }
    var name by rememberSaveable { mutableStateOf(displayName) }
    var code by rememberSaveable { mutableStateOf(accessCode) }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Eyebrow("Pengaturan")
        Text("Sambungkan ke\nmini PC kamu", style = MaterialTheme.typography.displaySmall)
        Text(
            "Alamat server MR-Stream. Domain sendiri (Cloudflare Tunnel), contoh: nonton.mrstream.my.id. Lewat Tailscale: 100.64.12.34:8080",
            color = Palette.TextMuted,
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Alamat server") },
            placeholder = { Text(defaultServerUrl.substringAfter("://").ifBlank { "nonton.mrstream.my.id" }) },
            supportingText = if (defaultServerUrl.isNotBlank()) {
                { Text("Kosongkan untuk memakai alamat bawaan: ${defaultServerUrl.substringAfter("://")}") }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(32) },
            label = { Text("Nama kamu") },
            singleLine = true,
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text("Kode akses server (opsional)") },
            supportingText = { Text("Hanya untuk yang membuat room. Teman cukup kode room + password.") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        GradientButton(
            text = "Simpan",
            enabled = (url.isNotBlank() || defaultServerUrl.isNotBlank()) && name.isNotBlank(),
            onClick = { onSave(url, name, code) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
