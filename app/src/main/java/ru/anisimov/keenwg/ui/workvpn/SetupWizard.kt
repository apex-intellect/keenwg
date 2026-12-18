package ru.anisimov.keenwg.ui.workvpn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import ru.anisimov.keenwg.R
import ru.anisimov.keenwg.ui.components.*
import ru.anisimov.keenwg.ui.theme.*

@Composable
internal fun PinnedSettings(data: WorkState) {
    val profile = data.profiles.singleOrNull() ?: return
    Text(profile.name, style = MaterialTheme.typography.titleLarge)
    KeenGlassSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
            Text(stringResource(R.string.work_gateway), style = MaterialTheme.typography.labelLarge)
            Text(profile.server)
            HorizontalDivider()
            Text(stringResource(R.string.oc_domains), style = MaterialTheme.typography.labelLarge)
            Text(profile.domains.joinToString())
            Text(stringResource(R.string.work_scope), style = MaterialTheme.typography.bodySmall)
        }
    }
    Text(stringResource(R.string.work_locked))
    Text(stringResource(R.string.work_transfer))
}

internal fun desktopHost(input: String, zone: String, gateway: String): String? {
    val suffix = zone.removePrefix("*.")
    val name = input.trim().lowercase()
    val host = if ('.' in name) name else "$name.$suffix"
    val server = runCatching { java.net.URI(gateway).host }.getOrNull() ?: return null
    return host.takeIf {
        host.length <= 253 && host.endsWith(".$suffix") && !host.equals(server, ignoreCase = true) &&
            host.split('.').all { it.matches(Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")) }
    }
}

@Composable
internal fun SetupWizard(data: WorkState, interfaces: List<SetupInterface>, busy: Boolean,
    apply: (WorkProfile, SetupRequest) -> Unit) {
    val profile = data.profiles.singleOrNull()
    val info = data.setup ?: return
    var name by remember { mutableStateOf(profile?.name.orEmpty()) }
    var server by remember { mutableStateOf(profile?.server.orEmpty()) }
    var zone by remember { mutableStateOf(profile?.domains?.singleOrNull().orEmpty().removePrefix("*.")) }
    var group by remember { mutableStateOf(info.group) }
    var desktop by remember { mutableStateOf(info.desktop.orEmpty()) }
    var useDesktop by remember { mutableStateOf(desktop.isNotEmpty()) }
    var protocol by remember { mutableStateOf(profile?.protocol ?: data.protocols.firstOrNull().orEmpty()) }
    var outer by remember { mutableStateOf(info.outer) }
    var expand by remember { mutableStateOf(data.access?.expand ?: false) }
    var id by remember { mutableStateOf(data.access?.interfaceId ?: interfaces.firstOrNull()?.id) }
    val link = interfaces.firstOrNull { it.id == id }
    var dns by remember(id) { mutableStateOf(info.dns.takeIf { data.access?.interfaceId == id } ?: link?.dns.orEmpty()) }
    val peers = link?.peers.orEmpty()
    var selected by remember(link, data.access?.revision) {
        mutableStateOf(data.access?.takeIf { it.interfaceId == id }?.rows(emptyList(), peers)
            .orEmpty().filter { it.key.isNotBlank() && it.address in data.access?.devices.orEmpty() }.toSet())
    }
    var menu by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    val domain = "*." + zone.trim().removePrefix("*.").trim('.').lowercase()
    val gateway = server.trim().let { if ("://" in it) it else "https://$it" }
    val target = if (useDesktop) desktopHost(desktop, domain, gateway) else info.desktop?.let { "" }
    val proposed = WorkProfile(name.trim(), gateway, protocol, listOf(domain), selected.map { it.address })
    Text(stringResource(R.string.work_gateway), style = MaterialTheme.typography.titleMedium)
    Field(R.string.oc_name, name) { name = it }
    Box {
        KeenOutlinedButton(onClick = { menu = true }) { Text(protocolNames[protocol] ?: protocol) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            data.protocols.forEach { p ->
                DropdownMenuItem(text = { Text(protocolNames[p] ?: p) }, onClick = { protocol = p; menu = false })
            }
        }
    }
    Field(R.string.oc_server, server) { server = it }
    Field(R.string.setup_group, group) { group = it }
    Field(R.string.setup_domain, zone) { zone = it }
    Text(stringResource(R.string.work_scope), style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    if (info.desktop != null) {
        WizardOption(stringResource(R.string.work_rdp), useDesktop) { useDesktop = it }
        if (useDesktop) {
            Field(R.string.work_pc, desktop) { desktop = it }
            if (target != null) Text(stringResource(R.string.work_rdp_target, target))
            else if (desktop.isNotBlank()) Text(stringResource(R.string.work_bad_host), color = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.work_pc_hint), style = MaterialTheme.typography.bodySmall)
        }
    } else Text(stringResource(R.string.work_old))
    HorizontalDivider()
    Text(stringResource(R.string.setup_peers), style = MaterialTheme.typography.titleMedium)
    if (interfaces.isEmpty()) { Text(stringResource(R.string.setup_no_wg)); return }
    interfaces.forEach { item ->
        FilterChip(selected = id == item.id, onClick = { id = item.id },
            label = { Text(item.id + " · " + item.dns) })
    }
    Field(R.string.setup_dns, dns) { dns = it }
    if (peers.isEmpty()) Text(stringResource(R.string.setup_no_wg))
    val missing = data.access?.devices.orEmpty() - selected.map { it.address }.toSet()
    if (missing.isNotEmpty()) Text(stringResource(R.string.work_removed, missing.joinToString()),
        color = MaterialTheme.colorScheme.error)
    peers.forEach { peer ->
        WizardOption(peer.name + " · " + peer.address, peer in selected, peer in selected || selected.size < 8) {
            selected = if (it) selected + peer else selected - peer
        }
    }
    HorizontalDivider()
    WizardOption(stringResource(R.string.setup_expand), expand) { expand = it }
    WizardOption(stringResource(R.string.setup_outer), outer) { outer = it }
    Text(stringResource(R.string.setup_outer_hint), style = MaterialTheme.typography.bodySmall)
    KeenButton(modifier = Modifier.fillMaxWidth(), onClick = { review = true },
        enabled = !busy && data.active.isEmpty() && (!useDesktop || target != null) &&
            selected.isNotEmpty() && name.isNotBlank() && server.isNotBlank() &&
            '.' in domain.drop(2) && dns.isNotBlank() && protocol in data.protocols && link != null) {
        Text(stringResource(R.string.setup_review))
    }
    if (review && link != null && data.active.isEmpty()) AlertDialog(
        onDismissRequest = { review = false },
        title = { Text(stringResource(R.string.setup_review)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                Text(name + " · " + protocol)
                Text(gateway)
                if (group.isNotBlank()) Text(group)
                Text(domain, style = MaterialTheme.typography.titleMedium)
                if (useDesktop && target != null) Text(stringResource(R.string.work_rdp_target, target))
                Text(link.id + " · DNS " + dns)
                selected.forEach { Text(it.name + " · " + it.address) }
                if (missing.isNotEmpty()) Text(stringResource(R.string.work_removed, missing.joinToString()))
                if (expand) Text(stringResource(R.string.setup_expand))
                if (outer) Text(stringResource(R.string.setup_outer_hint))
                Text(stringResource(R.string.setup_confirm))
            }
        },
        confirmButton = { KeenButton(enabled = !busy, onClick = {
            review = false
            apply(proposed, SetupRequest(link.id, dns.trim(), group.trim(), expand, outer,
                selected.associate { it.address to it.key }, target))
        }) { Text(stringResource(R.string.oc_save)) } },
        dismissButton = { KeenTextButton(onClick = { review = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun WizardOption(label: String, on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = KeenSize.touch), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = on, enabled = enabled, onCheckedChange = change,
            modifier = Modifier.semantics { contentDescription = label })
    }
}
