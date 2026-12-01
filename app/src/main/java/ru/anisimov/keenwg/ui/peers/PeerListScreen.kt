package ru.anisimov.keenwg.ui.peers

import ru.anisimov.keenwg.ui.navigation.LocalKeenBottomClearance
import ru.anisimov.keenwg.ui.navigation.KeenBackdrop
import ru.anisimov.keenwg.ui.navigation.keenBackdropSource
import ru.anisimov.keenwg.ui.components.KeenGlassButton
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

import ru.anisimov.keenwg.ui.theme.KeenScale

import ru.anisimov.keenwg.ui.theme.KeenSize

import ru.anisimov.keenwg.ui.theme.KeenSpacing

import ru.anisimov.keenwg.ui.theme.ContinuousShape
import ru.anisimov.keenwg.ui.theme.KeenRadius

import ru.anisimov.keenwg.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.AlertDialog
import ru.anisimov.keenwg.ui.components.KeenButton as Button
import ru.anisimov.keenwg.ui.components.KeenCard as Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.anisimov.keenwg.domain.model.HandshakeKind
import ru.anisimov.keenwg.domain.model.Peer
import ru.anisimov.keenwg.ui.SelfPeerGuard
import ru.anisimov.keenwg.ui.components.SessionRail
import ru.anisimov.keenwg.ui.components.StatusNotice
import ru.anisimov.keenwg.ui.theme.MonoLabel
import ru.anisimov.keenwg.ui.util.bytesLabel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeerListScreen(
    onSettings: () -> Unit,
    onAdd: () -> Unit,
    onPeer: (String) -> Unit,
    writable: Boolean = true,
    vm: PeerListViewModel = viewModel(),
) {
    val newAccessLabel = stringResource(R.string.ui_peerlistscreen_d820ccbe3d)
    val contentLayer = rememberGraphicsLayer()
    val addButtonBackdrop = remember(contentLayer) { KeenBackdrop(contentLayer) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val selfGuard = remember { SelfPeerGuard() }
    var blockedPeer by remember { mutableStateOf<Peer?>(null) }
    var selfKeys by remember { mutableStateOf(emptySet<String>()) }
    var safetyBusyKeys by remember { mutableStateOf(emptySet<String>()) }
    val refreshErrorText = state.refreshError?.let { peerListErrorText(it) }

    LaunchedEffect(lifecycle, vm) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val refreshJob = vm.startForegroundRefresh()
            try {
                refreshJob.join()
            } finally {
                refreshJob.cancel()
            }
        }
    }
    LaunchedEffect(state.refreshError, refreshErrorText) {
        if (state.peers.isNotEmpty()) refreshErrorText?.let { snackbar.showSnackbar(it) }
    }
    LaunchedEffect(state.peers, state.lastUpdated) {
        selfKeys = runCatching { selfGuard.unsafeKeys(state.peers) }.getOrDefault(emptySet())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.access_title))
                        Text(
                            stringResource(R.string.access_subtitle),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = vm::refresh, enabled = !state.initialLoading) {
                        Icon(Icons.Outlined.Refresh, stringResource(R.string.access_refresh_description))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = LocalKeenBottomClearance.current)) },
        floatingActionButton = {
            if (writable) {
                KeenGlassButton(
                    label = newAccessLabel,
                    onClick = onAdd,
                    modifier = Modifier.padding(bottom = LocalKeenBottomClearance.current).semantics { contentDescription = newAccessLabel },
                    backdrop = addButtonBackdrop,
                )
            }
        },
    ) { contentPadding ->
        Box(Modifier.padding(contentPadding).fillMaxSize().keenBackdropSource(addButtonBackdrop)
            .background(MaterialTheme.colorScheme.background)) {
            when {
                state.initialLoading -> PeerListSkeleton()
                state.peers.isEmpty() && state.refreshError != null -> InitialLoadError(
                    message = refreshErrorText.orEmpty(),
                    onRetry = vm::refresh,
                    onSettings = onSettings,
                )
                state.peers.isEmpty() -> EmptyPeers(writable = writable, onAdd = onAdd)
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = KeenSpacing.screen, top = KeenSpacing.inline, end = KeenSpacing.screen, bottom = LocalKeenBottomClearance.current + KeenScale.dp104),
                    verticalArrangement = Arrangement.spacedBy(KeenScale.dp10),
                ) {
                    if (!writable) item {
                        StatusNotice(
                            title = stringResource(R.string.access_read_only_title),
                            detail = stringResource(R.string.access_read_only_detail),
                        )
                    }
                    item {
                        RouterFreshnessCard(state)
                    }
                    items(state.peers, key = Peer::publicKey) { peer ->
                        PeerRow(
                            peer = peer,
                            writable = writable,
                            isSelf = peer.publicKey in selfKeys,
                            busy = peer.publicKey in state.busyKeys || peer.publicKey in safetyBusyKeys,
                            onClick = { onPeer(peer.publicKey) },
                            onSetEnabled = { enabled ->
                                if (enabled) {
                                    vm.setEnabled(peer.publicKey, true)
                                } else {
                                    scope.launch {
                                        if (peer.publicKey in safetyBusyKeys) return@launch
                                        safetyBusyKeys = safetyBusyKeys + peer.publicKey
                                        try {
                                            if (selfGuard.blocks(peer)) blockedPeer = peer
                                            else vm.setEnabled(peer.publicKey, false).join()
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            snackbar.showSnackbar(context.getString(R.string.self_peer_check_failed))
                                        } finally {
                                            safetyBusyKeys = safetyBusyKeys - peer.publicKey
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    blockedPeer?.let { peer ->
        AlertDialog(
            onDismissRequest = { blockedPeer = null },
            title = { Text(stringResource(R.string.ui_peerlistscreen_22d7f3b33c)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                    Text(peer.name.ifBlank { stringResource(R.string.ui_peerlistscreen_53e577f59c) })
                    Text(stringResource(R.string.self_peer_block_message))
                }
            },
            confirmButton = { TextButton(onClick = { blockedPeer = null }) { Text(stringResource(R.string.ui_peerlistscreen_e2ce86b38f)) } },
        )
    }
}

@Composable
private fun RouterFreshnessCard(state: PeerListUiState) {
    val enabled = state.peers.count(Peer::enabled)
    val online = state.peers.count { it.enabled && it.online }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = KeenSpacing.item, vertical = KeenSpacing.group)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(horizontal = KeenScale.dp10)) {
                    Text(stringResource(R.string.peers_online_summary, online, enabled), style = MaterialTheme.typography.titleSmall)
                    Text(
                        updatedAtLabel(state.lastUpdated),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(Modifier.size(KeenSpacing.screen), contentAlignment = Alignment.Center) {
                    if (state.refreshing) CircularProgressIndicator(Modifier.size(KeenSpacing.screen), strokeWidth = KeenScale.dp2)
                }
            }
        }
    }
}

@Composable
private fun PeerRow(
    peer: Peer,
    writable: Boolean,
    isSelf: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
) {
    Card(
        onClick = onClick,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (peer.enabled) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = KeenSpacing.group, top = KeenScale.dp14, end = KeenScale.dp6, bottom = KeenScale.dp14),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SessionRail(peer.online, peer.enabled)
            Column(Modifier.weight(1f).padding(horizontal = KeenSpacing.group)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        peerDisplayName(peer),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isSelf) SelfBadge()
                }
                Row(
                    Modifier.padding(top = KeenSpacing.tight),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(KeenScale.dp5),
                ) {
                    PeerStateIcon(peer)
                    Text(
                        peerStatusLabel(peer),
                        style = MaterialTheme.typography.bodyMedium,
                        color = statusColor(peer),
                    )
                }
                Text(
                    peer.ip ?: stringResource(R.string.access_ip_unassigned),
                    style = MonoLabel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = KeenSpacing.tight),
                )
                if (peer.clientDownloadBytes > 0 || peer.clientUploadBytes > 0) {
                    Text(
                        stringResource(
                            R.string.access_traffic_summary,
                            bytesLabel(peer.clientDownloadBytes),
                            bytesLabel(peer.clientUploadBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = KeenScale.dp3),
                    )
                }
            }
            if (writable) PeerActions(peer = peer, busy = busy, onSetEnabled = onSetEnabled)
        }
    }
}

@Composable
private fun PeerActions(peer: Peer, busy: Boolean, onSetEnabled: (Boolean) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (busy) {
            Box(Modifier.size(KeenSize.touch), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(KeenSpacing.screen), strokeWidth = KeenScale.dp2)
            }
        } else {
            IconButton(onClick = { expanded = true }) {
                Icon(Icons.Outlined.MoreVert, stringResource(R.string.access_peer_actions_description, peerDisplayName(peer)))
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(if (peer.enabled) stringResource(R.string.ui_peerlistscreen_bb5bdd176c) else stringResource(R.string.ui_peerlistscreen_a54eaf3785)) },
                onClick = {
                    expanded = false
                    onSetEnabled(!peer.enabled)
                },
                leadingIcon = { Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun SelfBadge() {
    Surface(
        modifier = Modifier.padding(start = KeenSpacing.inline),
        shape = ContinuousShape(KeenRadius.card),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(stringResource(R.string.ui_peerlistscreen_e15d947af3), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = KeenSpacing.inline, vertical = KeenScale.dp3))
    }
}

@Composable
private fun PeerStateIcon(peer: Peer) {
    val icon = when {
        !peer.enabled -> Icons.Outlined.PowerSettingsNew
        peer.online -> Icons.Outlined.Wifi
        peer.handshake.kind == HandshakeKind.UNKNOWN || peer.handshake.kind == HandshakeKind.INVALID -> Icons.AutoMirrored.Outlined.HelpOutline
        else -> Icons.Outlined.WifiOff
    }
    Icon(icon, contentDescription = null, tint = statusColor(peer), modifier = Modifier.size(KeenScale.dp17))
}

@Composable
private fun statusColor(peer: Peer): Color = when {
    !peer.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
    peer.online -> MaterialTheme.colorScheme.tertiary
    peer.handshake.kind == HandshakeKind.UNKNOWN || peer.handshake.kind == HandshakeKind.INVALID -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> MaterialTheme.colorScheme.secondary
}

@Composable
internal fun peerStatusLabel(peer: Peer): String = when (peerConnectionState(peer)) {
    PeerConnectionState.CONNECTED_NOW -> stringResource(R.string.access_status_connected_now)
    PeerConnectionState.RECENTLY_CONNECTED -> stringResource(R.string.access_status_recently_connected)
    PeerConnectionState.ACCESS_DISABLED -> stringResource(R.string.access_status_disabled)
    PeerConnectionState.NEVER_CONNECTED -> stringResource(R.string.access_status_never_connected)
    PeerConnectionState.NO_CONNECTION_DATA -> stringResource(R.string.access_status_no_data)
}

private fun peerDisplayName(peer: Peer): String = peer.name.ifBlank { peer.publicKey.take(10) + "…" }

@Composable
private fun updatedAtLabel(updatedAt: Long?): String {
    if (updatedAt == null) return stringResource(R.string.peers_never_updated)
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(updatedAt))
    return stringResource(R.string.peers_updated_at, time)
}

@Composable
private fun PeerListSkeleton() {
    Column(
        Modifier.fillMaxSize().padding(KeenSpacing.item),
        verticalArrangement = Arrangement.spacedBy(KeenScale.dp10),
    ) {
        Text(stringResource(R.string.ui_peerlistscreen_762c10f506), style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(Modifier.fillMaxWidth())
        repeat(3) {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(KeenSpacing.item), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = KeenSpacing.tight, height = KeenScale.dp52).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(KeenSpacing.tight)))
                    Column(Modifier.padding(start = KeenSpacing.group), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
                        Box(Modifier.fillMaxWidth(0.55f).height(KeenScale.dp17).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(KeenScale.dp6)))
                        Box(Modifier.fillMaxWidth(0.75f).height(KeenScale.dp13).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(KeenScale.dp6)))
                    }
                }
            }
        }
    }
}

@Composable
private fun InitialLoadError(message: String, onRetry: () -> Unit, onSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(bottom = LocalKeenBottomClearance.current + KeenScale.dp104)
            .verticalScroll(rememberScrollState()).padding(KeenSpacing.section),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StatusNotice(
            title = stringResource(R.string.ui_peerlistscreen_1d09b54809),
            detail = message,
            isError = true,
        )
        Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().padding(top = KeenSpacing.item)) { Text(stringResource(R.string.ui_peerlistscreen_5189135a61)) }
        TextButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_peerlistscreen_7c8ef82d31)) }
    }
}

@Composable
private fun EmptyPeers(writable: Boolean, onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(bottom = LocalKeenBottomClearance.current + if (writable) KeenScale.dp104 else KeenSize.zero)
            .verticalScroll(rememberScrollState()).padding(KeenSpacing.section),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Wifi, contentDescription = null, modifier = Modifier.size(KeenScale.dp40), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.ui_peerlistscreen_b100b551e4), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = KeenSpacing.group))
        Text(
            stringResource(if (writable) R.string.access_empty_detail else R.string.access_empty_read_only_detail),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = KeenScale.dp6),
        )
        if (writable) KeenGlassButton(stringResource(R.string.ui_peerlistscreen_3adaf4bd83), onAdd,
            modifier = Modifier.padding(top = KeenSpacing.card))
    }
}

@Composable
private fun peerListErrorText(error: PeerListError): String = stringResource(
    when (error) {
        PeerListError.UNAVAILABLE -> R.string.access_error_unavailable
        PeerListError.UPDATE_REQUIRED -> R.string.access_error_update_required
        PeerListError.RECONNECT_REQUIRED -> R.string.access_error_reconnect_required
    },
)
