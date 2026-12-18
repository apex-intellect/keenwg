package ru.anisimov.keenwg.ui.network

import ru.anisimov.keenwg.ui.theme.KeenScale

import ru.anisimov.keenwg.ui.theme.KeenSize

import ru.anisimov.keenwg.ui.theme.KeenSpacing

import ru.anisimov.keenwg.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.AlertDialog
import ru.anisimov.keenwg.ui.components.KeenButton as Button
import ru.anisimov.keenwg.ui.components.KeenCard as Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import ru.anisimov.keenwg.ui.components.KeenOutlinedButton as OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import ru.anisimov.keenwg.ui.components.KeenTextButton as TextButton
import ru.anisimov.keenwg.ui.components.KeenTopAppBar as TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.anisimov.keenwg.data.network.DomainRule
import ru.anisimov.keenwg.data.network.NetworkDevice
import ru.anisimov.keenwg.data.network.NetworkExclusionEntry
import ru.anisimov.keenwg.ui.components.StatusNotice
import ru.anisimov.keenwg.ui.theme.MonoLabel
import ru.anisimov.keenwg.ui.navigation.LocalKeenBottomClearance

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkScreen(vm: NetworkViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var recoveryConfirmOpen by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.rules_title)) },
                actions = {
                    ru.anisimov.keenwg.ui.components.KeenRefreshAction(
                        { vm.refreshVisible() }, state.refreshing || state.loading,
                        stringResource(R.string.rules_refresh_description), !state.busy && !state.scenarioBusy,
                    )
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = KeenSpacing.screen, top = KeenSpacing.group, end = KeenSpacing.screen, bottom = LocalKeenBottomClearance.current + KeenSpacing.item),
            verticalArrangement = Arrangement.spacedBy(KeenScale.dp10),
        ) {
            item { NetworkSegmentControl(state, vm::selectSegment) }
            state.messageResource?.let { messageResource ->
                item {
                    StatusNotice(
                        stringResource(R.string.ui_networkscreen_8b0b387c96),
                        detail = stringResource(messageResource),
                        isError = state.messageIsError,
                    )
                }
            }
            if (state.writesBlocked) item { StatusNotice(
                stringResource(R.string.rules_changes_paused),
                detail = if (state.recoveryState?.pending == true) stringResource(R.string.ui_networkscreen_994086f49a)
                    else stringResource(R.string.network_writes_blocked_detail),
                isError = true,
            ) }

            when (state.selectedSegment) {
                NetworkSegment.DEVICES -> devicesSection(state, vm)
                NetworkSegment.IP_ADDRESSES -> ipSection(state, vm)
                NetworkSegment.GROUPS -> {
                    siteGroups(state, vm)
                    if (state.templates || state.recoveryState?.pending == true) {
                        readyRulesSection(state, vm) { recoveryConfirmOpen = true }
                    }
                }
                NetworkSegment.DOMAINS -> domainSection(state, vm)
                NetworkSegment.EXPLAIN -> explainSection(state, vm)
            }
        }
    }
    state.pendingDevice?.let { StaticIpDialog(it, state.busy, vm::dismissEdit, vm::confirmStaticIp, vm::removeStaticIp) }
    if (state.exclusionEditorOpen) ExclusionAddDialog(state.busy, vm::dismissExclusionEditor, vm::addExclusion)
    state.pendingExclusionDelete?.let { ExclusionDeleteDialog(it, state.busy, vm::dismissExclusionEditor, vm::confirmDeleteExclusion) }
    state.domainEditor?.let { DomainRuleDialog(it, state.busy, vm::updateDomainDraft, vm::reviewDomainDraft, vm::confirmDomainMutation, vm::dismissDomainEditor) }
    state.pendingDomainDelete?.let { DomainDeleteDialog(it, state.busy, vm::confirmDomainDelete, vm::dismissDomainEditor) }
    state.scenarioReview?.let { review ->
        AlertDialog(
            onDismissRequest = { if (!state.scenarioBusy) vm.dismissScenarioReview() },
            title = { Text(stringResource(R.string.ui_networkscreen_fa98c16a41)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                Text(stringResource(R.string.ui_networkscreen_20b3f51f41), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                review.plan.steps.forEach { step ->
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) { Column(Modifier.fillMaxWidth().padding(KeenScale.dp10)) {
                        Text(stringResource(scenarioModuleResource(step.module)), style = MaterialTheme.typography.labelLarge)
                        Text("${step.matchKind.scenarioMatcherLabel()} · ${step.value}", style = MaterialTheme.typography.bodyMedium)
                        Text(step.outcome.scenarioOutcomeLabel(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    } }
                }
            review.plan.skippedModules.forEach { Text(stringResource(R.string.scenario_skipped_module, stringResource(scenarioModuleResource(it))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (state.scenarioBusy) CircularProgressIndicator(Modifier.size(KeenSize.icon))
            } },
            confirmButton = { Button(onClick = vm::applyReviewedScenario, enabled = !state.scenarioBusy && review.plan.steps.isNotEmpty()) { Text(stringResource(R.string.ui_networkscreen_e15f960d93)) } },
            dismissButton = { TextButton(onClick = vm::dismissScenarioReview, enabled = !state.scenarioBusy) { Text(stringResource(R.string.ui_networkscreen_8fbe9b75cb)) } },
        )
    }
    if (recoveryConfirmOpen && state.recoveryState?.pending == true) {
        val recovery = requireNotNull(state.recoveryState)
        AlertDialog(
            onDismissRequest = { if (!state.scenarioBusy) recoveryConfirmOpen = false },
            title = { Text(stringResource(R.string.ui_networkscreen_3c2a545019)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                Text(stringResource(R.string.ui_networkscreen_0c5f334ead))
                Text(stringResource(R.string.recovery_plan, recovery.planId.orEmpty()), style = MonoLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.recovery_modules, scenarioModulesLabel(recovery.modules)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } },
            confirmButton = { Button(onClick = { recoveryConfirmOpen = false; vm.confirmRecovery() }, enabled = !state.scenarioBusy) { Text(stringResource(R.string.ui_networkscreen_76f55a988f)) } },
            dismissButton = { TextButton(onClick = { recoveryConfirmOpen = false }, enabled = !state.scenarioBusy) { Text(stringResource(R.string.ui_networkscreen_8fbe9b75cb)) } },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.readyRulesSection(state: NetworkUiState, vm: NetworkViewModel, onRequestRecovery: () -> Unit) {
    item { SectionTitle(stringResource(R.string.rules_sets_title), stringResource(R.string.rules_sets_subtitle)) }
    if (state.scenarioBusy && state.scenarioCatalog == null) item {
        Row(Modifier.fillMaxWidth().padding(vertical = KeenSpacing.inline), horizontalArrangement = Arrangement.Center) {
            CircularProgressIndicator(Modifier.size(KeenSize.icon), strokeWidth = KeenScale.dp2)
        }
    }
    state.scenarioErrorResource?.let { message -> item {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = KeenSpacing.group, end = KeenScale.dp6, top = KeenSpacing.inline, bottom = KeenSpacing.inline),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ui_networkscreen_32500a15fa), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(message), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = vm::refreshScenarios, enabled = !state.scenarioBusy) {
                    Text(stringResource(R.string.action_try_again))
                }
            }
        }
    } }
    state.recoveryState?.takeIf { it.pending }?.let { recovery ->
        item { Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Column(Modifier.padding(KeenScale.dp14), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                Text(stringResource(R.string.ui_networkscreen_66840f0894), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                Text(stringResource(R.string.recovery_blocked_detail, recovery.planId.orEmpty(), scenarioModulesLabel(recovery.modules)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                Button(onClick = onRequestRecovery, enabled = !state.scenarioBusy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_networkscreen_38f90bf620)) }
            }
        } }
    }
    state.scenarioResult?.let { result -> item { StatusNotice(
        if (result.status == "committed") stringResource(R.string.rules_set_applied) else stringResource(R.string.rules_result_attention),
        detail = when (result.status) { "committed" -> stringResource(R.string.ui_networkscreen_9e12e80ae7); "rolled_back" -> stringResource(R.string.ui_networkscreen_5d1e492c1f); "rejected" -> stringResource(R.string.ui_networkscreen_3ce476d3b2); else -> stringResource(R.string.ui_networkscreen_be5772e20e) },
        isError = result.status != "committed",
    ) } }
    state.scenarioCatalog?.let { catalog ->
        items(catalog.presets, key = { it.id }) { preset ->
            Surface(
                onClick = { vm.reviewScenario(preset.id) },
                enabled = !state.scenarioBusy && !state.writesBlocked,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(Modifier.fillMaxWidth().padding(KeenSpacing.group), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(KeenScale.dp2)) {
                        Text(preset.id.scenarioPresetLabel(preset.label), style = MaterialTheme.typography.titleMedium)
                        Text(
                            preset.id.scenarioPresetSummary(preset.conditions),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                    Text(preset.outcome.scenarioOutcomeLabel(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Icon(Icons.Outlined.ChevronRight, contentDescription = stringResource(R.string.ui_networkscreen_9a506a2a8b), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun String.scenarioPresetLabel(fallback: String) = when (this) {
    "russia-direct" -> stringResource(R.string.scenario_preset_russia_direct)
    "okko-direct" -> stringResource(R.string.scenario_preset_okko_direct)
    "emias-direct" -> stringResource(R.string.scenario_preset_emias_direct)
    else -> fallback
}

@Composable
private fun String.scenarioPresetSummary(conditions: ru.anisimov.keenwg.data.routes.ScenarioConditions) = when (this) {
    "russia-direct" -> stringResource(R.string.scenario_preset_russia_detail)
    "okko-direct" -> stringResource(R.string.scenario_preset_okko_detail)
    "emias-direct" -> stringResource(R.string.scenario_preset_emias_detail)
    else -> conditions.scenarioConditionsLabel()
}

@Composable
private fun ru.anisimov.keenwg.data.routes.ScenarioConditions.scenarioConditionsLabel(): String = buildList {
    if (domains.isNotEmpty()) add(stringResource(R.string.scenario_conditions_domains, domains.joinToString()))
    if (suffixes.isNotEmpty()) add(stringResource(R.string.scenario_conditions_zones, suffixes.joinToString()))
    if (geosites.isNotEmpty()) add(stringResource(R.string.scenario_conditions_geosite, geosites.joinToString()))
    if (cidrs.isNotEmpty()) add(stringResource(R.string.scenario_conditions_ip, cidrs.joinToString()))
    if (deviceIds.isNotEmpty()) add(stringResource(R.string.scenario_conditions_devices, deviceIds.joinToString()))
    if (services.isNotEmpty()) add(stringResource(R.string.scenario_conditions_services, services.joinToString()))
}.joinToString(" · ")

@Composable
private fun ru.anisimov.keenwg.data.routes.ScenarioOutcome.scenarioOutcomeLabel() =
    if (mode == "direct") stringResource(R.string.rules_direct)
    else stringResource(R.string.scenario_outcome_vpn, groupId?.let { " · $it" }.orEmpty())

private fun scenarioModuleResource(module: String) =
    when (module) {
        "domains" -> R.string.scenario_module_domains
        "ip" -> R.string.scenario_module_ip
        "devices" -> R.string.scenario_module_devices
        "services" -> R.string.scenario_module_services
        else -> R.string.scenario_module_routes
    }

@Composable
private fun scenarioModulesLabel(modules: List<String>): String {
    val labels = mutableListOf<String>()
    for (module in modules) labels += stringResource(scenarioModuleResource(module))
    return labels.joinToString()
}

@Composable
private fun String.scenarioMatcherLabel() = when (this) {
    "domain" -> stringResource(R.string.scenario_matcher_domain)
    "suffix" -> stringResource(R.string.scenario_matcher_zone)
    "geosite" -> "GeoSite"
    "cidr" -> "CIDR"
    else -> this
}

private fun androidx.compose.foundation.lazy.LazyListScope.explainSection(state: NetworkUiState, vm: NetworkViewModel) {
    item { SectionTitle(stringResource(R.string.rules_check_title), stringResource(R.string.rules_check_subtitle)) }
    item { RouteExplainForm(state.routeChecking, vm::explainRoute) }
    state.routeErrorResource?.let { item { StatusNotice(stringResource(R.string.ui_networkscreen_4436729f8c), detail = stringResource(it), isError = true) } }
    state.routeExplanation?.let { explanation ->
        item {
            val outcome = when {
                explanation.decision.outcome == "direct" -> stringResource(R.string.rules_direct)
                explanation.decision.outcome.startsWith("group:") -> stringResource(R.string.rules_via_vpn)
                else -> stringResource(R.string.route_outcome_unknown)
            }
            StatusNotice(stringResource(R.string.route_outcome, outcome), detail = stringResource(R.string.route_evidence, explanation.decision.confidence.routeEvidenceLabel()))
        }
        explanation.warnings.forEach { warning -> item { StatusNotice(stringResource(R.string.ui_networkscreen_f348d7ff4e), detail = warning.routeWarningLabel(), isError = true) } }
        items(explanation.steps, key = { "${it.kind}:${it.label}:${it.observedAt}" }) { step ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(KeenScale.dp14), verticalArrangement = Arrangement.spacedBy(KeenSpacing.tight)) {
                    Text(step.kind.routeStepLabel(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(step.label, style = MaterialTheme.typography.titleMedium)
                    Text(step.source.routeEvidenceLabel(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (explanation.shadowedRuleIds.isNotEmpty()) item {
                StatusNotice(stringResource(R.string.ui_networkscreen_2c542affde), detail = stringResource(R.string.route_shadowed, explanation.shadowedRuleIds.joinToString()))
        }
    }
}

@Composable
private fun RouteExplainForm(busy: Boolean, onCheck: (String, String, Int, String) -> Unit) {
    var target by remember { mutableStateOf("") }
    var device by remember { mutableStateOf("") }
    var protocol by remember { mutableStateOf("tcp") }
    var port by remember { mutableStateOf("443") }
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(KeenScale.dp14), verticalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
            OutlinedTextField(target, { target = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.ui_networkscreen_5eb5dfd20a)) }, singleLine = true, enabled = !busy)
            OutlinedTextField(device, { device = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.ui_networkscreen_e8fa921829)) }, singleLine = true, enabled = !busy)
            Row(horizontalArrangement = Arrangement.spacedBy(KeenSpacing.inline), verticalAlignment = Alignment.CenterVertically) {
                listOf("tcp", "udp").forEach { value ->
                    OutlinedButton(onClick = { protocol = value }, enabled = !busy && protocol != value) { Text(value.uppercase()) }
                }
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), label = { Text(stringResource(R.string.ui_networkscreen_90947197f8)) }, singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Button(onClick = { onCheck(target, protocol, port.toIntOrNull() ?: 0, device) }, Modifier.fillMaxWidth(), enabled = !busy && target.isNotBlank()) {
                if (busy) CircularProgressIndicator(Modifier.size(KeenSpacing.card), strokeWidth = KeenScale.dp2) else Text(stringResource(R.string.ui_networkscreen_be52d3380f))
            }
        }
    }
}

@Composable
private fun String.routeEvidenceLabel() = stringResource(
    if (this == "observed") R.string.route_evidence_observed else R.string.route_evidence_computed,
)

@Composable
private fun String.routeStepLabel() = when (this) {
    "dns" -> "DNS"
    "rule" -> stringResource(R.string.route_step_rule)
    "selector" -> stringResource(R.string.route_step_selector)
    "egress" -> stringResource(R.string.route_step_egress)
    else -> stringResource(R.string.route_step_other)
}

@Composable
private fun String.routeWarningLabel() = stringResource(
    when (this) {
        "dns_unavailable" -> R.string.route_warning_dns
        "geo_data_stale" -> R.string.route_warning_geo_stale
        "geo_data_age_unknown" -> R.string.route_warning_geo_age
        "geosite_membership_unavailable" -> R.string.route_warning_geosite
        "adapter_partial_failure" -> R.string.route_warning_adapter
        "quic_may_bypass" -> R.string.route_warning_quic
        "selector_unavailable" -> R.string.route_warning_selector
        else -> R.string.route_warning_other
    },
)

private fun androidx.compose.foundation.lazy.LazyListScope.devicesSection(state: NetworkUiState, vm: NetworkViewModel) {
    item { SectionTitle(stringResource(R.string.rules_devices_title), stringResource(R.string.rules_devices_subtitle)) }
    state.deviceErrorResource?.let { item { StatusNotice(stringResource(R.string.ui_networkscreen_aab7e69417), detail = stringResource(it), isError = true) } }
    if (state.devices.isEmpty() && !state.loading) item { StatusNotice(stringResource(R.string.ui_networkscreen_e3b2260459), detail = stringResource(R.string.ui_networkscreen_1dbbe8a201)) }
    val devices = state.devices.filter { matchesSearch(state.search, it.name, it.ip, it.hostname, it.mac, it.reservedIp) }
    item { RulesSearch(state.search, vm::search, devices.size) }
    items(devices, key = NetworkDevice::mac) { DeviceCard(it, state, vm) { vm.requestStaticEdit(it) } }
}

private fun androidx.compose.foundation.lazy.LazyListScope.ipSection(state: NetworkUiState, vm: NetworkViewModel) {
    item {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.rules_addresses_title), stringResource(R.string.rules_addresses_subtitle), Modifier.weight(1f))
            OutlinedButton(onClick = vm::openExclusionEditor, enabled = state.exclusions != null && !state.busy && !state.writesBlocked) { Icon(Icons.Outlined.Add, null); Text(stringResource(R.string.rules_addresses_add)) }
        }
    }
    state.exclusionErrorResource?.let { item { StatusNotice(stringResource(R.string.ui_networkscreen_e9f3bcf7d6), detail = stringResource(it), isError = true) } }
    val exclusions = state.exclusions
    when {
        exclusions == null && state.exclusionErrorResource == null && !state.loading -> item { StatusNotice(stringResource(R.string.ui_networkscreen_e9f3bcf7d6), detail = stringResource(R.string.ui_networkscreen_6f11c69c5d)) }
        exclusions?.entries?.isEmpty() == true -> item { StatusNotice(stringResource(R.string.ui_networkscreen_395e53e0e2), detail = stringResource(R.string.ui_networkscreen_b9b4b37995)) }
        exclusions != null -> items(exclusions.entries, key = NetworkExclusionEntry::id) { entry -> ExclusionCard(entry) { vm.requestDeleteExclusion(entry) } }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.domainSection(state: NetworkUiState, vm: NetworkViewModel) {
    item {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.rules_sites_title), stringResource(R.string.rules_sites_subtitle), Modifier.weight(1f))
            OutlinedButton(onClick = vm::openDomainCreate, enabled = state.domains != null && !state.busy && !state.writesBlocked) { Icon(Icons.Outlined.Add, null); Text(stringResource(R.string.rules_sites_add)) }
        }
    }
    state.domainErrorResource?.let { item { StatusNotice(stringResource(R.string.ui_networkscreen_a8bfafa797), detail = stringResource(it), isError = true) } }
    state.domains?.warnings?.forEach { warning -> item { StatusNotice(stringResource(R.string.ui_networkscreen_2e92862ecd), detail = warning, isError = true) } }
    val rules = state.domains?.rules.orEmpty().filter { it.group.isEmpty() && matchesSearch(state.search, it.label, it.value) }
    item { RulesSearch(state.search, vm::search, rules.size) }
    if (rules.isEmpty() && state.domainErrorResource == null && !state.loading) item { StatusNotice(stringResource(R.string.ui_networkscreen_d9d5f36869), detail = stringResource(R.string.ui_networkscreen_1bd6688e06)) }
    listOf("direct" to R.string.rules_direct, "vpn" to R.string.rules_via_vpn).forEach { (effect, titleResource) ->
        val group = rules.filter { it.effect == effect }
        if (group.isNotEmpty()) {
            item { Text(stringResource(titleResource), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = KeenSpacing.inline, bottom = KeenScale.dp2)) }
            items(group, key = DomainRule::id) { rule -> DomainRuleCard(rule, { vm.openDomainEdit(rule) }, { vm.requestDomainDelete(rule) }) }
        }
    }
}

@Composable private fun SectionTitle(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = KeenSpacing.tight, bottom = KeenScale.dp2)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun ExclusionCard(entry: NetworkExclusionEntry, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (entry.isProtected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(KeenScale.dp14), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (entry.isProtected) Icons.Outlined.Lock else Icons.Outlined.Router, null, tint = if (entry.isProtected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = KeenSpacing.group)) {
                Text(entry.value, style = MonoLabel)
                Text(if (entry.isProtected) stringResource(R.string.ui_networkscreen_c16a7f6e30) else stringResource(R.string.ui_networkscreen_7a70e219d3), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!entry.isProtected) IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, stringResource(R.string.rules_address_delete_description, entry.value), tint = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable private fun ExclusionAddDialog(busy: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(stringResource(R.string.ui_networkscreen_9072846785)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(KeenScale.dp10)) { OutlinedTextField(value, { value = it }, label = { Text(stringResource(R.string.ui_networkscreen_4cd4ff8882)) }, singleLine = true, enabled = !busy); Text(stringResource(R.string.ui_networkscreen_c28e773439), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
        confirmButton = { Button(onClick = { onConfirm(value) }, enabled = !busy && value.isNotBlank()) { Text(stringResource(R.string.ui_networkscreen_71038c53bb)) } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.ui_networkscreen_8fbe9b75cb)) } })
}

@Composable private fun ExclusionDeleteDialog(entry: NetworkExclusionEntry, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(stringResource(R.string.ui_networkscreen_66460f3c57)) }, text = { Text(stringResource(R.string.exclusion_delete_detail, entry.value)) },
        confirmButton = { Button(onClick = onConfirm, enabled = !busy) { Text(stringResource(R.string.ui_networkscreen_be99b13612)) } }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.ui_networkscreen_8fbe9b75cb)) } })
}

@Composable private fun DeviceCard(device: NetworkDevice, state: NetworkUiState, vm: NetworkViewModel, onEdit: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(KeenScale.dp14), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (device.online) Icons.Outlined.Wifi else Icons.Outlined.WifiOff, stringResource(if (device.online) R.string.rules_device_online else R.string.rules_device_offline), tint = if (device.online) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(start = KeenSpacing.group)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text(device.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f)); if (device.staticReservation) Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) { Text(stringResource(R.string.ui_networkscreen_6e61611687), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = KeenSpacing.inline, vertical = KeenScale.dp3)) } }
                Text(device.ip ?: stringResource(R.string.ui_networkscreen_c83580eaa5), style = MonoLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(device.mac, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, stringResource(R.string.rules_device_edit_description, device.name)) }
        }
        SourceRoute(device, state, vm)
    }
}

@Composable private fun StaticIpDialog(device: NetworkDevice, busy: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit, onRemove: () -> Unit) {
    var value by remember(device) { mutableStateOf(device.reservedIp ?: device.ip.orEmpty()) }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, icon = { Icon(Icons.Outlined.Router, null) }, title = { Text(stringResource(R.string.ui_networkscreen_0fa7484f3c)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(KeenSpacing.group)) { Text("${device.name} · ${device.mac}"); OutlinedTextField(value, { value = it }, enabled = !busy, label = { Text(stringResource(R.string.ui_networkscreen_ce77976823)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)); Text(stringResource(R.string.ui_networkscreen_449e859f81), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); if (busy) CircularProgressIndicator(Modifier.size(KeenSize.icon)) } },
        confirmButton = { Button(onClick = { onConfirm(value) }, enabled = !busy && value.isNotBlank()) { Icon(Icons.Outlined.CheckCircle, null); Spacer(Modifier.size(KeenScale.dp6)); Text(stringResource(R.string.ui_networkscreen_b4d30cae52)) } },
        dismissButton = { Row { if (device.staticReservation) TextButton(onClick = onRemove, enabled = !busy) { Text(stringResource(R.string.ui_networkscreen_8b9781c793), color = MaterialTheme.colorScheme.error) }; TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.ui_networkscreen_8fbe9b75cb)) } } })
}
