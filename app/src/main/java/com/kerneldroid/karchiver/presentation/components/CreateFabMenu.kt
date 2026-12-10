@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)

package com.kerneldroid.karchiver.presentation.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kerneldroid.karchiver.R

enum class CreateKind { FOLDER, FILE }

@Composable
fun CreateFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onCreateFolder: () -> Unit,
    onCreateFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Translucent + frosted like every other menu: the container draws a tinted roundRect
    // over the shared wallpaper blur. The FAB morphs 16dp corners -> stadium on toggle,
    // so the frost shape interpolates the same radius instead of staying a static shape.
    val density = LocalDensity.current
    val motionScheme = MaterialTheme.motionScheme
    val cornerProgress = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = motionScheme.fastSpatialSpec(),
        label = "fabCornerProgress"
    )
    val frostShape = remember {
        GenericShape { size, _ ->
            val resting = with(density) { 16.dp.toPx() }
            val radius = resting + (size.minDimension / 2f - resting) * cornerProgress.value
            addRoundRect(RoundRect(size.toRect(), CornerRadius(radius)))
        }
    }
    val restingColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val activeColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    FloatingActionButtonMenu(
        expanded = expanded,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = onExpandedChange,
                containerColor = { progress -> lerp(restingColor, activeColor, progress) },
                modifier = Modifier.menuWallpaperFrost(frostShape)
            ) {
                val rotation by animateFloatAsState(
                    targetValue = if (expanded) 45f else 0f,
                    animationSpec = motionScheme.fastSpatialSpec(),
                    label = "fabRotation"
                )
                Icon(Icons.Filled.Add, stringResource(R.string.browser_create), Modifier.rotate(rotation))
            }
        }
    ) {
        val itemColor = MaterialTheme.colorScheme.primaryContainer.menuWallpaperTint(0.55f)
        FloatingActionButtonMenuItem(
            onClick = { onExpandedChange(false); onCreateFolder() },
            icon = { Icon(Icons.Filled.CreateNewFolder, null) },
            text = { Text(stringResource(R.string.browser_new_folder)) },
            containerColor = itemColor,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.menuWallpaperFrost(RoundedCornerShape(percent = 50))
        )
        FloatingActionButtonMenuItem(
            onClick = { onExpandedChange(false); onCreateFile() },
            icon = { Icon(Icons.AutoMirrored.Filled.NoteAdd, null) },
            text = { Text(stringResource(R.string.browser_new_file)) },
            containerColor = itemColor,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.menuWallpaperFrost(RoundedCornerShape(percent = 50))
        )
    }
}

@Composable
fun CreateNameDialog(
    kind: CreateKind,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val defaultFolderName = stringResource(R.string.browser_new_folder)
    val defaultFileName = stringResource(R.string.browser_new_file_name)
    var name by rememberSaveable(kind) {
        mutableStateOf(if (kind == CreateKind.FOLDER) defaultFolderName else defaultFileName)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                if (kind == CreateKind.FOLDER) Icons.Filled.CreateNewFolder else Icons.AutoMirrored.Filled.NoteAdd,
                null
            )
        },
        title = {
            Text(
                stringResource(
                    if (kind == CreateKind.FOLDER) R.string.browser_new_folder else R.string.browser_new_file
                )
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.word_name)) },
                singleLine = true
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(name) }) {
                Text(stringResource(R.string.browser_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}