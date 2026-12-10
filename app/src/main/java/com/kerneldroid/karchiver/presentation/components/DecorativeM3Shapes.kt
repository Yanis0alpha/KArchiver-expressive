package com.kerneldroid.karchiver.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import kotlin.random.Random

/**
 * Decorative wallpaper of random Material 3 Expressive shapes,
 * drawn sharp and opaque from the dynamic color scheme. The file list
 * above it is translucent and blurred (Kyant backdrop) - the wallpaper
 * itself is never blurred.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val wallpaperShapes: List<RoundedPolygon> = listOf(
    MaterialShapes.Arch,
    MaterialShapes.Fan,
    MaterialShapes.SemiCircle,
    MaterialShapes.Oval,
    MaterialShapes.Pill,
    MaterialShapes.Gem,
    MaterialShapes.Sunny,
    MaterialShapes.VerySunny,
    MaterialShapes.Cookie4Sided,
    MaterialShapes.Cookie6Sided,
    MaterialShapes.Cookie7Sided,
    MaterialShapes.Cookie9Sided,
    MaterialShapes.Ghostish,
    MaterialShapes.Clover4Leaf,
    MaterialShapes.Clover8Leaf,
    MaterialShapes.Burst,
    MaterialShapes.SoftBurst,
    MaterialShapes.SoftBoom,
    MaterialShapes.Flower,
    MaterialShapes.Puffy,
    MaterialShapes.PuffyDiamond,
    MaterialShapes.Bun,
    MaterialShapes.Heart
)

private data class ShapeSpec(
    /** index into [wallpaperShapes] */
    val shapeIndex: Int,
    /** center, fractions of canvas width/height */
    val cx: Float,
    val cy: Float,
    /** size in dp */
    val size: Float,
    val rotation: Float,
    /** index into the themed palette */
    val colorSlot: Int,
    val alpha: Float
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DecorativeM3Shapes(modifier: Modifier = Modifier) {
    // Deterministic pseudo-random scatter: fixed seed, tasteful distribution.
    val specs = remember {
        val rnd = Random(0x4D33)
        List(18) {
            ShapeSpec(
                shapeIndex = rnd.nextInt(wallpaperShapes.size),
                cx = 0.04f + rnd.nextFloat() * 0.92f,
                cy = 0.03f + rnd.nextFloat() * 0.94f,
                size = 88f + rnd.nextFloat() * 150f,
                rotation = rnd.nextFloat() * 360f,
                colorSlot = rnd.nextInt(6),
                alpha = 0.85f + rnd.nextFloat() * 0.15f
            )
        }
    }
    val scheme = MaterialTheme.colorScheme
    val palette = remember(scheme) {
        listOf(
            scheme.primaryContainer,
            scheme.secondaryContainer,
            scheme.tertiaryContainer,
            scheme.primary,
            scheme.secondary,
            scheme.tertiary
        )
    }
    BoxWithConstraints(modifier = modifier.background(scheme.surface)) {
        specs.forEach { spec ->
            val sizeDp = spec.size.dp
            val widthDp = maxWidth.value
            val heightDp = maxHeight.value
            val half = spec.size / 2f
            Box(
                modifier = Modifier
                    .offset(
                        x = (spec.cx * widthDp - half).dp,
                        y = (spec.cy * heightDp - half).dp
                    )
                    .requiredSize(sizeDp)
                    .rotate(spec.rotation)
                    .clip(wallpaperShapes[spec.shapeIndex].toShape())
                    .background(palette[spec.colorSlot].copy(alpha = spec.alpha))
            )
        }
    }
}
