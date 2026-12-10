package com.kerneldroid.karchiver.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * Connected round icon button group (Material 3 Expressive style):
 * squared inner corners, fully round outer corners, 2.dp gaps.
 */
data class ExpressiveButtonGroupItem(
    val icon: ImageVector,
    val contentDescription: String,
    val onClick: () -> Unit,
    val tint: Color? = null,
    val containerColor: Color? = null,
    val enabled: Boolean = true
)

@Composable
fun ExpressiveButtonGroup(
    items: List<ExpressiveButtonGroupItem>,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    Row(
        modifier = modifier.height(40.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        items.forEachIndexed { index, item ->
            val first = index == 0
            val last = index == items.lastIndex
            val shape = RoundedCornerShape(
                topStart = if (first) 20.dp else 6.dp,
                bottomStart = if (first) 20.dp else 6.dp,
                topEnd = if (last) 20.dp else 6.dp,
                bottomEnd = if (last) 20.dp else 6.dp
            )
            Surface(
                modifier = Modifier.fillMaxHeight().width(44.dp),
                shape = shape,
                color = item.containerColor ?: MaterialTheme.colorScheme.surfaceContainerHighest
            ) {
                IconButton(onClick = item.onClick, enabled = item.enabled, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        item.icon,
                        item.contentDescription,
                        tint = when {
                            !item.enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            item.tint != null -> item.tint
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
