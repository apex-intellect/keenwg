package ru.anisimov.keenwg.ui.workvpn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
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

private val dnsLabel = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")
private fun validName(host: String) = host.length <= 253 && '.' in host &&
    host.any { it in 'a'..'z' } && host.split('.').all { it.matches(dnsLabel) }

internal fun webZone(input: String): String? {
    val host = input.trim().removePrefix("*.").removeSuffix(".").lowercase()
    return if (validName(host)) "*.$host" else null
}

internal fun desktopHost(input: String, zone: String?, gateway: String, independent: Boolean = false): String? {
    val suffix = zone?.removePrefix("*.")
    val name = input.trim().lowercase()
    val host = if ('.' in name) name else if (suffix != null) "$name.$suffix" else return null
    val server = runCatching { java.net.URI(gateway).host }.getOrNull() ?: return null
    return host.takeIf {
        validName(host) && (independent || host.endsWith(".$suffix")) && !host.equals(server, ignoreCase = true)
    }
}

@Composable
internal fun SetupWizard(data: WorkState, interfaces: List<SetupInterface>, busy: Boolean,
    apply: (WorkProfile, SetupRequest) -> Unit) {
    val profile = data.profiles.singleOrNull()
    val info = data.setup ?: return
    var name by remember { mutableStateOf(profile?.name.orEmpty()) }
    var server by remember { mutableStateOf(profile?.server.orEmpty()) }
    val flexible = info.desktops != null
    var zones by remember { mutableStateOf(profile?.domains.orEmpty().map { it.removePrefix("*.") }.ifEmpty { listOf("") }) }
    var group by remember { mutableStateOf(info.group) }
    var computers by remember { mutableStateOf(info.computers.ifEmpty { listOf("") }) }
    var useDesktop by remember { mutableStateOf(info.computers.isNotEmpty()) }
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
    val domains = zones.map { webZone(it) }
    val gateway = server.trim().let { if ("://" in it) it else "https://$it" }
    val targets = if (useDesktop) computers.map { desktopHost(it, domains.singleOrNull(), gateway, flexible) } else emptyList()
    val proposed = WorkProfile(name.trim(), gateway, protocol, domains.filterNotNull(), selected.map { it.address })
    val validRules = listOf(domains, targets).all { null !in it && it.distinct().size == it.size }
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
    HorizontalDivider()
    Text(stringResource(R.string.oc_domains), style = MaterialTheme.typography.titleMedium)
    RuleFields(zones, domains, false, if (flexible) 32 else 1) { zones = it }
    Text(stringResource(R.string.work_scope), style = MaterialTheme.typography.bodySmall)
    if (!flexible) Text(stringResource(R.string.work_single_zone), style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    if (flexible || info.desktop != null) {
        WizardOption(stringResource(R.string.work_rdp), useDesktop) { useDesktop = it }
        if (useDesktop) {
            RuleFields(computers, targets, true, if (flexible) 8 else 1) { computers = it }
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
        enabled = !busy && data.active.isEmpty() && validRules &&
            selected.isNotEmpty() && name.isNotBlank() && server.isNotBlank() &&
            dns.isNotBlank() && protocol in data.protocols && link != null) {
        Text(stringResource(R.string.setup_review))
    }
    if (review && link != null && data.active.isEmpty() && validRules) AlertDialog(
        onDismissRequest = { review = false },
        title = { Text(stringResource(R.string.setup_review)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                Text(name + " · " + protocol)
                Text(gateway)
                if (group.isNotBlank()) Text(group)
                Text(stringResource(R.string.oc_domains), style = MaterialTheme.typography.titleMedium)
                proposed.domains.forEach { Text(it) }
                targets.filterNotNull().forEach { Text(stringResource(R.string.work_rdp_target, it)) }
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
                selected.associate { it.address to it.key },
                desktop = if (flexible || info.desktop == null) null else targets.singleOrNull().orEmpty(),
                desktops = if (flexible) targets.filterNotNull() else null))
        }) { Text(stringResource(R.string.oc_save)) } },
        dismissButton = { KeenTextButton(onClick = { review = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun RuleFields(values: List<String>, names: List<String?>, rdp: Boolean, limit: Int,
    change: (List<String>) -> Unit) {
    values.forEachIndexed { index, value ->
        val name = names[index]
        val error = when {
            value.isBlank() -> null
            name == null -> if (!rdp) R.string.work_bad_zone else if (limit == 1) R.string.work_bad_host else R.string.work_bad_pc
            names.indexOf(name) != index -> R.string.work_duplicate
            else -> null
        }
        val label = stringResource(if (rdp) R.string.work_pc else R.string.setup_domain)
        OutlinedTextField(
            value = value, onValueChange = { change(values.toMutableList().apply { set(index, it) }) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = ContinuousShape(KeenRadius.control),
            label = { Text(label) }, isError = error != null,
            trailingIcon = if (values.size == 1) null else ({
                IconButton(onClick = { change(values.filterIndexed { i, _ -> i != index }) }) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.work_remove_rule, value.ifBlank { label }, index + 1))
                }
            }),
        )
        if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        else if (rdp && name != null) Text(stringResource(R.string.work_rdp_target, name), style = MaterialTheme.typography.bodySmall)
    }
    if (values.size < limit) KeenTextButton(onClick = { change(values + "") },
        enabled = names.none { it == null } && names.distinct().size == names.size) {
        Text(stringResource(if (rdp) R.string.work_add_pc else R.string.work_add_zone))
    }
}

@Composable
private fun WizardOption(label: String, on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = KeenSize.touch), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = on, enabled = enabled, onCheckedChange = change,
            modifier = Modifier.semantics { contentDescription = label })
    }
}
