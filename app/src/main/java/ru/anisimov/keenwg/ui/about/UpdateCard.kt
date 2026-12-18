package ru.anisimov.keenwg.ui.about

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.*
import ru.anisimov.keenwg.R
import ru.anisimov.keenwg.ui.components.*
import ru.anisimov.keenwg.ui.theme.*

@Composable
internal fun UpdateCard() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(context.newsPrefs().getBoolean("enabled", false)) }
    var blocked by remember { mutableStateOf(enabled && !context.notificationsReady()) }
    fun schedule(on: Boolean) {
        blocked = !runCatching { context.scheduleNews(on) }.getOrDefault(false)
        enabled = context.newsPrefs().getBoolean("enabled", false)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) schedule(true) else blocked = true
    }
    val title = stringResource(R.string.update_notify)
    KeenGlassSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(KeenSpacing.item), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
            Text(stringResource(R.string.update_title), style = MaterialTheme.typography.titleMedium)
            AppUpdateAction()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f))
                Switch(enabled, { on ->
                    if (on && Build.VERSION.SDK_INT >= 33 && !context.notificationsReady()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else schedule(on)
                }, Modifier.semantics { contentDescription = title })
            }
            Text(stringResource(if (blocked) R.string.update_permission else R.string.update_detail),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun AppUpdateAction(check: suspend () -> String? = ::checkLatest) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    var available by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var explain by rememberSaveable { mutableStateOf(false) }
    val install by NativeUpdate.state.collectAsStateWithLifecycle()
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val version = permissionVersion
        permissionVersion = null
        if (version != null && context.packageManager.canRequestPackageInstalls()) {
            message = 0
            NativeUpdate.start(context, version)
        } else message = R.string.update_allow_source
    }
    install.confirm?.let { intent ->
        LifecycleResumeEffect(intent) {
            NativeUpdate.showConfirmation(context, intent)
            onPauseOrDispose { }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(KeenSpacing.inline)) {
        if (install.downloading || install.session != null) {
            InstallProgress(install, NativeUpdate::cancel)
        } else {
            val version = available
            KeenButton(modifier = Modifier.fillMaxWidth(), enabled = !checking && permissionVersion == null, onClick = {
                message = 0
                if (version != null) {
                    if (context.packageManager.canRequestPackageInstalls()) NativeUpdate.start(context, version)
                    else explain = true
                } else {
                    checking = true
                    scope.launch {
                        try {
                            available = check()
                            if (available == null) message = R.string.update_latest
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { message = updateError(e) }
                        finally { checking = false }
                    }
                }
            }) {
                if (checking) CircularProgressIndicator(Modifier.size(KeenSpacing.section),
                    color = MaterialTheme.colorScheme.onPrimary, strokeWidth = KeenScale.dp2)
                else Text(if (version == null) stringResource(R.string.update_check) else stringResource(R.string.update_download, version))
            }
            val notice = if (message != 0) message else install.message
            if (notice != 0 && !checking) {
                Text(stringResource(notice), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (notice !in listOf(R.string.update_latest, R.string.update_cancelled, R.string.update_invalid_apk)) {
                    KeenOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        runCatching { uri.openUri("$releases/latest") }.onFailure { message = R.string.update_browser }
                    }) { Text(stringResource(R.string.update_manual)) }
                }
            }
        }
    }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text(stringResource(R.string.update_title)) },
        text = { Text(stringResource(R.string.update_explain_source)) },
        confirmButton = { KeenTextButton(onClick = {
            explain = false
            permissionVersion = available
            try {
                settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)))
            } catch (_: Exception) {
                permissionVersion = null
                message = R.string.update_allow_source
            }
        }) { Text(stringResource(R.string.update_open_settings)) } },
        dismissButton = { KeenTextButton(onClick = { explain = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
internal fun InstallProgress(state: InstallState, cancel: () -> Unit) {
    val title = when {
        state.session != null -> stringResource(R.string.update_confirm)
        state.percent == 100 -> stringResource(R.string.update_verifying)
        state.percent < 0 -> stringResource(R.string.update_downloading)
        else -> stringResource(R.string.update_progress, state.percent)
    }
    Text(title, style = MaterialTheme.typography.bodyMedium)
    if (state.downloading) {
        if (state.percent in 0..99) LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(Modifier.fillMaxWidth())
        KeenTextButton(onClick = cancel) { Text(stringResource(R.string.common_cancel)) }
    }
}

internal fun updateError(error: Exception): Int = when (error) {
    is UpdateHttpError -> when {
        error.limited -> R.string.update_limited
        error.code == 403 -> R.string.update_forbidden
        else -> R.string.update_server
    }
    is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> R.string.update_timeout
    is javax.net.ssl.SSLException -> R.string.update_tls
    is java.io.IOException -> R.string.update_network
    else -> R.string.update_error
}
