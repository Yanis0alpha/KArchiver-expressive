package com.kerneldroid.karchiver.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.material3.MaterialTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Decorative background full of random Material 3 Expressive-style shapes
 * (flowers, scallops, stars, pills, arches, drops) colored from the dynamic
 * color scheme. Deterministic layout so the wallpaper is stable across
 * recompositions, while still looking organic.
 */
private enum class ShapeKind { FLOWER6, SCALLOP4, SCALLOP8, STAR5, PILL, ARCH, DROP }

private data class ShapeSpec(
    val kind: ShapeKind,
    /** center, fractions of canvas width/height */
    val cx: Float,
    val cy: Float,
    /** radius, fraction of the smaller canvas dimension */
    val radius: Float,
    val rotation: Float,
    /** index into the themed palette */
    val colorSlot: Int,
    val alpha: Float
)

private fun flowerPath(cx: Float, cy: Float, r: Float, lobes: Int, amplitude: Float, rotationDeg: Float): Path {
    val path = Path()
    val steps = 96
    val rot = Math.toRadians(rotationDeg.toDouble())
    for (i in 0..steps) {
        val t = i.toDouble() / steps * 2.0 * PI
        val rr = (r * (1.0 - amplitude + amplitude * cos(lobes * t))).toFloat()
        val x = (cx + rr * cos(t + rot)).toFloat()
        val y = (cy + rr * sin(t + rot)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

private fun starPath(cx: Float, cy: Float, r: Float, points: Int, rotationDeg: Float): Path {
    val path = Path()
    val rot = Math.toRadians(rotationDeg.toDouble()) - PI / 2
    val inner = r * 0.56f
    val steps = points * 2
    for (i in 0..steps) {
        val t = i.toDouble() / steps * 2.0 * PI + rot
        val rr = if (i % 2 == 0) r else inner
        val x = (cx + rr * cos(t)).toFloat()
        val y = (cy + rr * sin(t)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

@Composable
fun DecorativeM3Shapes(modifier: Modifier = Modifier) {
    // Deterministic "random" layout: fixed seed, tasteful scatter.
    val specs = remember {
        val rnd = Random(0x4D33)
        List(15) {
            ShapeSpec(
                kind = ShapeKind.entries[rnd.nextInt(ShapeKind.entries.size)],
                cx = 0.06f + rnd.nextFloat() * 0.88f,
                cy = 0.04f + rnd.nextFloat() * 0.92f,
                radius = 0.14f + rnd.nextFloat() * 0.26f,
                rotation = rnd.nextFloat() * 360f,
                colorSlot = rnd.nextInt(6),
                alpha = 0.75f + rnd.nextFloat() * 0.25f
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
    Canvas(modifier = modifier.background(scheme.surface)) {
        val minDim = min(size.width, size.height)
        specs.forEach { spec ->
            val cx = spec.cx * size.width
            val cy = spec.cy * size.height
            val r = spec.radius * minDim
            val color = palette[spec.colorSlot].copy(alpha = spec.alpha)
            when (spec.kind) {
                ShapeKind.FLOWER6 -> drawPath(
                    flowerPath(cx, cy, r, lobes = 6, amplitude = 0.38f, rotationDeg = spec.rotation),
                    color
                )
                ShapeKind.SCALLOP4 -> drawPath(
                    flowerPath(cx, cy, r, lobes = 4, amplitude = 0.52f, rotationDeg = spec.rotation),
                    color
                )
                ShapeKind.SCALLOP8 -> drawPath(
                    flowerPath(cx, cy, r, lobes = 8, amplitude = 0.30f, rotationDeg = spec.rotation),
                    color
                )
                ShapeKind.STAR5 -> drawPath(
                    starPath(cx, cy, r, points = 5, rotationDeg = spec.rotation),
                    color
                )
                ShapeKind.PILL -> rotate(spec.rotation, Offset(cx, cy)) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(cx - r, cy - r * 0.42f),
                        size = Size(r * 2f, r * 0.84f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(r * 0.42f, r * 0.42f)
                    )
                }
                ShapeKind.ARCH -> rotate(spec.rotation, Offset(cx, cy)) {
                    drawArc(
                        color = color,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - r, cy - r * 0.55f),
                        size = Size(r * 2f, r * 1.5f),
                        style = Stroke(width = r * 0.38f)
                    )
                }
                ShapeKind.DROP -> rotate(spec.rotation, Offset(cx, cy)) {
                    val path = Path().apply {
                        moveTo(cx, cy - r)
                        cubicTo(cx + r, cy + r * 0.1f, cx + r * 0.72f, cy + r, cx, cy + r)
                        cubicTo(cx - r * 0.72f, cy + r, cx - r, cy + r * 0.1f, cx, cy - r)
                        close()
                    }
                    drawPath(path, color)
                }
            }
        }
    }
}
