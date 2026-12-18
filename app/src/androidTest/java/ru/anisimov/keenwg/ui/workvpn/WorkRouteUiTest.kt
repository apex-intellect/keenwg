package ru.anisimov.keenwg.ui.workvpn

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ru.anisimov.keenwg.R
import ru.anisimov.keenwg.ui.theme.KeenWgTheme

class WorkRouteUiTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val profile = WorkProfile("Office", "https://vpn.example.org",
        domains = listOf("*.example.org"), devices = listOf("10.0.0.2"))
    private val data = WorkState(managed = true, protocols = listOf("anyconnect"), profiles = listOf(profile),
        active = "Office", status = "connected", session = "one", route = "enabled")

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
