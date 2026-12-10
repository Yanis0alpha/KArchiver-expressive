package com.kerneldroid.karchiver.presentation.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * Snapshot of the screen content recorded via the provided [layer] (a
 * drawWithContent + record modifier on the screen), blurred with a pure-Kotlin
 * downsample + 3-pass box blur (no platform blur APIs). Used as a static frosted
 * background for dialog-window surfaces such as ModalBottomSheet, which
 * in-window blur (Backdrop) cannot see through.
 *
 * The layer must be passed explicitly: composition locals do not cross dialog
 * composition boundaries. The snapshot is captured once when the composable
 * enters composition. Returns null when [enabled] is false, when [layer] is
 * null, or if capture fails — callers should fall back to an opaque tint.
 */
@Composable
fun rememberBlurredScreenSnapshot(enabled: Boolean = true, layer: GraphicsLayer? = null): Bitmap? {
    var snapshot by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(Unit) {
        if (!enabled) return@LaunchedEffect
        val captured = layer ?: return@LaunchedEffect
        snapshot?.recycle()
        snapshot = runCatching {
            // toImageBitmap() returns a HARDWARE bitmap; getPixels() needs a software copy.
            blurBitmap(captured.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false))
        }.getOrNull()
    }
    DisposableEffect(Unit) {
        onDispose {
            snapshot?.recycle()
            snapshot = null
        }
    }
    return snapshot
}

private fun blurBitmap(src: Bitmap): Bitmap {
    // Keep real texture: downsample to ~3-4x only, boost saturation + contrast
    // around luma so blurred shapes survive, then a gaussian-ish box blur.
    // A light screen blurred to flat white reads as 'no blur' — punch it up.
    val targetMax = 220
    val scale = maxOf(1, maxOf(src.width, src.height) / targetMax)
    val w = maxOf(1, src.width / scale)
    val h = maxOf(1, src.height / scale)
    val small = Bitmap.createScaledBitmap(src, w, h, true)
    val work = IntArray(w * h)
    small.getPixels(work, 0, w, 0, 0, w, h)
    small.recycle()
    src.recycle()

    val saturation = 1.6f
    val contrast = 1.18f
    for (i in work.indices) {
        val c = work[i]
        val a = c and -0x1000000
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val nr = ((luma + (r - luma) * saturation - 128f) * contrast + 128f).toInt().coerceIn(0, 255)
        val ng = ((luma + (g - luma) * saturation - 128f) * contrast + 128f).toInt().coerceIn(0, 255)
        val nb = ((luma + (b - luma) * saturation - 128f) * contrast + 128f).toInt().coerceIn(0, 255)
        work[i] = a or (nr shl 16) or (ng shl 8) or nb
    }

    val tmp = IntArray(w * h)
    val radius = maxOf(6, w / 10)
    // Three box-blur passes ≈ gaussian blur.
    repeat(3) {
        boxBlurH(work, tmp, w, h, radius)
        boxBlurV(tmp, work, w, h, radius)
    }

    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(work, 0, w, 0, 0, w, h)
    return out
}

private fun boxBlurH(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
    val div = 2 * r + 1
    for (y in 0 until h) {
        val base = y * w
        var sa = 0
        var sr = 0
        var sg = 0
        var sb = 0
        for (x in -r..r) {
            val c = src[base + x.coerceIn(0, w - 1)]
            sa += (c ushr 24) and 0xFF
            sr += (c ushr 16) and 0xFF
            sg += (c ushr 8) and 0xFF
            sb += c and 0xFF
        }
        for (x in 0 until w) {
            dst[base + x] = (sa / div shl 24) or (sr / div shl 16) or (sg / div shl 8) or (sb / div)
            val addC = src[base + (x + r + 1).coerceIn(0, w - 1)]
            val subC = src[base + (x - r).coerceIn(0, w - 1)]
            sa += ((addC ushr 24) and 0xFF) - ((subC ushr 24) and 0xFF)
            sr += ((addC ushr 16) and 0xFF) - ((subC ushr 16) and 0xFF)
            sg += ((addC ushr 8) and 0xFF) - ((subC ushr 8) and 0xFF)
            sb += (addC and 0xFF) - (subC and 0xFF)
        }
    }
}

private fun boxBlurV(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
    val div = 2 * r + 1
    for (x in 0 until w) {
        var sa = 0
        var sr = 0
        var sg = 0
        var sb = 0
        for (y in -r..r) {
            val c = src[y.coerceIn(0, h - 1) * w + x]
            sa += (c ushr 24) and 0xFF
            sr += (c ushr 16) and 0xFF
            sg += (c ushr 8) and 0xFF
            sb += c and 0xFF
        }
        for (y in 0 until h) {
            dst[y * w + x] = (sa / div shl 24) or (sr / div shl 16) or (sg / div shl 8) or (sb / div)
            val addC = src[(y + r + 1).coerceIn(0, h - 1) * w + x]
            val subC = src[(y - r).coerceIn(0, h - 1) * w + x]
            sa += ((addC ushr 24) and 0xFF) - ((subC ushr 24) and 0xFF)
            sr += ((addC ushr 16) and 0xFF) - ((subC ushr 16) and 0xFF)
            sg += ((addC ushr 8) and 0xFF) - ((subC ushr 8) and 0xFF)
            sb += (addC and 0xFF) - (subC and 0xFF)
        }
    }
}

/**
 * Draws [snapshot] as a cover-fit, bottom-aligned background and overlays [tint],
 * then lays [content] on top. Falls back to just the tinted scrim when no
 * snapshot is available.
 */
@Composable
fun BlurredSheetBackground(
    snapshot: Bitmap?,
    tint: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bmp = snapshot ?: return@Canvas
            val dstW = size.width
            val dstH = size.height
            if (dstW <= 0f || dstH <= 0f) return@Canvas
            // Stretch the heavily-blurred thumbnail over the whole background:
            // uniform frosted look top to bottom, no seams against the handle strip.
            drawImage(
                image = bmp.asImageBitmap(),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(dstW.toInt(), dstH.toInt()),
                filterQuality = FilterQuality.High
            )
        }
        Box(modifier = Modifier.fillMaxSize().background(tint))
        content()
    }
}
