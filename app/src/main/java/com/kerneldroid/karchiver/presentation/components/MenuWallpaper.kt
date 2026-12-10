package com.kerneldroid.karchiver.presentation.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy

/**
 * Shared recorded wallpaper (decorative M3 Expressive shapes) for the current screen,
 * recorded by [RoundedTopScaffold]. null when the 'Background blur' setting is off -
 * every consumer then falls back to opaque surfaces.
 */
val LocalMenuWallpaperBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** True when the 'Background blur' setting is enabled. */
val LocalMenuBlurEnabled = staticCompositionLocalOf { true }

/**
 * Frosted background clipped to [shape]: blurs the shared wallpaper behind it with the
 * same Kyant engine as the floating bar and the sort sheet. No-op when blur is disabled.
 */
@Composable
fun Modifier.menuWallpaperFrost(shape: Shape): Modifier {
    val backdrop = LocalMenuWallpaperBackdrop.current ?: return this
    return this
        .then(
            Modifier.drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                shadow = null,
                effects = {
                    vibrancy()
                    blur(18.dp.toPx())
                },
                onDrawSurface = {}
            )
        )
        .clip(shape)
}

/** Translucent container when the wallpaper is active, opaque otherwise. */
@Composable
fun Color.menuWallpaperTint(alpha: Float = 0.55f): Color =
    if (LocalMenuWallpaperBackdrop.current != null) copy(alpha = alpha) else this
