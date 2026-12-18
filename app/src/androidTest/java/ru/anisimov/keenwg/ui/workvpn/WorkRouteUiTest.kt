package ru.anisimov.keenwg.ui.workvpn

import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ru.anisimov.keenwg.R
import ru.anisimov.keenwg.data.store.WorkLogin
import ru.anisimov.keenwg.ui.theme.KeenWgTheme

class WorkRouteUiTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val profile = WorkProfile("Office", "https://vpn.example.org",
        domains = listOf("*.example.org"), devices = listOf("10.0.0.2"))
    private val data = WorkState(managed = true, protocols = listOf("anyconnect"), profiles = listOf(profile),
        active = "Office", status = "connected", session = "one", route = "enabled")

    @Test fun lockedProfileExplainsDelegationWithoutGrantingAccess() {
        compose.setContent {
            KeenWgTheme(darkTheme = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) { PinnedSettings(data) }
            }
        }
        compose.onNodeWithText(profile.server).assertExists()
        compose.onNodeWithText("*.example.org").assertExists()
        compose.onNodeWithText(context.getString(R.string.work_transfer)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.oc_save)).assertDoesNotExist()
    }

    @Test fun editingWhileActiveRequiresDisconnectAndReviewBeforeGrant() {
        val state = mutableStateOf(data.copy(setup = SetupInfo("rev", "10.0.0.1", "", false, "")))
        val peer = WorkPeer("10.0.0.5", "Tablet", "public")
        val link = SetupInterface("Wireguard0", "10.0.0.1", listOf(peer))
        var saved: SetupRequest? = null
        compose.setContent {
            KeenWgTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SetupWizard(state.value, listOf(link), false) { _, setup -> saved = setup }
                }
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.work_rdp)).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.work_pc)).performScrollTo().performTextInput("pc")
        compose.onNodeWithText("pc.example.org:3389", substring = true).assertExists()
        compose.onNodeWithContentDescription("Tablet", substring = true).performScrollTo().performClick()
        val review = compose.onNodeWithText(context.getString(R.string.setup_review))
        review.performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { state.value = state.value.copy(active = "", status = "idle") }
        review.performScrollTo().performClick()
        compose.runOnIdle { assertEquals(null, saved) }
        compose.onNodeWithText(context.getString(R.string.oc_save)).performClick()
        compose.runOnIdle {
            assertEquals(mapOf(peer.address to peer.key), saved?.keys)
            assertEquals("pc.example.org", saved?.desktop)
        }
    }

    @Test fun reviewIndependentDomainsAndComputers() {
        val peer = WorkPeer("10.0.0.5", "Tablet", "public")
        val link = SetupInterface("Wireguard0", "10.0.0.1", listOf(peer))
        val info = SetupInfo("rev", link.dns, "", false, "", emptyList())
        val idle = data.copy(setup = info, active = "", status = "idle")
        var saved: Pair<WorkProfile, SetupRequest>? = null
        compose.setContent {
            KeenWgTheme(darkTheme = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SetupWizard(idle, listOf(link), false) { p, s -> saved = p to s }
                }
            }
        }
        fun click(label: Int) = compose.onNodeWithText(context.getString(label)).performScrollTo().performClick()
        click(R.string.work_add_zone)
        val zone = compose.onAllNodesWithText(context.getString(R.string.setup_domain))[1]
        zone.performScrollTo().performTextInput("example.org")
        compose.onNodeWithText(context.getString(R.string.work_duplicate)).assertExists()
        zone.performTextReplacement("second.org")
        compose.onNodeWithContentDescription(context.getString(R.string.work_rdp)).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.work_pc)).performScrollTo().performTextInput("pc.office.local")
        click(R.string.work_add_pc)
        compose.onAllNodesWithText(context.getString(R.string.work_pc))[1].performScrollTo().performTextInput("two.other.test")
        compose.onNodeWithContentDescription("Tablet", substring = true).performScrollTo().performClick()
        click(R.string.setup_review)
        compose.onNodeWithText(context.getString(R.string.oc_save)).performClick()
        compose.runOnIdle {
            assertEquals(listOf("*.example.org", "*.second.org"), saved?.first?.domains)
            assertEquals(listOf("pc.office.local", "two.other.test"), saved?.second?.desktops)
            assertEquals(null, saved?.second?.desktop)
        }
    }

    @Test fun rememberedLoginCanBeForgottenWithoutConnecting() {
        var forgotten = false
        compose.setContent {
            KeenWgTheme {
                Login(profile, { WorkLogin("test", "example-user", "dummy") }, { forgotten = true }, {}) {
                    _, _, _, _ -> error("Should not connect")
                }
            }
        }
        compose.onNodeWithText("example-user").assertExists()
        compose.onNodeWithText(context.getString(R.string.oc_forget)).performScrollTo().performClick()
        compose.onNodeWithText("example-user").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.oc_connect)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(context.getString(R.string.oc_remember)).assertIsOff()
        compose.runOnIdle { assertEquals(true, forgotten) }
    }

    @Test fun cookieModeNeverSubmitsSavedPassword() {
        compose.setContent {
            KeenWgTheme {
                Login(profile, { WorkLogin("test", "example-user", "dummy") }, {}, {}) {
                    _, _, _, _ -> error("Should not connect")
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.oc_use_cookie)).performScrollTo().performClick()
        compose.onNodeWithText("example-user").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.oc_connect)).assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.oc_forget)).assertDoesNotExist()
    }

    @Test fun changingRouteDoesNotDisconnectAndWaitsForConfirmation() {
        val busy = mutableStateOf(false)
        val state = mutableStateOf(data)
        val calls = mutableListOf<Boolean>()
        compose.setContent {
            KeenWgTheme {
                Status(state.value, busy.value, busy.value, { calls.add(it); busy.value = true }) {
                    error("Unexpected disconnect")
                }
            }
        }
        val toggle = compose.onNodeWithContentDescription(context.getString(R.string.oc_route))
        toggle.assertIsOn().performClick()
        toggle.assertIsOn().assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf(false), calls)
            busy.value = false
            state.value = data.copy(route = "paused")
        }
        toggle.assertIsOff().performClick()
        compose.runOnIdle {
            assertEquals(listOf(false, true), calls)
            state.value = data.copy(route = "unknown")
        }
        toggle.assertDoesNotExist()
    }

    @Test fun accessRequiresConfirmationAndTargetsOnePeer() {
        val phone = WorkPeer("10.0.0.3", "Phone", "public")
        val changes = mutableListOf<Pair<WorkPeer, Boolean>>()
        val access = WorkAccess("v1", profile.devices, true, "Wireguard0", emptyMap())
        compose.setContent {
            KeenWgTheme(darkTheme = true) {
                PeerAccess(data, access, WorkUi(data = data, peers = listOf(phone)), {}) { p, allow ->
                    changes.add(p to allow)
                }
            }
        }
        val add = compose.onNodeWithContentDescription("Phone 10.0.0.3")
        add.assertIsOff().performClick()
        compose.runOnIdle { assertEquals(0, changes.size) }
        compose.onNodeWithText(context.getString(R.string.common_cancel)).performClick()
        add.assertIsOff().performClick()
        compose.onNodeWithText(context.getString(R.string.oc_allow)).performClick()
        compose.runOnIdle { assertEquals(listOf(phone to true), changes) }
        compose.onNodeWithContentDescription("10.0.0.2", substring = true).assertIsOn().performClick()
        compose.onNodeWithText(context.getString(R.string.oc_remove)).performClick()
        compose.runOnIdle { assertEquals(WorkPeer("10.0.0.2") to false, changes.last()) }
    }
}
