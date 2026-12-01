package ru.anisimov.keenwg.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import ru.anisimov.keenwg.ui.navigation.KeenBackdrop
import ru.anisimov.keenwg.ui.navigation.keenBackdropEffect
import ru.anisimov.keenwg.ui.navigation.keenGlassRim
import ru.anisimov.keenwg.ui.theme.*

/** The content layer must exclude this control to avoid sampling its own reflection. */
@Composable
internal fun KeenGlassButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backdrop: KeenBackdrop? = null,
) {
    val layer = rememberGraphicsLayer()
    val shape = ContinuousShape(KeenRadius.navigation)
    val tint = MaterialTheme.colorScheme.surface
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = KeenSize.navigationItem)
            .shadow(KeenGlass.shadow, shape, clip = false).clip(shape)
            .then(if (backdrop != null) Modifier.keenBackdropEffect(backdrop, layer, tint) else Modifier)
            .keenGlassRim(shape)
            .semantics { role = Role.Button },
        shape = shape,
        color = if (backdrop != null) Color.Transparent else tint.copy(alpha = KeenGlass.fallbackTint),
        contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else KeenGlass.disabledContent),
    ) {
        Row(
            Modifier.padding(horizontal = KeenSpacing.screen, vertical = KeenSpacing.group),
            horizontalArrangement = Arrangement.spacedBy(KeenSpacing.inline),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(KeenSize.icon))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}
