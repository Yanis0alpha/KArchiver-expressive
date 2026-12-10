package com.kerneldroid.karchiver.presentation.components

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * Captures the current contents of the activity window and blurs it. Used as a
 * static frosted background for dialog-window surfaces (e.g. ModalBottomSheet),
 * where in-window blur (Backdrop / RenderEffect on a recorded layer) cannot see
 * what is behind the sheet.
 *
 * The snapshot is static: it does not update while the underlying content
 * changes. Returns null until the capture (and blur) completes, or if the
 * device does not support the required APIs.
 */
@Composable
fun rememberBlurredScreenSnapshot(blurRadiusPx: Float = 30f): Bitmap? {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf<Bitmap?>(null) }

    DisposableEffect(Unit) {
        var disposed = false
        val activity = context as? Activity
        val decorView = activity?.window?.decorView
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            decorView != null &&
            decorView.width > 0 &&
            decorView.height > 0
        ) {
            val raw = Bitmap.createBitmap(decorView.width, decorView.height, Bitmap.Config.ARGB_8888)
            val handler = Handler(Looper.getMainLooper())
            PixelCopy.request(activity.window, raw, { result ->
                if (result == PixelCopy.SUCCESS && !disposed) {
                    val blurred = runCatching { blurBitmap(raw, blurRadiusPx) }.getOrNull()
                    raw.recycle()
                    if (!disposed) {
                        snapshot = blurred
                    } else {
                        blurred?.recycle()
                    }
                } else {
                    raw.recycle()
                }
            }, handler)
        }
        onDispose {
            disposed = true
            snapshot?.recycle()
            snapshot = null
        }
    }
    return snapshot
}

private fun blurBitmap(src: Bitmap, radius: Float): Bitmap {
    val node = RenderNode("sheet-static-blur")
    node.setPosition(0, 0, src.width, src.height)
    node.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
    val recording = node.beginRecording()
    recording.drawBitmap(src, 0f, 0f, null)
    node.endRecording()
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    AndroidCanvas(out).drawRenderNode(node)
    return out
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
        Canvas(modifier = Modifier.matchParentSize()) {
            val bmp = snapshot ?: return@Canvas
            val dstW = size.width
            val dstH = size.height
            if (dstW <= 0f || dstH <= 0f) return@Canvas
            val srcW = bmp.width.toFloat()
            val srcH = bmp.height.toFloat()
            val scale = maxOf(dstW / srcW, dstH / srcH)
            val cropW = (dstW / scale).toInt().coerceIn(1, bmp.width)
            val cropH = (dstH / scale).toInt().coerceIn(1, bmp.height)
            val srcX = ((bmp.width - cropW) / 2).coerceAtLeast(0)
            // Bottom-align: the sheet sits at the bottom of the screen.
            val srcY = (bmp.height - cropH).coerceAtLeast(0)
            drawImage(
                image = bmp.asImageBitmap(),
                srcOffset = IntOffset(srcX, srcY),
                srcSize = IntSize(cropW, cropH),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(dstW.toInt(), dstH.toInt()),
                filterQuality = FilterQuality.Bilinear
            )
        }
        Box(modifier = Modifier.matchParentSize().background(tint))
        content()
    }
}
