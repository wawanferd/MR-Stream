package com.mrstream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Dark "cinema" palette: near-black surfaces with one electric indigo-to-blue
 * accent, inspired by watch-party / streaming concepts on Dribbble.
 */
object Palette {
    val Background = Color(0xFF0A0A12)
    val Surface = Color(0xFF14141F)
    val SurfaceHigh = Color(0xFF1C1C2A)
    val Outline = Color(0xFF2A2A3C)
    val Text = Color(0xFFF4F4FA)
    val TextMuted = Color(0xFF9A9AB0)
    val Indigo = Color(0xFF7B61FF)
    val Blue = Color(0xFF2E8BFF)
    val Success = Color(0xFF3DDC97)
    val Warning = Color(0xFFFFB547)
    val Danger = Color(0xFFFF5C7A)

    val Accent = Brush.linearGradient(listOf(Indigo, Blue))
}

private val colors = darkColorScheme(
    primary = Palette.Indigo,
    onPrimary = Color.White,
    secondary = Palette.Blue,
    background = Palette.Background,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.SurfaceHigh,
    onSurfaceVariant = Palette.TextMuted,
    outline = Palette.Outline,
    error = Palette.Danger,
)

private val typography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
    )
}

@Composable
fun MRStreamTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}

/** Small uppercase caption, e.g. "HOSTED BY". */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Palette.TextMuted) {
    Text(text.uppercase(), modifier = modifier, style = MaterialTheme.typography.labelSmall, color = color)
}

/** Primary pill button filled with the accent gradient. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(50)
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        shape = shape,
        contentPadding = PaddingValues(),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            disabledContainerColor = Palette.SurfaceHigh,
        ),
        modifier = modifier.height(54.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(shape)
                .background(if (enabled) Palette.Accent else Brush.linearGradient(listOf(Palette.SurfaceHigh, Palette.SurfaceHigh))),
        ) {
            if (loading) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    leading?.invoke()
                    Text(text, style = MaterialTheme.typography.titleMedium, color = if (enabled) Color.White else Palette.TextMuted)
                }
            }
        }
    }
}

/** Round avatar with the member's initial; the ring shows whether they are ready. */
@Composable
fun Avatar(name: String, ring: Color, size: Dp = 52.dp) {
    val hues = listOf(
        listOf(Color(0xFF7B61FF), Color(0xFF2E8BFF)),
        listOf(Color(0xFFFF6B9A), Color(0xFFFF9F43)),
        listOf(Color(0xFF00C2A8), Color(0xFF2E8BFF)),
        listOf(Color(0xFFB45CFF), Color(0xFFFF5C7A)),
        listOf(Color(0xFFFFB547), Color(0xFFFF5C7A)),
    )
    val gradient = hues[(name.hashCode() and Int.MAX_VALUE) % hues.size]
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .border(2.dp, ring, CircleShape)
            .padding(4.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(gradient)),
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            style = TextStyle(fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Bold, color = Color.White),
        )
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.Indigo,
    unfocusedBorderColor = Palette.Outline,
    focusedContainerColor = Palette.Surface,
    unfocusedContainerColor = Palette.Surface,
    cursorColor = Palette.Indigo,
    focusedLabelColor = Palette.Indigo,
)

val CardShape = RoundedCornerShape(24.dp)
