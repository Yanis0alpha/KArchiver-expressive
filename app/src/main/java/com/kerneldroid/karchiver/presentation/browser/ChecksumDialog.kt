package com.kerneldroid.karchiver.presentation.browser

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kerneldroid.karchiver.R
import com.kerneldroid.karchiver.data.Checksum
import com.kerneldroid.karchiver.data.ChecksumResult
import java.io.File

/**
 * Shows MD5 / SHA-1 / SHA-256 of [file], computed in one streaming pass with a
 * progress bar. Values wrap after every 16 chars (zero-width spaces) so the
 * full hash stays visible; copy actions grab the raw digest.
 */
@Composable
fun ChecksumDialog(file: File, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var progress by remember { mutableFloatStateOf(0f) }
    var done by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ChecksumResult?>(null) }
    var copied by remember { mutableStateOf<String?>(null) }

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

    fun copy(label: String, hash: String) {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(label, hash))
        copied = label
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Fingerprint, null) },
        title = { Text(stringResource(R.string.action_checksum), maxLines = 1) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Spacer(Modifier.size(8.dp))
                when {
                    !done -> {
                        Text(
                            stringResource(R.string.checksum_computing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(8.dp))
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    }
                    failed || result == null -> {
                        Text(
                            stringResource(R.string.checksum_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    else -> {
                        HashRow("MD5", result!!.md5, copied) { copy("MD5", result!!.md5) }
                        HashRow("SHA-1", result!!.sha1, copied) { copy("SHA-1", result!!.sha1) }
                        HashRow("SHA-256", result!!.sha256, copied) { copy("SHA-256", result!!.sha256) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
private fun HashRow(label: String, hash: String, copied: String?, onCopy: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                if (copied == label) {
                    Icon(Icons.Filled.Check, stringResource(R.string.checksum_copy), modifier = Modifier.size(16.dp))
                } else {
                    Icon(Icons.Filled.ContentCopy, stringResource(R.string.checksum_copy), modifier = Modifier.size(16.dp))
                }
            }
        }
        Text(
            hash.chunked(16).joinToString("\u200B"),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
