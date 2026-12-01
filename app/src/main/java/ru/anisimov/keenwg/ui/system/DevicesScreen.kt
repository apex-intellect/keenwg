package ru.anisimov.keenwg.ui.system

import ru.anisimov.keenwg.ui.theme.KeenScale

import ru.anisimov.keenwg.ui.theme.KeenSpacing

import ru.anisimov.keenwg.ui.theme.ContinuousShape
import ru.anisimov.keenwg.ui.theme.KeenRadius

import ru.anisimov.keenwg.R

import androidx.compose.ui.res.stringResource

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import ru.anisimov.keenwg.ui.components.KeenTextButton as TextButton
import ru.anisimov.keenwg.ui.components.KeenTopAppBar as TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import ru.anisimov.keenwg.data.companion.CapabilityAccess
import ru.anisimov.keenwg.data.companion.DeviceScope
import ru.anisimov.keenwg.ui.components.StatusNotice
import ru.anisimov.keenwg.ui.theme.MonoLabel
import ru.anisimov.keenwg.ui.util.QrImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    onBack: () -> Unit,
    vm: DevicesViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.refresh() }
    state.offer?.let { offer ->
        LaunchedEffect(offer.id, offer.expiresAt) {
            val wait = offer.expiresAt.toEpochMilli() - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            vm.expireOfferIfNeeded()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ui_devicesscreen_b960d16efb)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ui_devicesscreen_1a9fb1f3cf))
                    }
                },
                actions = {
                    ru.anisimov.keenwg.ui.components.KeenRefreshAction(
                        { vm.refresh() }, state.loading, stringResource(R.string.ui_devicesscreen_603e460bf5), !state.busy,
                    )
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = KeenSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(KeenSpacing.group),
        ) {
            item { Spacer(Modifier.height(KeenScale.dp2)) }
            item { CompanionStatusCard(state) }
            state.errorResource?.let { errorResource ->
                item { StatusNotice(stringResource(R.string.ui_devicesscreen_87f1858048), detail = stringResource(errorResource), isError = true) }
            }
            state.messageResource?.let { messageResource -> item { StatusNotice(stringResource(messageResource)) } }
            if (state.loading && state.companionVersion.isBlank()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(KeenScale.dp32), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (state.access == CapabilityAccess.NONE) {
                item { StatusNotice(stringResource(R.string.ui_devicesscreen_9e572dd462), detail = stringResource(R.string.ui_devicesscreen_10e47c4114)) }
            } else {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.ui_devicesscreen_25bc483d04), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text("${state.devices.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(state.devices, key = DeviceItem::id) { device -> DeviceCard(device, state.access == CapabilityAccess.WRITE && !state.busy && !state.loading, vm::requestRevoke) }
                if (state.access == CapabilityAccess.WRITE) {
                    item {
                        Button(
                            onClick = vm::createViewerOffer,
                            enabled = !state.busy && !state.loading && state.offer == null,
                            modifier = Modifier.fillMaxWidth().height(KeenScale.dp54),
                            shape = ContinuousShape(KeenRadius.card),
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null)
                            Text(stringResource(R.string.ui_devicesscreen_1425e75173))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(KeenSpacing.screen)) }
        }
    }

    state.offer?.let { offer -> PairingOfferDialog(offer, state.busy, vm::dismissOffer) }
    state.revokeConfirmation?.let { confirmation ->
        RevokeDialog(confirmation, state.busy, vm::cancelRevoke, vm::confirmRevoke)
    }
}

@Composable
private fun CompanionStatusCard(state: DevicesUiState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousShape(KeenRadius.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(KeenSpacing.screen), verticalArrangement = Arrangement.spacedBy(KeenSpacing.group)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(KeenScale.dp44).clip(RoundedCornerShape(KeenScale.dp15)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                Column(Modifier.padding(start = KeenSpacing.group).weight(1f)) {
                    Text(stringResource(R.string.system_connection_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.devices_api_label, stringResource(state.apiStateResource)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            StatusRow(stringResource(R.string.devices_status_version), state.companionVersion.ifBlank { "—" })
            StatusRow("TLS pin", if (state.pinSuffix.isBlank()) "—" else "…${state.pinSuffix}", mono = true)
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = if (mono) MonoLabel else MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DeviceCard(device: DeviceItem, canRevoke: Boolean, onRevoke: (String) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousShape(KeenRadius.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.fillMaxWidth().padding(KeenSpacing.item), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(KeenScale.dp28))
            Column(Modifier.padding(horizontal = KeenScale.dp13).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(device.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (device.current) {
                        Surface(
                            modifier = Modifier.padding(start = KeenSpacing.inline),
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) { Text(stringResource(R.string.ui_devicesscreen_153c990b62), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = KeenSpacing.inline, vertical = KeenSpacing.tight)) }
                    }
                }
                Text(scopeLabel(device.scope), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            device.lastUsed?.let { Text(stringResource(R.string.device_last_activity, it), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
            }
            if (canRevoke) {
                IconButton(onClick = { onRevoke(device.id) }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.ui_devicesscreen_de1aec86ab), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun PairingOfferDialog(offer: VisiblePairingOffer, busy: Boolean, onDismiss: () -> Unit) {
    SecureWindowEffect()
    BackHandler(enabled = !busy, onBack = onDismiss)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.ui_devicesscreen_d41e207576)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(KeenSpacing.group)) {
                QrImage(
                    text = offer.qrPayload,
                    contentDescription = stringResource(R.string.ui_devicesscreen_27e38db9bc),
                    modifier = Modifier.fillMaxWidth().clip(ContinuousShape(KeenRadius.card)),
                )
                Text(stringResource(R.string.ui_devicesscreen_07d098a986), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { OutlinedButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.ui_devicesscreen_c90de22043)) } },
    )
}

@Composable
private fun RevokeDialog(confirmation: RevokeConfirmation, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val current = confirmation.device.current
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (current && confirmation.finalWarning) stringResource(R.string.ui_devicesscreen_fb921ce49a) else stringResource(R.string.ui_devicesscreen_f6612bd9f1)) },
        text = {
            Text(
                when {
                    current && confirmation.finalWarning -> stringResource(R.string.devices_revoke_current_final)
                    current -> stringResource(R.string.devices_revoke_current_first)
                    else -> stringResource(R.string.devices_revoke_other, confirmation.device.label)
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !busy) {
                Text(if (current && !confirmation.finalWarning) stringResource(R.string.ui_devicesscreen_a42aee58d6) else stringResource(R.string.ui_devicesscreen_b66927e0fc), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.ui_devicesscreen_8fbe9b75cb)) } },
    )
}

@Composable
private fun SecureWindowEffect() {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity) {
        val wasSecure = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (!wasSecure) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun scopeLabel(scope: DeviceScope) = stringResource(
    when (scope) {
        DeviceScope.OWNER -> R.string.devices_scope_owner
        DeviceScope.OPERATOR -> R.string.devices_scope_operator
        DeviceScope.VIEWER -> R.string.devices_scope_viewer
    },
)
