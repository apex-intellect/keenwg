package ru.anisimov.keenwg.ui.workvpn

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.anisimov.keenwg.data.store.SealedLogin
import ru.anisimov.keenwg.data.store.WorkLoginScope

class WorkVpnTest {
    @Test fun independentZonesAndExactComputers() {
        val gateway = "https://vpn.hosted.org:9443"
        assertEquals("*.example.org", webZone(" *.Example.ORG. "))
        for (invalid in listOf(".example.org", "example", "192.168.1.1", "https://a.org", "*.*.test", "bad..name")) {
            assertEquals(null, webZone(invalid))
        }
        fun pc(input: String) = desktopHost(input, null, gateway, independent = true)
        assertEquals("pc.office.local", pc("PC.office.local"))
        for (invalid in listOf("pc", "*", "*.office.local", "vpn.hosted.org", "10.0.0.2", "pc.office:3389")) {
            assertEquals(null, pc(invalid))
        }
        val old = SetupInfo("r", "10.0.0.1", "", false, "pc.example.org")
        assertEquals(listOf("pc.example.org"), old.computers)
        assertEquals(emptyList<String>(), old.copy(desktops = emptyList()).computers)
    }

    @Test fun directDesktopMustBeOneWorkHost() {
        val gateway = "https://vpn.example.org:9443"
        fun host(input: String) = desktopHost(input, "*.example.org", gateway)
        assertEquals("pc-1.example.org", host(" PC-1 "))
        assertEquals("pc.office.example.org", host("pc.office.example.org"))
        for (invalid in listOf("", "vpn", "vpn.example.org", "example.org", "badexample.org", "other.test",
            "10.0.0.4", "*.example.org", "pc:3389", "bad..example.org", "https://pc.example.org")) {
            assertEquals(invalid, null, host(invalid))
        }
    }

    @Test fun onlyOriginalSessionMayConfirmSavedCredentials() {
        val profile = WorkProfile("Office", "https://vpn.example.org")
        val scope = WorkLoginScope("home", "pin", profile.name, profile.server, profile.protocol)
        val pending = PendingWorkLogin("original", profile, SealedLogin(scope, "encrypted"))
        val data = WorkState(protocols = listOf("anyconnect"), profiles = listOf(profile),
            active = "Office", session = "original", status = "connected")
        assertEquals(true, pending.matches(data))
        assertEquals(false, pending.matches(data.copy(session = "other")))
        assertEquals(false, pending.matches(data.copy(active = "")))
        assertEquals(false, pending.matches(data.copy(profiles = listOf(profile.copy(server = "https://new.example.org")))))
    }

    @Test fun onlyConfirmedStateAllowsAChange() {
        val s = WorkState(protocols = listOf("gp"), profiles = emptyList(), active = "Office",
            status = "connected", session = "one", route = "enabled")
        assertEquals("pause", s.routeAction(false))
        assertEquals(null, s.routeAction(true))
        assertEquals("resume", s.copy(route = "paused").routeAction(true))
        assertEquals(null, s.copy(status = "stopping").routeEnabled)
        assertEquals(null, s.copy(session = "").routeEnabled)
        assertEquals(null, s.copy(route = "unknown").routeEnabled)
    }

    @Test fun doNotAttributeAccessToAReplacementKey() {
        val original = WorkPeer("10.0.0.2", "Phone", "public")
        val other = WorkPeer("10.0.0.5", "Tablet", "other")
        val access = WorkAccess("v1", listOf(original.address), false, "Wireguard0",
            mapOf(original.address to "bceb24a4f549409c9a64cf3e183ed0e8e09802de4bb2565ea0f6be564b250a27"))
        assertEquals(listOf(original), access.rows(emptyList(), listOf(original, other)))
        assertEquals(listOf(WorkPeer(original.address)), access.rows(emptyList(), listOf(original.copy(key = "different"))))
        assertEquals(listOf(original, other), access.copy(expand = true).rows(emptyList(), listOf(original, other)))
    }
    @Test fun managedProfileShowsOnlyTheProvisionedPeers() {
        val state = Json.decodeFromString<WorkState>(
            """{"managed":true,"protocols":["anyconnect"],"active":"Office","status":"connected",
                "profiles":[{"name":"Office","server":"https://vpn.example.org:443","protocol":"anyconnect",
                "domains":["*.example.org"],"devices":["10.8.0.2","10.8.0.5"]}]}""",
        )
        assertEquals(true, state.managed)
        assertEquals(listOf("10.8.0.2", "10.8.0.5"), state.profiles.single().devices)
        assertEquals(state.active, state.profiles.single().name)
    }

    @Test fun entriesPreserveWildcardAndDeduplicate() {
        assertEquals(listOf("*.example.org", "example.net"),
            splitEntries(" *.EXAMPLE.org, example.net\n*.example.org  "))
        assertEquals(listOf("10.8.0.2", "192.168.1.15"), splitEntries("10.8.0.2\t192.168.1.15"))
    }

    @Test fun serverProtocolsAreNotLimitedToKnownLabels() {
        val state = Json.decodeFromString<WorkState>(
            """{"protocols":["gp","future"],"profiles":[],"active":"","status":"idle"}""",
        )
        assertEquals(listOf("Palo Alto GlobalProtect", "future"), state.protocols.map { protocolNames[it] ?: it })
        assertEquals(false, state.managed)
        assertEquals(setOf("anyconnect", "gp", "nc", "pulse", "f5", "fortinet", "array"), protocolNames.keys)
    }
}
