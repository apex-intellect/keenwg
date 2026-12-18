package ru.anisimov.keenwg.ui.workvpn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import ru.anisimov.keenwg.R
import ru.anisimov.keenwg.data.ServiceLocator
import ru.anisimov.keenwg.data.store.SealedLogin
import ru.anisimov.keenwg.data.store.WorkLoginScope
import ru.anisimov.keenwg.data.companion.CompanionHttpTransport
import ru.anisimov.keenwg.data.companion.requireCompanionEndpoint
import ru.anisimov.keenwg.data.wireguard.CompanionWireGuardClient
import kotlinx.serialization.SerialName
import java.security.MessageDigest

@Serializable
data class WorkProfile(
    val name: String = "",
    val server: String = "",
    val protocol: String = "anyconnect",
    val domains: List<String> = emptyList(),
    val devices: List<String> = emptyList(),
)

@Serializable
data class WorkAccess(
    val revision: String, val devices: List<String>, val expand: Boolean,
    @SerialName("interface") val interfaceId: String,
    val checks: Map<String, String>,
)

data class WorkPeer(val address: String, val name: String = "", val key: String = "")

private fun digest(text: String): String = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun WorkAccess.rows(allowed: List<String>, peers: List<WorkPeer>): List<WorkPeer> {
    val byIp = peers.groupBy { it.address }
    val addresses = (devices + allowed + if (expand) byIp.keys else emptySet()).distinct()
    return addresses.mapNotNull { address ->
        val peer = byIp[address]?.singleOrNull()
        when {
            address in devices -> peer?.takeIf {
                checks[address] == digest(revision + ":" + digest(it.key + "\n"))
            } ?: WorkPeer(address)
            peer != null -> peer
            address in allowed -> WorkPeer(address)
            else -> null
        }
    }
}

@Serializable
data class SetupInfo(val revision: String, val dns: String, val group: String, val outer: Boolean,
    val desktop: String? = null, val desktops: List<String>? = null) {
    val computers: List<String> get() = desktops ?: listOfNotNull(desktop?.takeIf { it.isNotBlank() })
}

@Serializable
data class SetupRequest(
    @SerialName("interface") val id: String,
    val dns: String, val group: String, val expand: Boolean, val outer: Boolean,
    val keys: Map<String, String>,
    val desktop: String? = null,
    val desktops: List<String>? = null,
)

data class SetupInterface(val id: String, val dns: String, val peers: List<WorkPeer>)

@Serializable
data class WorkState(
    val setup: SetupInfo? = null,
    val access: WorkAccess? = null,
    val managed: Boolean = false,
    val protocols: List<String>,
    val profiles: List<WorkProfile>,
    val active: String,
    val status: String,
    val route: String = "",
    val session: String = "",
) {
    val routeEnabled: Boolean?
        get() = if (status != "connected" || session.isBlank() || active.isEmpty()) null else when (route) {
            "enabled" -> true
            "paused" -> false
            else -> null
        }

    fun routeAction(enable: Boolean): String? = when (routeEnabled) {
        true -> if (!enable) "pause" else null
        false -> if (enable) "resume" else null
        null -> null
    }
}

data class WorkUi(
    val loginWarning: Boolean = false,
    val home: List<Pair<String, String>>? = null,
    val interfaces: List<SetupInterface>? = null,
    val peers: List<WorkPeer>? = null,
    val peerError: Boolean = false,
    val data: WorkState? = null,
    val busy: Boolean = false,
    val changingRoute: Boolean = false,
    val error: Int? = null,
    val saved: Int = 0,
)

internal val protocolNames = mapOf(
    "anyconnect" to "Cisco AnyConnect",
    "nc" to "Juniper Network Connect",
    "gp" to "Palo Alto GlobalProtect",
    "pulse" to "Pulse Connect Secure",
    "f5" to "F5 BIG-IP",
    "fortinet" to "Fortinet FortiGate",
    "array" to "Array Networks",
)

internal fun splitEntries(s: String) = s.split(',', ' ', '\n', '\t')
    .map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct()

internal class PendingWorkLogin(private val session: String, private val profile: WorkProfile, val sealed: SealedLogin) {
    fun matches(data: WorkState) = session.isNotBlank() && session == data.session &&
        profile.name == data.active && profile in data.profiles
}

class WorkVpnViewModel : ViewModel() {
    private val transport = CompanionHttpTransport(followRedirects = false)
    private val state = MutableStateFlow(WorkUi())
    val ui = state.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var router: Pair<String, String>? = null
    private var polling: Job? = null
    private var pendingLogin: PendingWorkLogin? = null
    private val logins get() = ServiceLocator.routerProfileStore.workLogins

    private fun scope(profile: WorkProfile): WorkLoginScope {
        val (id, pin) = requireNotNull(router)
        return WorkLoginScope(id, pin, profile.name, profile.server, profile.protocol)
    }

    internal suspend fun savedLogin(profile: WorkProfile) = logins.load(scope(profile))
    internal suspend fun forgetLogin(profile: WorkProfile) = logins.forget(scope(profile))

    private suspend fun confirmedLogin(data: WorkState) {
        val pending = pendingLogin ?: return
        if (pending.matches(data) && data.status == "connecting") return
        pendingLogin = null
        if (pending.matches(data) && data.status == "connected") logins.commit(pending.sealed)
    }

    fun setRoute(enabled: Boolean) {
        val current = state.value
        if (current.busy || current.error != null) return
        request(current.data?.routeAction(enabled) ?: return)
    }

    fun request(
        action: String = "status", profile: WorkProfile? = null, user: String = "",
        secret: String = "", cookie: Boolean = false, background: Boolean = false,
        peer: WorkPeer? = null, loadPeers: Boolean = false,
        setup: SetupRequest? = null, wizard: Boolean = false, loadHome: Boolean = false,
        rememberLogin: Boolean = false,
    ) {
        if (state.value.busy) return
        if (background && polling?.isActive == true) return
        if (!background) polling?.cancel()
        val before = state.value
        val changing = action == "pause" || action == "resume"
        if (!background) state.value = before.copy(busy = true, changingRoute = changing)
        val job = viewModelScope.launch {
            try {
                val current = requireNotNull(ServiceLocator.routerProfileStore.activeProfile.first())
                val id = current.profile.id to current.profile.certificatePin
                if (router != null && id != router) {
                    pendingLogin = null
                    state.value = WorkUi(error = R.string.oc_changed)
                    return@launch
                }
                router = id
                val endpoint = current.requireCompanionEndpoint()
                val response = withContext(Dispatchers.IO) {
                    val path = "/v1/work-vpn"
                    if (action == "status") transport.execute(endpoint, path)
                    else {
                        val body = buildJsonObject {
                            put("action", action)
                            if (setup != null) {
                                put("revision", requireNotNull(before.data?.setup).revision)
                                put("session", before.data.access?.revision.orEmpty())
                                val fields = json.encodeToJsonElement(setup).jsonObject
                                put("setup", JsonObject(fields.filterValues { it !is JsonNull }))
                            }
                            if (changing || action == "disconnect" || peer != null) {
                                before.data?.session?.takeIf { it.isNotBlank() }?.let { put("session", it) }
                            }
                            if (peer != null) {
                                put("revision", requireNotNull(before.data?.access).revision)
                                put("address", peer.address)
                                if (action == "grant") put("public_key", peer.key)
                            }
                            if (profile != null) put("profile", json.encodeToJsonElement(profile))
                            if (action == "connect") {
                                put("user", user)
                                put("secret", secret)
                                put("cookie", cookie)
                            }
                        }
                        transport.execute(endpoint, path, "POST", json.encodeToString(body))
                    }
                }
                if (response.status == 200) {
                    val data = json.decodeFromString<WorkState>(response.body)
                    if (setup != null && (data.setup == null || data.profiles.singleOrNull() != profile ||
                            (if (setup.desktops != null) data.setup.desktops != setup.desktops else data.setup.desktop != setup.desktop) ||
                            data.access?.expand != setup.expand ||
                            data.access.devices.toSet() != setup.keys.keys)) {
                        state.value = before.copy(error = R.string.oc_stale)
                        return@launch
                    }
                    var loginWarning = before.loginWarning && action != "connect"
                    try {
                        if (action == "connect") {
                            pendingLogin = null
                            if (rememberLogin && !cookie && profile != null && data.session.isNotBlank()) {
                                pendingLogin = PendingWorkLogin(data.session, profile, logins.seal(scope(profile), user, secret))
                            }
                        }
                        confirmedLogin(data)
                        if (action == "delete" && profile != null) forgetLogin(profile)
                        if (action == "configure" || action == "save") {
                            before.data?.profiles.orEmpty().filter { it !in data.profiles }.forEach { forgetLogin(it) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        loginWarning = true
                    }
                    if (changing && (data.session != before.data?.session || data.routeEnabled != (action == "resume"))) {
                        state.value = before.copy(error = R.string.oc_stale)
                        return@launch
                    }
                    if (peer != null && (data.access == null || (peer.address in data.access.devices) != (action == "grant"))) {
                        state.value = before.copy(error = R.string.oc_stale)
                        return@launch
                    }
                    var peers = before.peers
                    var peerError = before.peerError
                    if (loadPeers && data.access != null) {
                        peers = try {
                            CompanionWireGuardClient(transport).load(endpoint).interfaces
                                .single { it.id.equals(data.access.interfaceId, ignoreCase = true) }.peers
                                .filter { it.enabled }.mapNotNull { p ->
                                    p.allowedIp?.let { WorkPeer(it, p.name, p.publicKey) }
                                }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) { null }
                        peerError = peers == null
                    }
                    val interfaces = if (wizard && data.setup != null) {
                        CompanionWireGuardClient(transport).load(endpoint).interfaces.mapNotNull { item ->
                            val dns = item.addresses.firstOrNull { ':' !in it }?.substringBefore('/') ?: return@mapNotNull null
                            val candidates = item.peers.filter { it.enabled }.mapNotNull { p ->
                                p.allowedIp?.let { WorkPeer(it, p.name, p.publicKey) }
                            }.filter { p -> item.peers.count { it.allowedIp == p.address } == 1 }
                            SetupInterface(item.id, dns, candidates)
                        }
                    } else null
                    val home = if (loadHome && !data.managed && data.active.isBlank()) {
                        ru.anisimov.keenwg.data.network.CompanionHomeDeviceClient(transport).load(endpoint).devices.mapNotNull { item ->
                            val ip = item.reservedIp ?: return@mapNotNull null
                            if (item.staticReservation && (item.ip.isNullOrEmpty() || item.ip == ip)) item.name to ip else null
                        }
                    } else before.home
                    val reset = setup != null || before.data?.access?.interfaceId != data.access?.interfaceId
                    state.value = WorkUi(data = data, loginWarning = loginWarning, peers = if (reset) null else peers,
                        peerError = !reset && peerError, interfaces = if (reset) null else interfaces ?: before.interfaces, home = home,
                        saved = before.saved + if (action == "save" || setup != null) 1 else 0)
                } else {
                    val code = runCatching { json.parseToJsonElement(response.body).jsonObject["error"]
                        ?.jsonObject?.get("code")?.jsonPrimitive?.content }.getOrNull()
                    val message = when {
                        response.status == 404 -> R.string.oc_update
                        response.status == 403 -> R.string.oc_owner
                        code == "device" && peer != null -> R.string.oc_peer_invalid
                        code == "limit" && peer != null -> R.string.oc_peer_limit
                        code == "device" -> R.string.oc_device_error
                        code == "managed_policy" -> R.string.oc_policy_error
                        code == "unsupported" -> R.string.oc_missing
                        code == "invalid_profile" -> R.string.oc_invalid
                        code == "credentials" -> R.string.oc_credentials
                        code == "stale" || code == "busy" -> R.string.oc_stale
                        else -> R.string.oc_error
                    }
                    state.value = before.copy(error = message)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value = before.copy(error = R.string.oc_error)
            }
        }
        if (background) polling = job
    }
}
