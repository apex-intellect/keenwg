package ru.anisimov.keenwg.ui.detail

import ru.anisimov.keenwg.ui.theme.KeenScale

import ru.anisimov.keenwg.ui.theme.KeenSize

import ru.anisimov.keenwg.ui.theme.KeenSpacing

import ru.anisimov.keenwg.R

import androidx.compose.ui.res.stringResource

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import ru.anisimov.keenwg.ui.components.KeenButton as Button
import androidx.compose.material3.ButtonDefaults
import ru.anisimov.keenwg.ui.components.KeenCard as Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import ru.anisimov.keenwg.ui.components.KeenOutlinedButton as OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import ru.anisimov.keenwg.ui.components.KeenTextButton as TextButton
import ru.anisimov.keenwg.ui.components.KeenTopAppBar as TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.anisimov.keenwg.domain.model.HandshakeKind
import ru.anisimov.keenwg.domain.model.Peer
import ru.anisimov.keenwg.domain.model.PeerStats
import ru.anisimov.keenwg.ui.SelfPeerGuard
import ru.anisimov.keenwg.domain.normalizePeerName
import ru.anisimov.keenwg.ui.components.ObservedTimeline
import ru.anisimov.keenwg.ui.components.SessionRail
import ru.anisimov.keenwg.ui.components.StatusNotice
import ru.anisimov.keenwg.ui.peers.peerStatusLabel
import ru.anisimov.keenwg.ui.theme.MonoLabel
import ru.anisimov.keenwg.ui.util.QrImage
import ru.anisimov.keenwg.ui.util.bytesLabel
import ru.anisimov.keenwg.ui.util.durationLabel
import ru.anisimov.keenwg.ui.util.shareConf
import ru.anisimov.keenwg.domain.model.AccessExpiry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeerDetailScreen(
    pub: String,
    onBack: () -> Unit,
    onNavigateToPeer: (String) -> Unit = {},
    writable: Boolean = true,
    vm: PeerDetailViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val selfGuard = remember { SelfPeerGuard() }
    var showRename by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRotateConfirm by remember { mutableStateOf(false) }
    var showTechnical by remember { mutableStateOf(false) }
    var showDanger by remember { mutableStateOf(false) }
    var showSelfBlocked by remember { mutableStateOf(false) }
    var safetyCheckInProgress by remember { mutableStateOf(false) }

    LaunchedEffect(pub, lifecycle, vm) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val refreshJob = vm.startForegroundRefresh(pub)
            try {
                refreshJob.join()
            } finally {
                refreshJob.cancel()
            }
        }
    }
    LaunchedEffect(vm) {
        vm.effects.collect { effect ->
            when (effect) {
                is PeerDetailEffect.NavigateToPeer -> {
                    onNavigateToPeer(effect.newPublicKey)
                    vm.acknowledgeNavigation(effect.newPublicKey)
                }
            }
        }
    }

    fun runIfSafe(peer: Peer, action: () -> Job) {
        if (safetyCheckInProgress) return
        safetyCheckInProgress = true
        scope.launch {
            try {
                if (selfGuard.blocks(peer)) showSelfBlocked = true else action().join()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbar.showSnackbar(context.getString(R.string.self_peer_check_failed))
            } finally {
                safetyCheckInProgress = false
            }
        }
    }

    val peer = state.peer
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        peer?.name?.ifBlank { stringResource(R.string.access_default_name) } ?: stringResource(R.string.access_default_name),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    ru.anisimov.keenwg.ui.components.KeenRefreshAction(
                        { vm.load(pub); vm.refreshStats(pub) }, state.initialLoading || state.refreshing,
                        stringResource(R.string.access_refresh_description), state.operation == null && !safetyCheckInProgress,
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { contentPadding ->
        when {
            state.initialLoading && peer == null -> LoadingDetail(Modifier.padding(contentPadding))
            peer == null -> MissingDetail(
                modifier = Modifier.padding(contentPadding),
                notFound = state.notFound,
                message = state.loadErrorResource?.let { stringResource(it) },
                onBack = onBack,
                onRetry = { vm.load(pub) },
            )
            else -> Column(
                modifier = Modifier
                    .padding(contentPadding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                .padding(horizontal = KeenSpacing.screen, vertical = KeenSpacing.group),
                verticalArrangement = Arrangement.spacedBy(KeenScale.dp14),
            ) {
                if (!writable) {
                    StatusNotice(
                        title = stringResource(R.string.access_read_only_title),
                        detail = stringResource(R.string.access_read_only_detail),
                    )
                }
                state.refreshErrorResource?.let {
                    StatusNotice(stringResource(R.string.ui_peerdetailscreen_b9f61453dd), detail = stringResource(it), isError = true)
                }
                PeerStatusHero(peer = peer, stats = state.stats)
                state.accessPolicy?.let { policy ->
                    StatusNotice(
                        title = stringResource(R.string.access_managed_policy),
                        detail = stringResource(R.string.access_policy_summary, policy.allowedNetworks.joinToString(), policy.dnsServers.joinToString().ifBlank { "—" }),
                    )
                    if (policy.expiryAt(state.observedAtEpochSeconds) == AccessExpiry.EXPIRED_REQUIRES_ACTION) {
                        StatusNotice(stringResource(R.string.access_expired_title), detail = stringResource(R.string.access_expired_detail), isError = true)
                    }
                }
                if (state.historySuppressed) {
                    StatusNotice(stringResource(R.string.access_history_disabled_title), detail = stringResource(R.string.access_history_disabled_detail))
                } else {
                    HistorySection(
                        state = state,
                        onSelectRange = { vm.selectRange(pub, it) },
                        onRetry = { vm.refreshStats(pub) },
                    )
                }
                ConfigurationSection(
                    hasOperation = state.operation != null || safetyCheckInProgress,
                    canRename = writable,
                    onShowConf = { vm.showConf(pub) },
                    onRename = { showRename = true },
                )
                if (writable) {
                    CurrentManagementSection(
                        peer = peer,
                        busy = state.operation != null || safetyCheckInProgress,
                        onToggle = {
                            if (peer.enabled) runIfSafe(peer) { vm.setEnabled(pub, false) }
                            else vm.setEnabled(pub, true)
                        },
                    )
                }
                ExpandableTechnical(
                    expanded = showTechnical,
                    onToggle = { showTechnical = !showTechnical },
                    peer = peer,
                )
                if (writable) {
                    DangerZone(
                        expanded = showDanger,
                        onToggle = { showDanger = !showDanger },
                        busy = state.operation != null || safetyCheckInProgress,
                        onRotate = { showRotateConfirm = true },
                        onDelete = { showDeleteConfirm = true },
                    )
                }
                Spacer(Modifier.height(KeenSpacing.screen))
            }
        }
    }

    if (state.showPublicSettings && peer != null) {
        AlertDialog(
            onDismissRequest = vm::clearConf,
            title = { Text(stringResource(R.string.peer_configuration_title, peer.name)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(KeenSpacing.group)) {
                    TechnicalLine(stringResource(R.string.peer_technical_ip), peer.ip ?: stringResource(R.string.access_ip_unassigned))
                    TechnicalLine(stringResource(R.string.peer_technical_public_key), peer.publicKey)
                    val policy = state.accessPolicy
                    Text(if (policy == null) stringResource(R.string.wg_local_policy)
                        else stringResource(R.string.access_policy_summary, policy.allowedNetworks.joinToString(), policy.dnsServers.joinToString().ifBlank { "—" }))
                    Text(stringResource(R.string.wg_public_only), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = vm::clearConf) { Text(stringResource(R.string.wg_ok)) } },
        )
    }
    state.conf?.let { conf ->
        AlertDialog(
            onDismissRequest = vm::clearConf,
            title = { Text(stringResource(R.string.peer_configuration_title, peer?.name.orEmpty())) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(KeenSpacing.group)) {
                    Surface(color = androidx.compose.ui.graphics.Color.White, shape = MaterialTheme.shapes.medium) {
                        QrImage(conf, Modifier.padding(KeenScale.dp10).size(KeenScale.dp240), stringResource(R.string.qr_code_description))
                    }
                    Text(
                        stringResource(R.string.qr_private_key_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { shareConf(context, peer?.name ?: "wireguard-access", conf) }) {
                    Icon(Icons.Outlined.Share, contentDescription = null)
                    Text(stringResource(R.string.ui_peerdetailscreen_62bb18ef10))
                }
            },
            dismissButton = { TextButton(onClick = vm::clearConf) { Text(stringResource(R.string.ui_peerdetailscreen_a7a4033657)) } },
        )
    }

    if (showRename && peer != null && writable) {
        var newName by remember(peer.publicKey) { mutableStateOf(peer.name) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text(stringResource(R.string.ui_peerdetailscreen_a6a6b0ec07)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(stringResource(R.string.ui_peerdetailscreen_04e6a146c0)) },
                        singleLine = true,
                    )
                    if (newName.isNotBlank()) {
                    Text(stringResource(R.string.peer_router_name, normalizePeerName(newName)), style = MonoLabel)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank() && state.operation == null,
                    onClick = {
                        vm.rename(pub, normalizePeerName(newName))
                        showRename = false
                    },
                ) { Text(stringResource(R.string.ui_peerdetailscreen_b4d30cae52)) }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text(stringResource(R.string.ui_peerdetailscreen_8fbe9b75cb)) } },
        )
    }

    if (showDeleteConfirm && peer != null && writable) {
        AlertDialog(
            onDismissRequest = { if (state.operation == null) showDeleteConfirm = false },
            title = { Text(stringResource(R.string.peer_delete_title, peer.name)) },
            text = { Text(stringResource(R.string.ui_peerdetailscreen_cc88e1de5c)) },
            confirmButton = {
                TextButton(
                    enabled = state.operation == null,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showDeleteConfirm = false
                        runIfSafe(peer) { vm.delete(pub, onBack) }
                    },
                ) { Text(stringResource(R.string.ui_peerdetailscreen_11b30800ac)) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.ui_peerdetailscreen_8fbe9b75cb)) } },
        )
    }

    if (showRotateConfirm && peer != null && writable) {
        AlertDialog(
            onDismissRequest = { if (state.operation == null) showRotateConfirm = false },
            title = { Text(stringResource(R.string.ui_peerdetailscreen_09d07af144)) },
            text = {
                Text(stringResource(R.string.ui_peerdetailscreen_cd9088fc7d))
            },
            confirmButton = {
                TextButton(
                    enabled = state.operation == null,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showRotateConfirm = false
                        runIfSafe(peer) { vm.regenerate(pub) }
                    },
                ) { Text(stringResource(R.string.ui_peerdetailscreen_361a991268)) }
            },
            dismissButton = { TextButton(onClick = { showRotateConfirm = false }) { Text(stringResource(R.string.ui_peerdetailscreen_8fbe9b75cb)) } },
        )
    }

    if (showSelfBlocked) {
        AlertDialog(
            onDismissRequest = { showSelfBlocked = false },
            title = { Text(stringResource(R.string.ui_peerdetailscreen_22d7f3b33c)) },
            text = { Text(stringResource(R.string.self_peer_block_message)) },
            confirmButton = { TextButton(onClick = { showSelfBlocked = false }) { Text(stringResource(R.string.ui_peerdetailscreen_e2ce86b38f)) } },
        )
    }
}

@Composable
private fun PeerStatusHero(peer: Peer, stats: PeerStats?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (peer.online && peer.enabled) MaterialTheme.colorScheme.tertiaryContainer
            else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Row(Modifier.fillMaxWidth().padding(KeenSpacing.item), verticalAlignment = Alignment.CenterVertically) {
            SessionRail(peer.online, peer.enabled, Modifier.height(KeenScale.dp64))
            Column(Modifier.weight(1f).padding(start = KeenScale.dp14)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KeenScale.dp7)) {
                    Icon(
                        if (peer.online && peer.enabled) Icons.Outlined.Wifi else Icons.Outlined.WifiOff,
                        contentDescription = null,
                        tint = if (peer.online && peer.enabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                    )
                    Text(peerStatusLabel(peer), style = MaterialTheme.typography.titleLarge)
                }
                Text(peer.ip ?: stringResource(R.string.ui_peerdetailscreen_c83580eaa5), style = MonoLabel, modifier = Modifier.padding(top = KeenSpacing.tight))
                stats?.lastOnlineAt?.let {
                    Text(
                        stringResource(R.string.peer_last_observed, timestampLabel(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = KeenScale.dp5),
                    )
                }
            }
        }
    }
}

@Composable
private fun HistorySection(
    state: PeerDetailUiState,
    onSelectRange: (PeerHistoryRange) -> Unit,
    onRetry: () -> Unit,
) {
    val historyErrorDetail = state.historyError?.let { historyErrorDetail(it) }
    Column(verticalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ui_peerdetailscreen_45451fbf75), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.peer_history_gaps_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.historyLastUpdated?.let {
                    Text(
                        stringResource(R.string.peer_history_updated_at, timestampLabel(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Box(Modifier.size(KeenSpacing.screen), contentAlignment = Alignment.Center) {
                if (state.historyRefreshing) CircularProgressIndicator(Modifier.size(KeenSpacing.screen), strokeWidth = KeenScale.dp2)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
            RangeChip(stringResource(R.string.history_range_day), PeerHistoryRange.DAY, state.selectedRange, onSelectRange)
            RangeChip(stringResource(R.string.history_range_week), PeerHistoryRange.WEEK, state.selectedRange, onSelectRange)
            RangeChip(stringResource(R.string.history_range_month), PeerHistoryRange.MONTH, state.selectedRange, onSelectRange)
        }
        when {
            state.historyLoading && state.stats == null -> Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
                    Text(stringResource(R.string.ui_peerdetailscreen_efb18c179d))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            state.stats != null -> StatsContent(state.stats)
            state.historyError != null -> Column(verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                StatusNotice(
                    title = stringResource(R.string.ui_peerdetailscreen_a9d6061f62),
                    detail = requireNotNull(historyErrorDetail),
                )
                TextButton(onClick = onRetry, enabled = !state.historyRefreshing) {
                    Text(stringResource(R.string.ui_peerdetailscreen_298e41327f))
                }
            }
            else -> StatusNotice(
                title = stringResource(R.string.ui_peerdetailscreen_b2a7ed60d8),
                detail = stringResource(R.string.ui_peerdetailscreen_1bacf422f8),
            )
        }
        if (state.historyError != null && state.stats != null) {
            StatusNotice(
                title = stringResource(R.string.ui_peerdetailscreen_8fb994bbd9),
                detail = requireNotNull(historyErrorDetail),
            )
        }
    }
}

@Composable
private fun historyErrorDetail(error: PeerHistoryError): String = stringResource(
    when (error) {
        PeerHistoryError.PROTECTED_ACCESS_REQUIRED -> R.string.peer_history_protected_access_required
        PeerHistoryError.UPDATE_COMPONENT -> R.string.peer_history_update_component
        PeerHistoryError.RECONNECT -> R.string.peer_history_reconnect
        PeerHistoryError.UNSUPPORTED_RESPONSE -> R.string.peer_history_unsupported_response
        PeerHistoryError.UNAVAILABLE -> R.string.peer_history_unavailable
    },
)

@Composable
private fun RangeChip(
    label: String,
    range: PeerHistoryRange,
    selected: PeerHistoryRange,
    onSelect: (PeerHistoryRange) -> Unit,
) {
    FilterChip(
        selected = range == selected,
        onClick = { onSelect(range) },
        label = { Text(label) },
        modifier = Modifier.height(KeenSize.touch),
    )
}

@Composable
private fun StatsContent(stats: PeerStats) {
    Column(verticalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
                ObservedTimeline(stats)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(timestampLabel(stats.from), style = MaterialTheme.typography.labelMedium)
                    Text(timestampLabel(stats.to), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (stats.observedSeconds == 0L) {
            StatusNotice(
                title = stringResource(R.string.ui_peerdetailscreen_799c93f90e),
                detail = stringResource(R.string.ui_peerdetailscreen_d55799ca33),
            )
        } else if (stats.coverageRatio < 0.95) {
            StatusNotice(
            title = stringResource(R.string.history_coverage, (stats.coverageRatio * 100).roundToInt()),
                detail = stringResource(R.string.ui_peerdetailscreen_d4641f3f0b),
            )
        }
        if (stats.counterResets > 0) {
            StatusNotice(
                title = stringResource(R.string.ui_peerdetailscreen_9ea0599235),
                detail = stringResource(R.string.history_counter_resets, stats.counterResets),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
            MetricCard(stringResource(R.string.peer_metric_online), durationLabel(stats.onlineSeconds), Modifier.weight(1f))
            MetricCard(stringResource(R.string.peer_metric_coverage), "${(stats.coverageRatio * 100).roundToInt()}%", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
            MetricCard(stringResource(R.string.peer_metric_received), bytesLabel(stats.clientDownloadBytes), Modifier.weight(1f))
            MetricCard(stringResource(R.string.peer_metric_sent), bytesLabel(stats.clientUploadBytes), Modifier.weight(1f))
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.fillMaxWidth().padding(KeenScale.dp14)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = KeenScale.dp5))
        }
    }
}

@Composable
private fun ConfigurationSection(hasOperation: Boolean, canRename: Boolean, onShowConf: () -> Unit, onRename: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
            Text(stringResource(R.string.ui_peerdetailscreen_f67a185fb3), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.access_configuration_helper),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onShowConf, enabled = !hasOperation, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.wg_params))
            }
            if (canRename) {
                TextButton(onClick = onRename, enabled = !hasOperation, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Edit, contentDescription = null)
                    Text(stringResource(R.string.ui_peerdetailscreen_2b30c7105c))
                }
            }
        }
    }
}

@Composable
private fun CurrentManagementSection(peer: Peer, busy: Boolean, onToggle: () -> Unit) {
    OutlinedButton(
        onClick = onToggle,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(KeenScale.dp52),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(KeenSpacing.card), strokeWidth = KeenScale.dp2)
        else Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null)
        Text(if (peer.enabled) stringResource(R.string.ui_peerdetailscreen_3d48738ce8) else stringResource(R.string.ui_peerdetailscreen_8121f6f155))
    }
}

@Composable
private fun ExpandableTechnical(expanded: Boolean, onToggle: () -> Unit, peer: Peer) {
    Card(Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.fillMaxWidth()) {
            TextButton(onClick = onToggle, modifier = Modifier.fillMaxWidth().padding(horizontal = KeenScale.dp6)) {
                Text(stringResource(R.string.ui_peerdetailscreen_cb1ec12927), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
            }
            if (expanded) {
                Column(Modifier.padding(start = KeenSpacing.item, end = KeenSpacing.screen, bottom = KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                    TechnicalLine(stringResource(R.string.peer_technical_ip), peer.ip ?: stringResource(R.string.access_ip_unassigned))
                    TechnicalLine(stringResource(R.string.peer_technical_public_key), peer.publicKey)
                    TechnicalLine(stringResource(R.string.peer_technical_state), peerStatusLabel(peer))
                    TechnicalLine(stringResource(R.string.peer_technical_received), bytesLabel(peer.clientDownloadBytes))
                    TechnicalLine(stringResource(R.string.peer_technical_sent), bytesLabel(peer.clientUploadBytes))
                }
            }
        }
    }
}

@Composable
private fun TechnicalLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoLabel, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DangerZone(
    expanded: Boolean,
    onToggle: () -> Unit,
    busy: Boolean,
    onRotate: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.fillMaxWidth()) {
            TextButton(
                onClick = onToggle,
                modifier = Modifier.fillMaxWidth().padding(horizontal = KeenScale.dp6),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
            ) {
                Text(stringResource(R.string.ui_peerdetailscreen_f173ac574b), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
            }
            if (expanded) {
                Column(Modifier.padding(start = KeenSpacing.item, end = KeenSpacing.screen, bottom = KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenScale.dp10)) {
                    Text(
                        stringResource(R.string.access_danger_helper),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = onRotate, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Key, contentDescription = null)
                        Text(stringResource(R.string.ui_peerdetailscreen_ce0569c6db))
                    }
                    Button(
                        onClick = onDelete,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Icon(Icons.Outlined.DeleteForever, contentDescription = null)
                        Text(stringResource(R.string.ui_peerdetailscreen_eaf03570b0))
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingDetail(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(KeenSpacing.group)) {
            CircularProgressIndicator()
            Text(stringResource(R.string.ui_peerdetailscreen_666b4235cf))
        }
    }
}

@Composable
private fun MissingDetail(
    modifier: Modifier,
    notFound: Boolean,
    message: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        modifier.fillMaxSize().padding(KeenSpacing.section),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StatusNotice(
            title = if (notFound) stringResource(R.string.ui_peerdetailscreen_e6ee0dd136) else stringResource(R.string.ui_peerdetailscreen_d263fe2576),
            detail = if (notFound) stringResource(R.string.ui_peerdetailscreen_38af38c89c) else message,
            isError = !notFound,
        )
        if (!notFound) Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().padding(top = KeenScale.dp14)) { Text(stringResource(R.string.ui_peerdetailscreen_5189135a61)) }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_peerdetailscreen_59df144dcc)) }
    }
}

private fun timestampLabel(epochSeconds: Long): String =
    SimpleDateFormat("dd.MM, HH:mm", Locale.getDefault()).format(Date(epochSeconds * 1_000L))
