package ru.anisimov.keenwg.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.anisimov.keenwg.ui.components.KeenGlassButton
import ru.anisimov.keenwg.ui.navigation.KeenBackdrop
import ru.anisimov.keenwg.ui.navigation.keenBackdropSource
import ru.anisimov.keenwg.ui.theme.KeenWgTheme

class GlassButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test fun buttonBlursOnlyTheBackdropAndTracksItsChangesInBothThemes() {
        val dark = mutableStateOf(false)
        val striped = mutableStateOf(true)
        val blue = mutableStateOf(false)
        compose.setContent {
            KeenWgTheme(darkTheme = dark.value) {
                val source = rememberGraphicsLayer()
                val backdrop = remember(source) { KeenBackdrop(source) }
                Box(Modifier.fillMaxSize()) {
                    Canvas(Modifier.fillMaxSize().keenBackdropSource(backdrop)) {
                        if (striped.value) for (x in 0 until size.width.toInt() step 4) {
                            drawRect(if ((x / 4) % 2 == 0) Color.Black else Color.White,
                                Offset(x.toFloat(), 0f), Size(4f, size.height))
                        } else drawRect(if (blue.value) Color.Blue else Color.Red)
                    }
                    KeenGlassButton("Добавить устройство", {},
                        Modifier.align(Alignment.Center).padding(20.dp).testTag("glass-button"),
                        backdrop = backdrop)
                }
            }
        }
        for (isDark in listOf(false, true)) {
            compose.runOnIdle { dark.value = isDark; striped.value = true }
            val pixels = compose.onNodeWithTag("glass-button").captureToImage().toPixelMap()
            val center = pixels.width / 2
            val samples = (center - 20..center + 20).map { pixels[it, 7].red }
            assertTrue("Backdrop stripes must be blurred", samples.max() - samples.min() < .08f)
            compose.runOnIdle { striped.value = false; blue.value = false }
            val red = compose.onNodeWithTag("glass-button").captureToImage().toPixelMap()[center, 7]
            compose.runOnIdle { blue.value = true }
            val updated = compose.onNodeWithTag("glass-button").captureToImage().toPixelMap()[center, 7]
            assertTrue(red.red - red.blue > .15f)
            assertTrue(updated.blue - updated.red > .15f)
            compose.onNodeWithText("Добавить устройство").assertIsDisplayed()
            val file = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),
                "render-qa/glass-button-${if (isDark) "dark" else "light"}.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { compose.onNodeWithTag("glass-button").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun disabledButtonDoesNotDispatchClicksAndKeepsItsBounds() {
        val enabled = mutableStateOf(true)
        var clicks = 0
        compose.setContent { KeenWgTheme { KeenGlassButton("Add device", { clicks++ }, Modifier.testTag("add"), enabled.value) } }
        val bounds = compose.onNodeWithTag("add").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("add").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, clicks); enabled.value = false }
        compose.onNodeWithTag("add").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
        assertEquals(bounds, compose.onNodeWithTag("add").fetchSemanticsNode().boundsInRoot)
    }
}
