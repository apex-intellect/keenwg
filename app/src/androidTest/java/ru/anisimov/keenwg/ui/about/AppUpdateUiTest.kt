package ru.anisimov.keenwg.ui.about

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ru.anisimov.keenwg.R
import ru.anisimov.keenwg.ui.theme.KeenWgTheme

class AppUpdateUiTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun failedCheckOffersManualDownloadAndRetry() {
        var calls = 0
        compose.setContent {
            KeenWgTheme(darkTheme = true) {
                AppUpdateAction {
                    if (++calls == 1) throw UpdateHttpError(403, true)
                    "2.10.0"
                }
            }
        }
        val check = compose.onNodeWithText(context.getString(R.string.update_check))
        check.assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, calls) }
        check.performClick()
        compose.onNodeWithText(context.getString(R.string.update_limited)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.update_manual)).assertHasClickAction().assertIsDisplayed()
        check.performClick()
        compose.onNodeWithText(context.getString(R.string.update_download, "2.10.0")).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.update_manual)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, calls) }
    }

    @Test fun latestShowsStatusNotAnInstallPrompt() {
        compose.setContent { KeenWgTheme(darkTheme = false) { AppUpdateAction { null } } }
        compose.onNodeWithText(context.getString(R.string.update_check)).performClick()
        compose.onNodeWithText(context.getString(R.string.update_latest)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.update_manual)).assertDoesNotExist()
    }
}
