package ru.anisimov.keenwg.ui.overview

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.anisimov.keenwg.data.capability.CapabilityRegistry
import ru.anisimov.keenwg.data.companion.Capability
import ru.anisimov.keenwg.data.companion.CapabilityAccess
import ru.anisimov.keenwg.data.companion.CapabilityDocument
import ru.anisimov.keenwg.data.companion.CompanionClient
import ru.anisimov.keenwg.data.companion.RouterControlHealth
import ru.anisimov.keenwg.data.companion.PairedDevice
import ru.anisimov.keenwg.data.companion.PairingCredential
import ru.anisimov.keenwg.data.store.ActiveRouterProfile
import ru.anisimov.keenwg.domain.model.RouterProfile
import ru.anisimov.keenwg.domain.model.RouterProfilesState
import ru.anisimov.keenwg.domain.model.RouterSecrets
import ru.anisimov.keenwg.ui.navigation.TopLevelDestination

@OptIn(ExperimentalCoroutinesApi::class)
class OverviewViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setup() = Dispatchers.setMain(dispatcher)
    @After fun teardown() = Dispatchers.resetMain()

    @Test fun `returning network cancels older overview read and clears its loading state`() = runTest(dispatcher) {
        val profile = profile(companionUrl = "https://router:18779", pin = PIN)
        val companion = QueueCompanion(ArrayDeque()).apply { gate = CompletableDeferred() }
        val harness = harness(
            RouterProfilesState.Ready(listOf(profile), profile.id),
            active(profile, companionToken = "device-token"), companion,
        )
        runCurrent()
        companion.gate = null
        harness.vm.refresh()
        advanceUntilIdle()
        assertEquals(OverviewHealth.HEALTHY, harness.vm.state.value.health)
        assertFalse(harness.vm.state.value.loading)
        assertNull(harness.vm.state.value.messageResource)
    }

    @Test fun `background refresh preserves node capabilities and health until the response`() = runTest(dispatcher) {
        val profile = profile(companionUrl = "https://router:18779", pin = PIN)
        val companion = QueueCompanion(ArrayDeque(listOf(
            CapabilityDocument(capabilities = listOf(capability("connections.xkeen"))),
            CapabilityDocument(capabilities = listOf(capability("connections.xkeen"))),
        )))
        val harness = harness(RouterProfilesState.Ready(listOf(profile), profile.id),
            active(profile, companionToken = "device-token"), companion, xkeenNode = { "Personal gRPC" })
        advanceUntilIdle()
        val before = harness.vm.state.value
        companion.gate = CompletableDeferred()
        harness.vm.refresh()
        runCurrent()
        val during = harness.vm.state.value
        assertTrue(during.refreshing)
        assertFalse(during.loading)
        assertEquals(before.activeXkeenNode, during.activeXkeenNode)
        assertEquals(before.capabilities, during.capabilities)
        assertEquals(before.destinations, during.destinations)
        assertEquals(before.health, during.health)
        companion.gate!!.complete(Unit)
        advanceUntilIdle()
        assertFalse(harness.vm.state.value.refreshing)
        assertEquals(before, harness.vm.state.value)
    }

    @Test fun `working companion with unavailable router control is degraded not healthy`() = runTest(dispatcher) {
        val profile = profile(companionUrl = "https://router:18779", pin = PIN)
        val companion = QueueCompanion(ArrayDeque()).apply {
            control = RouterControlHealth(1, "unavailable", 100, 130)
        }
        val harness = harness(
            RouterProfilesState.Ready(listOf(profile), profile.id),
            active(profile, companionToken = "device-token"), companion,
        )
        advanceUntilIdle()
        assertEquals(OverviewHealth.DEGRADED, harness.vm.state.value.health)
        assertEquals(ru.anisimov.keenwg.R.string.overview_router_control_unavailable, harness.vm.state.value.messageResource)
    }

    @Test fun `passive control freshness does not limit a working connection on startup or refresh`() = runTest(dispatcher) {
        for (status in listOf("unknown", "stale", "ok")) {
            val profile = profile(companionUrl = "https://router:18779", pin = PIN)
            val companion = QueueCompanion(ArrayDeque()).apply {
                control = RouterControlHealth(1, status, if (status == "unknown") 0 else 100, 0)
            }
            val harness = harness(
                RouterProfilesState.Ready(listOf(profile), profile.id),
                active(profile, companionToken = "device-token"), companion,
            )
            advanceUntilIdle()
            repeat(2) {
                assertEquals(status, OverviewHealth.HEALTHY, harness.vm.state.value.health)
                assertNull(status, harness.vm.state.value.messageResource)
                harness.vm.refresh().join()
            }
        }
    }

    @Test fun `router control warning clears after a confirmed recovery even when check is stale`() = runTest(dispatcher) {
        val profile = profile(companionUrl = "https://router:18779", pin = PIN)
        val companion = QueueCompanion(ArrayDeque()).apply {
            control = RouterControlHealth(1, "unavailable", 100, 130)
        }
        val harness = harness(
            RouterProfilesState.Ready(listOf(profile), profile.id),
            active(profile, companionToken = "device-token"), companion,
        )
        advanceUntilIdle()
        assertEquals(OverviewHealth.DEGRADED, harness.vm.state.value.health)
        companion.control = RouterControlHealth(1, "stale", 200, 0)
        harness.vm.refresh().join()
        assertEquals(OverviewHealth.HEALTHY, harness.vm.state.value.health)
        assertNull(harness.vm.state.value.messageResource)
    }

    @Test fun `xkeen read failure reports missing status not a failed connection`() = runTest(dispatcher) {
        val profile = profile(companionUrl = "https://router:18779", pin = PIN)
        val harness = harness(
            RouterProfilesState.Ready(listOf(profile), profile.id),
            active(profile, companionToken = "device-token"),
            xkeenNode = { error("untrusted response detail") },
        )
        advanceUntilIdle()
        assertEquals(OverviewHealth.HEALTHY, harness.vm.state.value.health)
        assertEquals(ru.anisimov.keenwg.R.string.overview_message_xkeen_unavailable, harness.vm.state.value.messageResource)
        assertNull(harness.vm.state.value.activeXkeenNode)
    }

    @Test fun `single profile hides selector and exposes only configured direct modules`() = runTest(dispatcher) {
        val profile = profile(host = "192.168.1.1", wireGuardConfigured = true)
        val harness = harness(
            RouterProfilesState.Ready(listOf(profile), profile.id),
            active(profile, rciConfigured = true),
        )

        advanceUntilIdle()

        assertFalse(harness.vm.state.value.showProfileSelector)
        assertEquals("Home", harness.vm.state.value.selectedProfileName)
        assertTrue(harness.vm.state.value.destinations.contains(TopLevelDestination.ACCESS))
        assertFalse(harness.vm.state.value.destinations.contains(TopLevelDestination.CONNECTIONS))
    }

    @Test fun `fresh profile does not expose optional direct modules from defaults`() = runTest(dispatcher) {
        val profile = profile(host = "192.168.1.1")
        val harness = harness(RouterProfilesState.Ready(listOf(profile), profile.id), active(profile))

        advanceUntilIdle()

        assertEquals(
            listOf(TopLevelDestination.OVERVIEW, TopLevelDestination.SYSTEM),
            harness.vm.state.value.destinations,
        )
    }

    @Test fun `multiple profiles show selector and selection delegates to profile store`() = runTest(dispatcher) {
        val home = profile(id = "home")
        val office = profile(id = "office")
        var selected: String? = null
        val harness = harness(
            RouterProfilesState.Ready(listOf(home, office), home.id),
            active(home),
            onSelect = { selected = it },
        )

        advanceUntilIdle()
        harness.vm.selectProfile("office").join()

        assertTrue(harness.vm.state.value.showProfileSelector)
        assertEquals("office", selected)
    }

    @Test fun `locked store gates mutations and optional destinations`() = runTest(dispatcher) {
        val harness = harness(RouterProfilesState.Locked("profile_store_locked"), null)

        advanceUntilIdle()

        val state = harness.vm.state.value
        assertFalse(state.mutationsEnabled)
        assertEquals(listOf(TopLevelDestination.OVERVIEW, TopLevelDestination.SYSTEM), state.destinations)
        assertEquals(OverviewHealth.LOCKED, state.health)
    }

    @Test fun `capability refresh preserves independent modules and sanitizes health failure`() = runTest(dispatcher) {
        val profile = profile(companionUrl = "https://router:18779", pin = PIN)
        val companion = QueueCompanion(
            ArrayDeque(listOf(
                CapabilityDocument(capabilities = listOf(capability("connections.xkeen"))),
                IllegalStateException("device-token secret detail"),
            )),
        )
        val harness = harness(
            RouterProfilesState.Ready(listOf(profile), profile.id),
            active(profile, companionToken = "device-token"),
            companion = companion,
        )

        advanceUntilIdle()
        assertTrue(harness.vm.state.value.destinations.contains(TopLevelDestination.CONNECTIONS))
        harness.vm.refresh().join()
        advanceUntilIdle()

        val state = harness.vm.state.value
        assertEquals(OverviewHealth.DEGRADED, state.health)
        assertTrue(state.messageResource != null)
        assertNull(state.activeXkeenNode)
    }

    private fun harness(
        profiles: RouterProfilesState,
        active: ActiveRouterProfile?,
        companion: CompanionClient = QueueCompanion(ArrayDeque()),
        onSelect: suspend (String) -> Unit = {},
        xkeenNode: suspend (ru.anisimov.keenwg.data.companion.CompanionEndpoint) -> String? = { null },
    ): Harness {
        val vm = OverviewViewModel(
            profilesFlow = MutableStateFlow(profiles),
            activeProfileFlow = MutableStateFlow(active),
            companion = companion,
            registry = CapabilityRegistry(),
            xkeenNode = xkeenNode,
            selectProfile = onSelect,
            dispatcher = dispatcher,
        )
        return Harness(vm)
    }

    private fun active(
        profile: RouterProfile,
        companionToken: String = "",
        rciConfigured: Boolean = false,
    ) = ActiveRouterProfile(
        profile,
        RouterSecrets(
            rciLogin = if (rciConfigured) "admin" else "",
            rciPassword = if (rciConfigured) "router-password" else "",
            companionToken = companionToken,
        ),
    )

    private fun profile(
        id: String = "home",
        host: String = "",
        companionUrl: String = "",
        pin: String = "",
        wireGuardConfigured: Boolean = false,
    ) = RouterProfile(
        id = id,
        displayName = if (id == "home") "Home" else "Office",
        host = host,
        rciPort = if (host.isBlank()) 0 else 80,
        interfaceId = "Wireguard0",
        serverPublicKey = if (wireGuardConfigured) "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=" else "",
        endpoint = if (wireGuardConfigured) "vpn.example.com:51820" else "",
        subnetBase = "10.8.0.",
        dns = "192.168.1.1",
        mtu = 1380,
        keepalive = 25,
        companionUrl = companionUrl,
        certificatePin = pin,
    )

    private fun capability(id: String) = Capability(
        id = id,
        access = CapabilityAccess.READ,
        available = true,
        transport = "companion",
    )

    private data class Harness(val vm: OverviewViewModel)

    private class QueueCompanion(private val responses: ArrayDeque<Any>) : CompanionClient {
        var gate: CompletableDeferred<Unit>? = null
        var control: RouterControlHealth? = null
        override suspend fun routerHealth(profile: RouterProfile, deviceToken: String) = control
        override suspend fun capabilities(profile: RouterProfile, deviceToken: String): CapabilityDocument {
            gate?.await()
            val response = responses.removeFirstOrNull() ?: return CapabilityDocument(capabilities = emptyList())
            if (response is Throwable) throw response
            return response as CapabilityDocument
        }
        override suspend fun exchange(profile: RouterProfile, offerId: String, secret: String, label: String): PairingCredential = error("unused")
        override suspend fun devices(profile: RouterProfile, deviceToken: String): List<PairedDevice> = error("unused")
        override suspend fun revokeDevice(profile: RouterProfile, deviceToken: String, deviceId: String) = error("unused")
    }

    private companion object {
        const val PIN = "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    }
}
