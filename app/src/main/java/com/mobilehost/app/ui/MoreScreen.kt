package com.mobilehost.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.mobilehost.app.ui.components.MHListRow
import com.mobilehost.app.ui.components.ScreenTopBar

/** "More" tab: every manager screen, one tap away. All entries are real screens. */
@Composable
fun MoreScreen(items: List<MoreItem>, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("More")
        LazyColumn {
            items(items) { item ->
                MHListRow(
                    title = item.label,
                    icon = item.icon,
                    onClick = { onOpen(item.route) },
                    trailing = {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
        }
    }
}
