package com.uni404.speechkit.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.uni404.speechkit.data.ThemeSpec

val LocalSpec = staticCompositionLocalOf { ThemeSpec() }

/**
 * How solid the app's surfaces are (Settings → Appearance → Panel opacity), so an animated
 * background can show through. Fill only: text, icons and borders never fade. 1 = the normal look.
 */
data class SurfaceAlpha(val cards: Float = 1f, val bars: Float = 1f, val sheets: Float = 1f)

val LocalSurfaceAlpha = androidx.compose.runtime.compositionLocalOf { SurfaceAlpha() }

fun Long.c() = Color(this.toInt())

@Composable
fun SpeechKitTheme(spec: ThemeSpec, content: @Composable () -> Unit) {
    val base = if (spec.dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = spec.accent.c(),
        onPrimary = spec.onAccent.c(),
        primaryContainer = spec.accent.c().copy(alpha = 0.18f),
        onPrimaryContainer = spec.text.c(),
        secondary = spec.accent.c(),
        onSecondary = spec.onAccent.c(),
        secondaryContainer = spec.accent.c().copy(alpha = 0.22f),
        onSecondaryContainer = spec.text.c(),
        tertiary = spec.accent.c(),
        background = spec.background.c(),
        onBackground = spec.text.c(),
        surface = spec.background.c(),
        onSurface = spec.text.c(),
        surfaceVariant = spec.surface.c(),
        onSurfaceVariant = spec.textMuted.c(),
        surfaceContainerLowest = spec.background.c(),
        surfaceContainerLow = spec.surface.c(),
        surfaceContainer = spec.surface.c(),
        surfaceContainerHigh = spec.surface.c(),
        surfaceContainerHighest = spec.surface.c(),
        outline = spec.textMuted.c().copy(alpha = 0.6f),
        outlineVariant = spec.textMuted.c().copy(alpha = 0.25f),
    )
    val r = spec.cornerRadius.dp
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(r / 3),
        small = RoundedCornerShape(r / 2),
        medium = RoundedCornerShape(r),
        large = RoundedCornerShape(r * 1.25f),
        extraLarge = RoundedCornerShape(r * 1.5f),
    )
    val d = LocalDensity.current
    CompositionLocalProvider(
        LocalSpec provides spec,
        LocalDensity provides Density(d.density, d.fontScale * spec.fontScale),
    ) {
        MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
    }
}
