package ru.anisimov.keenwg.ui.about

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.*
import ru.anisimov.keenwg.BuildConfig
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
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    var available by remember { mutableStateOf<String?>(null) }
    fun open(url: String) {
        message = 0
        runCatching { uri.openUri(url) }.onFailure { message = R.string.update_browser }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME,
                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val version = available
            KeenTextButton(modifier = Modifier.weight(1.7f, fill = false), enabled = !busy, onClick = {
                if (version != null) open(apkLink(version))
                else {
                    busy = true
                    message = 0
                    scope.launch {
                        try {
                            available = check()
                            if (available == null) message = R.string.update_latest
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { message = updateError(e) }
                        finally { busy = false }
                    }
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(KeenSpacing.section), strokeWidth = KeenScale.dp2)
                else Text(if (version == null) stringResource(R.string.update_check) else stringResource(R.string.update_download, version))
            }
        }
        if (message != 0) {
            Text(stringResource(message), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (message != R.string.update_latest) {
                KeenOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { open("$releases/latest") }) {
                    Text(stringResource(R.string.update_manual))
                }
            }
        }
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
