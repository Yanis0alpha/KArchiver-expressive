@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.kerneldroid.karchiver.presentation.browser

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kerneldroid.karchiver.R
import com.kerneldroid.karchiver.data.ZipComment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Frosted sheet to read and edit the ZIP archive-global comment.
 * Same recipe as the other sheets: Kyant wallpaper frost, drag pill, 90% cap.
 * Empty text removes the comment. Not offered for signed containers.
 */
@Composable
fun ZipCommentSheet(
    file: File,
    onDismiss: () -> Unit,
    onSaved: (Result<Unit>) -> Unit,
    blurEnabled: Boolean = true,
    backdrop: Backdrop? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val frosted = blurEnabled && backdrop != null
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val barSurface = surface.copy(alpha = 0.48f)
    val handleDescription = stringResource(R.string.sheet_drag_handle)
    val maxSheet = (LocalConfiguration.current.screenHeightDp * 0.9f).dp

    var text by remember { mutableStateOf("") }
    val maxBytes = 65535
    val tooLong = text.toByteArray(Charsets.UTF_8).size > maxBytes

    LaunchedEffect(file) {
        val current = withContext(Dispatchers.IO) { ZipComment.read(file).getOrNull() }
        text = current ?: ""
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
                            Icons.Filled.Description, null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.action_comment),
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
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text(stringResource(R.string.comment_placeholder)) },
                    supportingText = {
                        if (tooLong) {
                            Text(stringResource(R.string.comment_too_long))
                        } else {
                            Text(stringResource(R.string.comment_hint))
                        }
                    },
                    isError = tooLong,
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                    Spacer(Modifier.weight(1f))
                    FilledButton(
                        onClick = {
                            scope.launch {
                                onSaved(ZipComment.write(file, text))
                            }
                        },
                        enabled = !tooLong
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}
