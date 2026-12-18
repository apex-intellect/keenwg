package ru.anisimov.keenwg.ui.network

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import ru.anisimov.keenwg.R
import ru.anisimov.keenwg.data.network.*
import ru.anisimov.keenwg.ui.components.*
import ru.anisimov.keenwg.ui.theme.*

internal fun matchesSearch(query: String, vararg fields: String?) =
    query.isBlank() || fields.any { it?.contains(query.trim(), ignoreCase = true) == true }

@Composable
internal fun RulesSearch(query: String, change: (String) -> Unit, count: Int) {
    OutlinedTextField(query, change, singleLine = true, modifier = Modifier.fillMaxWidth(),
        shape = ContinuousShape(KeenRadius.control),
        placeholder = { Text(stringResource(R.string.rule_search)) },
        trailingIcon = { Text(count.toString(), style = MaterialTheme.typography.labelLarge) })
}

@Composable
internal fun SourceRoute(device: NetworkDevice, state: NetworkUiState, vm: NetworkViewModel) {
    val routes = state.sources ?: return
    val ip = device.reservedIp
    if (!device.staticReservation || ip.isNullOrBlank() || (!device.ip.isNullOrBlank() && device.ip != ip)) {
        Text(stringResource(R.string.route_reserve), Modifier.padding(KeenSpacing.group), style = MaterialTheme.typography.bodySmall)
        return
    }
    val direct = ip in routes.direct
    var confirm by remember(device.mac, ip, routes.revision) { mutableStateOf(false) }
    val action = stringResource(if (direct) R.string.route_restore else R.string.route_bypass)
    val ready = !state.busy && !state.writesBlocked && !state.refreshing
    Row(Modifier.fillMaxWidth().padding(horizontal = KeenSpacing.group, vertical = KeenSpacing.inline),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(if (direct) R.string.rules_direct else R.string.route_normal),
            Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        KeenOutlinedButton(onClick = { confirm = true }, enabled = ready) { Text(action) }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, title = { Text(action) },
        text = { Text(device.name + " · " + ip + "\n\n" + stringResource(R.string.route_scope)) },
        confirmButton = { KeenButton(enabled = ready, onClick = {
            confirm = false
            vm.route(SourceChange(routes.revision, device.mac, ip, !direct))
        }) { Text(action) } },
        dismissButton = { KeenTextButton(onClick = { confirm = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private fun DomainRule.member() = if (kind == "suffix") ".$value" else value

internal fun LazyListScope.siteGroups(state: NetworkUiState, vm: NetworkViewModel) {
    val groups = state.domains?.rules.orEmpty().filter { it.group.isNotEmpty() }.groupBy { it.group }
    val ready = state.domains != null && !state.busy && !state.writesBlocked && state.domainErrorResource == null
    item {
        Column(verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
            Text(stringResource(R.string.group_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.group_hint), style = MaterialTheme.typography.bodyMedium)
            state.domainErrorResource?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            GroupEditor(emptyList(), ready, state, vm)
        }
    }
    items(groups.keys.sorted(), key = { "group:$it" }) { name ->
        val members = groups.getValue(name)
        val rule = members.first()
        KeenGlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(KeenSpacing.group), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(listOf(members.size.toString(), stringResource(domainEffectResource(rule.effect)),
                    stringResource(if (rule.enabled) R.string.group_active else R.string.group_paused)).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge)
                Text(members.joinToString(", ") { it.member() }, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                GroupEditor(members, ready, state, vm)
            }
        }
    }
    item { KeenTextButton(onClick = vm::templates) {
        Text(stringResource(if (state.templates) R.string.group_hide else R.string.group_templates))
    } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupEditor(members: List<DomainRule>, ready: Boolean, state: NetworkUiState, vm: NetworkViewModel) {
    val first = members.firstOrNull()
    val title = stringResource(if (first == null) R.string.group_create else R.string.group_edit)
    var open by remember { mutableStateOf(false) }
    KeenOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { open = true }, enabled = ready) { Text(title) }
    if (!open) return
    val status = state.domains ?: return
    val version = remember { status.stateVersion }
    val original = remember { first?.group.orEmpty() }
    var name by remember { mutableStateOf(original) }
    var sites by remember { mutableStateOf(members.joinToString("\n") { it.member() }) }
    var effect by remember { mutableStateOf(first?.effect ?: "direct") }
    var enabled by remember { mutableStateOf(first?.enabled ?: true) }
    var removing by remember { mutableStateOf(false) }
    val values = sites.split(Regex("[,;\\s]+")).filter(String::isNotBlank).map { it.lowercase() }.distinct()

    val duplicate = status.rules.any { rule ->
        (rule.group.isEmpty() || rule.group != original) &&
            (rule.member().lowercase() in values || rule.group.equals(name.trim(), true))
    }
    val valid = name.isNotBlank() && values.size in 1..64 && sites.toByteArray().size <= 3000 && !duplicate &&
        values.all { it.contains('.') && !it.contains('/') && !it.contains('*') }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(if (removing) stringResource(R.string.group_confirm, original) else title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                if (version != status.stateVersion) Text(stringResource(R.string.group_stale), color = MaterialTheme.colorScheme.error)
                if (removing) Text(members.joinToString(", ") { it.member() }) else {
                    OutlinedTextField(name, { if (it.length <= 48) name = it }, singleLine = true,
                        label = { Text(stringResource(R.string.group_name)) })
                    OutlinedTextField(sites, { if (it.length <= 4096) sites = it }, minLines = 3, maxLines = 6,
                        label = { Text(stringResource(R.string.rules_sites)) }, placeholder = { Text("example.org\n.dev") })
                    Text(stringResource(R.string.group_format, values.size), style = MaterialTheme.typography.bodySmall)
                    if (duplicate) Text(stringResource(R.string.group_duplicate), color = MaterialTheme.colorScheme.error)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                        listOf("direct", "vpn").forEach { mode ->
                            FilterChip(selected = effect == mode, onClick = { effect = mode },
                                label = { Text(stringResource(domainEffectResource(mode))) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.group_active), Modifier.weight(1f))
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                    Text(stringResource(R.string.ui_domainrulesheet_73ff0c584c), style = MaterialTheme.typography.bodySmall)
                    if (original.isNotEmpty()) KeenTextButton(onClick = { removing = true }) {
                        Text(stringResource(R.string.group_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { KeenButton(enabled = ready && version == status.stateVersion && (removing || valid), onClick = {
            open = false
            vm.saveGroup(SiteGroupChange(if (removing) original else name.trim(), original,
                if (removing) emptyList() else values, effect, enabled, removing), version)
        }) { Text(stringResource(if (removing) R.string.group_remove else R.string.oc_save)) } },
        dismissButton = { KeenTextButton(onClick = { if (removing) removing = false else open = false }) {
            Text(stringResource(R.string.common_cancel))
        } },
    )
}
