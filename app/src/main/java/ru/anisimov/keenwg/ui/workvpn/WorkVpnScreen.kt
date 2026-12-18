package ru.anisimov.keenwg.ui.workvpn

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import ru.anisimov.keenwg.R
import ru.anisimov.keenwg.ui.components.*
import ru.anisimov.keenwg.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkVpnScreen(onBack: () -> Unit, vm: WorkVpnViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val data = ui.data
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var wizard by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf<WorkProfile?>(null) }
    var deleting by remember { mutableStateOf<WorkProfile?>(null) }
    var disconnect by remember(data?.session, data?.active) { mutableStateOf(false) }
    var saved by rememberSaveable { mutableIntStateOf(ui.saved) }
    val back: () -> Unit = { if (wizard) wizard = false else if (editing != null) editing = null else onBack() }
    BackHandler(enabled = editing != null || wizard) { back() }
    LaunchedEffect(Unit) { vm.request() }
    LaunchedEffect(ui.saved) {
        if (saved != ui.saved) { editing = null; wizard = false; saved = ui.saved }
    }
    LaunchedEffect(data?.status, ui.error) {
        while (!data?.active.isNullOrEmpty() && ui.error == null) {
            delay(if (data?.status == "connected") 15000 else 2000)
            vm.request(background = true)
        }
    }
    Scaffold(topBar = {
        KeenTopAppBar(
            title = { Text(stringResource(if (editing == null) R.string.oc_title else R.string.oc_profile)) },
            navigationIcon = {
                IconButton(onClick = back) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back))
                }
            },
            actions = {
                IconButton(enabled = !ui.busy, onClick = { vm.request(wizard = wizard) }) {
                    Icon(Icons.Outlined.Refresh, stringResource(R.string.oc_refresh))
                }
            },
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding()
                .verticalScroll(key(editing, wizard) { rememberScrollState() })
                .padding(horizontal = KeenSpacing.screen, vertical = KeenSpacing.group),
            verticalArrangement = Arrangement.spacedBy(KeenSpacing.group),
        ) {
            if (data == null && ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (data?.setup != null && wizard && data.active.isEmpty()) {
                ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (ui.interfaces == null) {
                    if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                } else SetupWizard(data, ui.interfaces.orEmpty(), ui.busy) { profile, request ->
                    vm.request("configure", profile, setup = request)
                }
            } else if (data != null && editing != null && !data.managed) {
                val current = data.profiles.firstOrNull { it.name == editing }
                Editor(current, data, ui.busy, ui.error, ui.home, { vm.request(loadHome = true) }) { vm.request("save", it) }
            } else {
                ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (data != null) {
                    if (ui.error == null) Status(data, ui.busy, ui.changingRoute, vm::setRoute) {
                        if (data.status == "connected") disconnect = true else vm.request("disconnect")
                    }
                    if (data.managed && data.access != null && ui.error == null) {
                        PeerAccess(data, data.access, ui, { vm.request(loadPeers = true) }) { peer, allow ->
                            vm.request(if (allow) "grant" else "revoke", peer = peer)
                        }
                    }
                    if (data.profiles.isEmpty()) Text(stringResource(R.string.oc_intro))
                    if (data.setup != null && data.active.isEmpty()) {
                        KeenOutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !ui.busy && data.protocols.isNotEmpty(),
                            onClick = { wizard = true; vm.request(wizard = true) }) { Text(stringResource(R.string.setup_wg)) }
                    }
                    data.profiles.forEach { profile ->
                        KeenGlassSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                                Text(profile.name, style = MaterialTheme.typography.titleMedium)
                                Text(protocolNames[profile.protocol] ?: profile.protocol)
                                Text(profile.server, style = MaterialTheme.typography.bodyMedium)
                                Text(profile.domains.joinToString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (data.access == null) Text(profile.devices.joinToString(), style = MaterialTheme.typography.bodySmall)
                                if (data.managed) Text(stringResource(R.string.oc_managed), style = MaterialTheme.typography.bodySmall)
                                if (data.active.isEmpty() && ui.error == null) {
                                    if (profile.protocol in data.protocols) {
                                        KeenButton(onClick = { login = profile }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
                                            Text(stringResource(R.string.oc_connect))
                                        }
                                    } else if (data.protocols.isNotEmpty()) Text(stringResource(R.string.oc_unsupported))
                                    if (!data.managed) Row {
                                        KeenTextButton(onClick = { editing = profile.name }, enabled = !ui.busy) { Text(stringResource(R.string.oc_edit)) }
                                        KeenTextButton(onClick = { deleting = profile }, enabled = !ui.busy) {
                                            Text(stringResource(R.string.oc_delete), color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!data.managed && data.active.isEmpty()) KeenOutlinedButton(
                        onClick = { editing = "" }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.oc_add)) }
                }
            }
        }
    }
    login?.let { profile ->
        Login(profile, { login = null }) { user, secret, cookie ->
            login = null
            vm.request("connect", profile, user, secret, cookie)
        }
    }
    if (disconnect && data?.status == "connected" && ui.error == null) {
        AlertDialog(
            onDismissRequest = { disconnect = false },
            title = { Text(stringResource(R.string.oc_end_session)) },
            text = { Text(stringResource(R.string.oc_end_hint)) },
            confirmButton = { KeenTextButton(enabled = !ui.busy, onClick = {
                disconnect = false
                vm.request("disconnect")
            }) { Text(stringResource(R.string.oc_stop)) } },
            dismissButton = { KeenTextButton(onClick = { disconnect = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.oc_delete_confirm, p.name)) },
            confirmButton = { KeenTextButton(onClick = { deleting = null; vm.request("delete", p) }) {
                Text(stringResource(R.string.oc_delete), color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { KeenTextButton(onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
internal fun Status(data: WorkState, busy: Boolean, changing: Boolean, onRoute: (Boolean) -> Unit, stop: () -> Unit) {
    val message = when {
        data.protocols.isEmpty() -> R.string.oc_missing
        data.status == "idle" -> R.string.oc_idle
        data.status == "connecting" -> R.string.oc_connecting
        data.status == "connected" -> R.string.oc_connected
        data.status == "stopping" -> R.string.oc_stopping
        data.status == "authentication_or_network" -> R.string.oc_auth
        data.status == "bridge" -> R.string.oc_bridge
        data.status == "firewall" -> R.string.oc_firewall
        else -> R.string.oc_lost
    }
    KeenGlassSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
            Text(data.active.ifEmpty { "OpenConnect" }, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(message))
            if (data.status == "connected") {
                val enabled = data.routeEnabled
                val label = stringResource(R.string.oc_route)
                if (enabled == null) {
                    Text(stringResource(if (data.session.isEmpty()) R.string.oc_route_update else R.string.oc_error))
                } else {
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min = KeenSize.touch),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(when {
                                changing -> R.string.oc_changing
                                enabled -> R.string.oc_route_on
                                else -> R.string.oc_route_off
                            }), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        Box(Modifier.size(KeenSpacing.section)) {
                            if (changing) CircularProgressIndicator(Modifier.fillMaxSize(), strokeWidth = KeenScale.dp2)
                        }
                        Switch(checked = enabled, onCheckedChange = onRoute, enabled = !busy,
                            modifier = Modifier.heightIn(min = KeenSize.touch).semantics { contentDescription = label })
                    }
                    Text(stringResource(R.string.oc_route_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (data.active.isNotEmpty()) KeenOutlinedButton(
                onClick = stop, enabled = !busy && data.status != "stopping",
            ) { Text(stringResource(if (data.status == "connecting") R.string.common_cancel else R.string.oc_disconnect)) }
        }
    }
}

@Composable
internal fun PeerAccess(
    data: WorkState, access: WorkAccess, ui: WorkUi, load: () -> Unit,
    change: (WorkPeer, Boolean) -> Unit,
) {
    var pending by remember(access.revision, data.session, ui.peers) { mutableStateOf<WorkPeer?>(null) }
    val expanded = ui.peers != null || ui.peerError
    val ready = !ui.busy && data.status !in listOf("connecting", "stopping")
    KeenGlassSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
            Text(stringResource(R.string.oc_peers, access.devices.size), style = MaterialTheme.typography.titleMedium)
            if (expanded) {
                if (ui.peerError) Text(stringResource(R.string.oc_peers_error), color = MaterialTheme.colorScheme.error)
                if (!access.expand) Text(stringResource(R.string.oc_pinned), style = MaterialTheme.typography.bodySmall)
                val rows = remember(access, ui.peers) {
                    access.rows(data.profiles.singleOrNull()?.devices.orEmpty(), ui.peers.orEmpty())
                }
                if (rows.isEmpty()) Text(stringResource(R.string.oc_no_peers))
                rows.forEach { peer ->
                    key(peer.address) {
                        Row(Modifier.fillMaxWidth().heightIn(min = KeenSize.touch),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                            Column(Modifier.weight(1f)) {
                                if (peer.name.isNotBlank()) Text(peer.name, style = MaterialTheme.typography.titleSmall)
                                Text(peer.address, style = MaterialTheme.typography.bodyMedium)
                            }
                            Switch(checked = peer.address in access.devices, enabled = ready,
                                onCheckedChange = { pending = peer },
                                modifier = Modifier.heightIn(min = KeenSize.touch).semantics {
                                    contentDescription = peer.name + " " + peer.address
                                })
                        }
                    }
                }
            } else if (access.devices.isNotEmpty()) Text(access.devices.joinToString())
            KeenOutlinedButton(onClick = load, enabled = ready, modifier = Modifier.fillMaxWidth()) {
                if (ui.busy && !ui.changingRoute) CircularProgressIndicator(Modifier.size(KeenSpacing.section), strokeWidth = KeenScale.dp2)
                else Text(stringResource(if (expanded) R.string.oc_peer_refresh else R.string.oc_choose))
            }
        }
    }
    pending?.let { peer ->
        val allow = peer.address !in access.devices
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(if (allow) R.string.oc_grant else R.string.oc_revoke)) },
            text = {
                Text(stringResource(R.string.oc_peer_confirm,
                    listOf(peer.name, peer.address).filter { it.isNotBlank() }.joinToString(" · "),
                    data.profiles.singleOrNull()?.domains.orEmpty().joinToString()))
            },
            confirmButton = { KeenTextButton(enabled = ready, onClick = {
                pending = null
                change(peer, allow)
            }) { Text(stringResource(if (allow) R.string.oc_allow else R.string.oc_remove)) } },
            dismissButton = { KeenTextButton(onClick = { pending = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun Editor(p: WorkProfile?, data: WorkState, busy: Boolean, error: Int?,
    home: List<Pair<String, String>>?, load: () -> Unit, save: (WorkProfile) -> Unit) {
    val options = data.protocols.ifEmpty { protocolNames.keys.toList() }
    var name by rememberSaveable { mutableStateOf(p?.name.orEmpty()) }
    var server by rememberSaveable { mutableStateOf(p?.server.orEmpty()) }
    var protocol by rememberSaveable { mutableStateOf(p?.protocol ?: options.first()) }
    var domains by rememberSaveable { mutableStateOf(p?.domains?.joinToString().orEmpty()) }
    var devices by rememberSaveable { mutableStateOf(p?.devices?.joinToString().orEmpty()) }
    var expanded by remember { mutableStateOf(false) }
    val duplicate = p == null && data.profiles.any { it.name == name.trim() }
    Field(R.string.oc_name, name, enabled = p == null) { name = it }
    if (duplicate) Text(stringResource(R.string.oc_duplicate), color = MaterialTheme.colorScheme.error)
    Text(stringResource(R.string.oc_protocol), style = MaterialTheme.typography.labelLarge)
    Box {
        KeenOutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(protocolNames[protocol] ?: protocol)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { id ->
                DropdownMenuItem(text = { Text(protocolNames[id] ?: id) }, onClick = { protocol = id; expanded = false })
            }
        }
    }
    Field(R.string.oc_server, server) { server = it }
    Text(stringResource(R.string.oc_split), style = MaterialTheme.typography.titleMedium)
    Field(R.string.oc_domains, domains, multi = true) { domains = it }
    Text(stringResource(R.string.oc_domain_hint), style = MaterialTheme.typography.bodySmall)
    Field(R.string.oc_devices, devices, multi = true) { devices = it }
    KeenOutlinedButton(onClick = load, enabled = !busy) { Text(stringResource(R.string.oc_choose_home)) }
    if (home?.isEmpty() == true) Text(stringResource(R.string.route_reserve))
    home.orEmpty().forEach { (name, ip) ->
        val addresses = splitEntries(devices)
        FilterChip(selected = ip in addresses, enabled = !busy && (ip in addresses || addresses.size < 8),
            onClick = { devices = (if (ip in addresses) addresses - ip else addresses + ip).joinToString() },
            label = { Text(name + " · " + ip) })
    }
    Text(stringResource(R.string.oc_device_hint), style = MaterialTheme.typography.bodySmall)
    error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    KeenButton(
        onClick = {
            val url = server.trim().let { if ("://" in it) it else "https://$it" }
            save(WorkProfile(name.trim(), url, protocol, splitEntries(domains), splitEntries(devices)))
        },
        enabled = !busy && !duplicate && name.isNotBlank() && server.isNotBlank() &&
            domains.isNotBlank() && devices.isNotBlank() && protocol in options,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.oc_save)) }
}

@Composable
internal fun Field(label: Int, value: String, enabled: Boolean = true, multi: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = change, enabled = enabled, label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth(), shape = ContinuousShape(KeenRadius.control), singleLine = !multi,
    )
}

@Composable
private fun Login(profile: WorkProfile, dismiss: () -> Unit, connect: (String, String, Boolean) -> Unit) {
    var cookie by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(profile.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                Text(profile.server)
                Text(stringResource(R.string.oc_notice), style = MaterialTheme.typography.bodySmall)
                if (!cookie) Field(R.string.oc_user, user) { user = it }
                OutlinedTextField(
                    value = secret, onValueChange = { secret = it },
                    label = { Text(stringResource(if (cookie) R.string.oc_cookie else R.string.oc_password)) },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    shape = ContinuousShape(KeenRadius.control),
                )
                KeenTextButton(onClick = { cookie = !cookie; secret = "" }) {
                    Text(stringResource(if (cookie) R.string.oc_use_password else R.string.oc_use_cookie))
                }
            }
        },
        confirmButton = {
            KeenButton(onClick = { connect(user.trim(), secret, cookie); secret = "" },
                enabled = secret.isNotEmpty() && (cookie || user.isNotBlank())) { Text(stringResource(R.string.oc_connect)) }
        },
        dismissButton = { KeenTextButton(onClick = dismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
