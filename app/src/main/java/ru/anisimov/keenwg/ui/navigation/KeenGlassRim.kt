package ru.anisimov.keenwg.ui.navigation

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import ru.anisimov.keenwg.ui.theme.KeenGlass
import ru.anisimov.keenwg.ui.theme.KeenPalette

/** Shared glass lighting: highlights on the horizontal edges, quiet sides. */
internal fun Modifier.keenGlassRim(shape: Shape): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val rim = Brush.verticalGradient(
        0f to KeenPalette.paper.copy(alpha = KeenGlass.rimHighlight),
        .22f to Color.Transparent,
        .78f to Color.Transparent,
        1f to KeenPalette.paper.copy(alpha = KeenGlass.rimHighlight),
        startY = 0f, endY = size.height,
    )
    onDrawWithContent {
        drawContent()
        drawOutline(outline, rim, style = Stroke(KeenGlass.rimWidth.toPx()))
    }
}
