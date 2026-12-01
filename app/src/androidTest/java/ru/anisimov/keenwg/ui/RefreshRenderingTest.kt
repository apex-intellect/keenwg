package ru.anisimov.keenwg.ui

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import ru.anisimov.keenwg.data.ServiceLocator
import ru.anisimov.keenwg.data.catalog.*
import ru.anisimov.keenwg.data.network.*
import ru.anisimov.keenwg.data.store.ActiveRouterProfile
import ru.anisimov.keenwg.domain.model.*
import ru.anisimov.keenwg.ui.connections.*
import ru.anisimov.keenwg.ui.network.*
import ru.anisimov.keenwg.ui.overview.*
import ru.anisimov.keenwg.ui.theme.KeenWgTheme

/** Local fixtures only. No router, credentials, mutations or real network requests. */
class RefreshRenderingTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Before fun init() { ServiceLocator.init(context) }

    @Test fun overviewKeepsContentBoundsWhileRefreshing() {
        val state = mutableStateOf(OverviewState(loading = false, health = OverviewHealth.HEALTHY,
            selectedProfileName = "Render test router", activeXkeenNode = "Render test server"))
        compose.setContent { KeenWgTheme { OverviewScreen(state.value, {}, {}, {}, {}) } }
        val before = compose.onNodeWithText("Render test server").fetchSemanticsNode().boundsInRoot
        screenshot("overview-ready")
        compose.runOnIdle { state.value = state.value.copy(refreshing = true) }
        repeat(5) {
            compose.mainClock.advanceTimeBy(100)
            assertEquals(before, compose.onNodeWithText("Render test server").fetchSemanticsNode().boundsInRoot)
        }
        screenshot("overview-refreshing")
    }

    @Test fun runtimeRefreshKeepsCardAndSwitchBoundsForOwnerAndViewer() {
        val state = mutableStateOf(XkeenRuntimeUiState(running = true, canControl = true, loading = false))
        compose.setContent { KeenWgTheme { XkeenRuntimeCard(state.value, {}, {}) } }
        for (owner in listOf(true, false)) {
            compose.runOnIdle { state.value = state.value.copy(canControl = owner, loading = false) }
            val card = compose.onNodeWithTag("xkeen_runtime_card").fetchSemanticsNode().boundsInRoot
            val toggle = compose.onNodeWithTag("xkeen_runtime_switch").fetchSemanticsNode().boundsInRoot
            compose.runOnIdle { state.value = state.value.copy(loading = true) }
            assertEquals(card, compose.onNodeWithTag("xkeen_runtime_card").fetchSemanticsNode().boundsInRoot)
            assertEquals(toggle, compose.onNodeWithTag("xkeen_runtime_switch").fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithTag("xkeen_runtime_switch").assertIsNotEnabled().assertIsOn()
        }
        screenshot("runtime-refreshing")
    }

    @Test fun serverListDoesNotMoveOrDisappearDuringRefresh() {
        val gateway = RenderCatalog()
        lateinit var vm: ConnectionsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { vm = ConnectionsViewModel(flowOf(profile()), gateway, EmptyDrafts()) }
        compose.setContent { KeenWgTheme { ConnectionsScreen({}, vm) } }
        compose.waitUntil(10_000) { !vm.state.value.loading }
        val before = compose.onNodeWithText("Render test server").fetchSemanticsNode().boundsInRoot
        screenshot("servers-ready")
        val gate = CompletableDeferred<Unit>()
        compose.runOnIdle { gateway.gate = gate; vm.loadCatalog() }
        compose.waitUntil { vm.state.value.loading }
        assertTrue(vm.state.value.stale)
        assertFalse(vm.state.value.showStaleWarning)
        repeat(5) {
            compose.mainClock.advanceTimeBy(100)
            assertEquals(before, compose.onNodeWithText("Render test server").fetchSemanticsNode().boundsInRoot)
        }
        screenshot("servers-refreshing")
        compose.runOnIdle { gate.complete(Unit) }
        compose.waitUntil { !vm.state.value.loading }
        assertEquals(before, compose.onNodeWithText("Render test server").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun rulesListDoesNotMoveDuringRefresh() {
        var gate: CompletableDeferred<Unit>? = null
        val gateway = object : NetworkGateway {
            override suspend fun load(settings: ServerSettings): List<NetworkDevice> {
                gate?.await()
                return listOf(NetworkDevice("02:00:00:00:00:01", "Render test workstation", null,
                    "192.0.2.2", null, true, false, "Wi-Fi", null))
            }
            override suspend fun setStaticReservation(settings: ServerSettings, mac: String, ip: String) = error("No writes in render tests")
            override suspend fun removeStaticReservation(settings: ServerSettings, mac: String) = error("No writes in render tests")
        }
        lateinit var vm: NetworkViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { vm = NetworkViewModel(flowOf(ServerSettings()), gateway) }
        compose.setContent { KeenWgTheme { NetworkScreen(vm) } }
        compose.waitUntil(10_000) { !vm.state.value.loading }
        val before = compose.onNodeWithText("Render test workstation").fetchSemanticsNode().boundsInRoot
        screenshot("rules-ready")
        compose.runOnIdle { gate = CompletableDeferred(); vm.refresh() }
        compose.waitUntil { vm.state.value.refreshing }
        assertEquals(before, compose.onNodeWithText("Render test workstation").fetchSemanticsNode().boundsInRoot)
        screenshot("rules-refreshing")
        compose.runOnIdle { gate!!.complete(Unit) }
    }

    private fun screenshot(name: String) {
        val file = File(context.getExternalFilesDir(null), "render-qa/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun profile() = ActiveRouterProfile(RouterProfile(id = "render-test", displayName = "Render test",
        host = "192.0.2.1", rciPort = 80, interfaceId = "Wireguard0", serverPublicKey = "", endpoint = "",
        subnetBase = "10.8.0.", dns = "192.0.2.1", mtu = 1380, keepalive = 25,
        companionUrl = "https://render.example:18779", certificatePin = ""), RouterSecrets(companionToken = "local-fixture"))

    private class EmptyDrafts : ImportDraftGateway {
        override fun put(source: ByteArray) = error("No imports in render tests")
        override fun take(): ByteArray? = null
        override fun clear() = Unit
    }

    private class RenderCatalog : CatalogGateway {
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun snapshot(profile: RouterProfile, token: String): CatalogDocument {
            gate?.await()
            return CatalogDocument(1, 1u, listOf(CatalogGroup("primary", "Primary", 0)),
                listOf(CatalogSource("owned", "primary", CatalogSourceKind.SHARE_LINK, "Personal", "catalog", SourceStatus.READY, 1, warnings = emptyList(), foreign = false)),
                listOf(CatalogNode("owned-node", "owned", "primary", "Render test server", "NL", CatalogProtocol.VLESS,
                    "render.example", 443, active = true, testable = true, activatable = true, warnings = emptyList())))
        }
        override suspend fun createGroup(profile: RouterProfile, token: String, stateVersion: ULong, key: String, label: String): CatalogOperation = error("No writes")
        override suspend fun saveSource(profile: RouterProfile, token: String, stateVersion: ULong, key: String, draft: CatalogSourceDraft, source: ByteArray): CatalogOperation = error("No writes")
        override suspend fun deleteSource(profile: RouterProfile, token: String, stateVersion: ULong, key: String, sourceId: String): CatalogOperation = error("No writes")
        override suspend fun refreshSource(profile: RouterProfile, token: String, stateVersion: ULong, key: String, sourceId: String): CatalogOperation = error("No writes")
        override suspend fun testNode(profile: RouterProfile, token: String, stateVersion: ULong, key: String, nodeId: String): CatalogOperation = error("No writes")
        override suspend fun activateNode(profile: RouterProfile, token: String, stateVersion: ULong, key: String, nodeId: String): CatalogOperation = error("No writes")
    }
}
