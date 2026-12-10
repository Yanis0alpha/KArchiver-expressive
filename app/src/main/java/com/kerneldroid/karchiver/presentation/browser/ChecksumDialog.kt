@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.kerneldroid.karchiver.presentation.browser

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kerneldroid.karchiver.R
import com.kerneldroid.karchiver.data.Checksum
import com.kerneldroid.karchiver.data.ChecksumResult
import com.kerneldroid.karchiver.presentation.components.menuWallpaperFrost
import com.kerneldroid.karchiver.presentation.components.menuWallpaperTint
import java.io.File

/**
 * Frosted checksum sheet — same Kyant wallpaper recipe as SortSheet:
 * translucent surface blurred over the recorded NavHost wallpaper, custom drag
 * pill inside the frost, 90% screen cap. Falls back to opaque when the user's
 * background-blur setting is off or no backdrop was recorded.
 *
 * Computes MD5 / SHA-1 / SHA-256 in one streaming pass; copy buttons grab the
 * raw digest.
 */
@Composable
fun ChecksumDialog(
    file: File,
    onDismiss: () -> Unit,
    blurEnabled: Boolean = true,
    backdrop: Backdrop? = null
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val frosted = blurEnabled && backdrop != null
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val barSurface = surface.copy(alpha = 0.48f)
    val handleDescription = stringResource(R.string.sheet_drag_handle)
    val maxSheet = (LocalConfiguration.current.screenHeightDp * 0.9f).dp

    var progress by remember { mutableFloatStateOf(0f) }
    var done by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ChecksumResult?>(null) }
    var copied by remember { mutableStateOf<String?>(null) }

    fun copy(label: String, hash: String) {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(label, hash))
        copied = label
    }

    LaunchedEffect(file) {
        progress = 0f
        done = false
        failed = false
        val r = runCatching {
            Checksum.compute(file) { read, total ->
                progress = if (total > 0) (read.toFloat() / total).coerceIn(0f, 1f) else 1f
            }
        }
        result = r.getOrNull()
        failed = r.isFailure
        done = true
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (frosted) Color.Transparent else surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        dragHandle = null
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheet)
                .then(
                    if (frosted && backdrop != null) {
                        Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { sheetShape },
                            shadow = null,
                            effects = {
                                vibrancy()
                                blur(18.dp.toPx())
                            },
                            onDrawSurface = {
                                drawRect(barSurface)
                            }
                        )
                    } else {
                        Modifier.background(surface)
                    }
                )
                .clip(sheetShape)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 32.dp, height = 4.dp)
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant,
                                RoundedCornerShape(2.dp)
                            )
                            .semantics { contentDescription = handleDescription }
                    )
                }
                // Header: fingerprint tile + title + the hashed file's name
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Fingerprint, null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.action_checksum),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1
                        )
                        Text(
                            file.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(modifier = Modifier.heightIn(min = 96.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        when {
                            !done -> {
                                Text(
                                    stringResource(R.string.checksum_computing),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.size(10.dp))
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            failed || result == null -> {
                                Text(
                                    stringResource(R.string.checksum_failed),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            else -> {
                                val r = result!!
                                HashRow("MD5", r.md5, copied) { copy("MD5", r.md5) }
                                Spacer(Modifier.size(8.dp))
                                HashRow("SHA-1", r.sha1, copied) { copy("SHA-1", r.sha1) }
                                Spacer(Modifier.size(8.dp))
                                HashRow("SHA-256", r.sha256, copied) { copy("SHA-256", r.sha256) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HashRow(label: String, hash: String, copied: String?, onCopy: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .menuWallpaperFrost(shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.menuWallpaperTint(0.55f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    hash.chunked(16).joinToString("\u200B"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(onClick = onCopy, modifier = Modifier.size(36.dp)) {
                if (copied == label) {
                    Icon(Icons.Filled.Check, stringResource(R.string.checksum_copy), modifier = Modifier.size(18.dp))
                } else {
                    Icon(Icons.Filled.ContentCopy, stringResource(R.string.checksum_copy), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
