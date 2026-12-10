package com.kerneldroid.karchiver.presentation.components

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.layer.GraphicsLayer

/**
 * Layer recording the screen content that sits below modal sheets/dialogs
 * (everything in the hosting screen except the sheets themselves). Used to
 * produce a static blurred backdrop for bottom sheets — the sheet lives in a
 * separate dialog window, so Backdrop cannot blur through it.
 */
val LocalScreenCaptureLayer = staticCompositionLocalOf<GraphicsLayer?> { null }
