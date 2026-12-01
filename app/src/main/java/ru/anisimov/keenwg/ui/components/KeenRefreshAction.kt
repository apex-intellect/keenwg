package ru.anisimov.keenwg.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ru.anisimov.keenwg.ui.theme.KeenScale
import ru.anisimov.keenwg.ui.theme.KeenSize

/** Refresh feedback occupies the existing toolbar action, never a new content row. */
@Composable
internal fun KeenRefreshAction(onRefresh: () -> Unit, refreshing: Boolean, label: String, enabled: Boolean = true) {
    IconButton(onClick = onRefresh, enabled = enabled && !refreshing,
        modifier = Modifier.semantics { contentDescription = label }) {
        if (refreshing) CircularProgressIndicator(Modifier.size(KeenSize.icon), strokeWidth = KeenScale.dp2)
        else Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(KeenSize.icon))
    }
}
