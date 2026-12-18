package ru.anisimov.keenwg.ui.about

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.anisimov.keenwg.R

internal data class InstallState(
    val downloading: Boolean = false,
    val percent: Int = -1,
    val session: Int? = null,
    val confirm: Intent? = null,
    val message: Int = 0,
)

internal object NativeUpdate {
    // Shared across rotations and navigation; no activity or router state is retained.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(InstallState())
    val state = mutable.asStateFlow()
    private var transfer: Job? = null

    fun cancel() { transfer?.cancel() }

    fun start(context: Context, version: String) {
        if (state.value.downloading || state.value.session != null) return
        val app = context.applicationContext
        mutable.value = InstallState(downloading = true)
        transfer = scope.launch {
            var id: Int? = null
            var committed = false
            try {
                val installer = app.packageManager.packageInstaller
                withContext(Dispatchers.IO) {
                    if (currentBuildProvenance(app) != BuildProvenance.OFFICIAL) throw InvalidUpdate()
                    val file = File(app.cacheDir, "keenwg-update.apk")
                    try {
                        downloadVerifiedBytes(file, version, { percent ->
                            mutable.value = InstallState(downloading = true, percent = percent)
                        })
                        ensureActive()
                        app.verifyArchive(file, version)
                        ensureActive()
                        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                            setAppPackageName(app.packageName)
                            setSize(file.length())
                            if (Build.VERSION.SDK_INT >= 31) {
                                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                            }
                        }
                        val sessionId = installer.createSession(params)
                        id = sessionId
                        installer.openSession(sessionId).use { session ->
                            session.openWrite("base.apk", 0, file.length()).use { out ->
                                file.inputStream().use { it.copyTo(out) }
                                session.fsync(out)
                            }
                        }
                    } finally {
                        file.delete()
                    }
                }
                ensureActive()
                val sessionId = requireNotNull(id)
                val result = Intent(app, InstallResultReceiver::class.java).setAction("keenwg.install.$sessionId")
                // PackageInstaller supplies the status extras, so the explicit callback must be mutable.
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val callback = PendingIntent.getBroadcast(app, sessionId, result, flags)
                mutable.value = InstallState(session = sessionId)
                installer.openSession(sessionId).use { it.commit(callback.intentSender) }
                committed = true
            } catch (e: CancellationException) {
                mutable.value = InstallState(message = R.string.update_cancelled)
                throw e
            } catch (e: Exception) {
                val message = when (e) {
                    is InvalidUpdate -> R.string.update_invalid_apk
                    is SecurityException -> R.string.update_allow_source
                    is UpdateHttpError, is java.net.UnknownHostException, is java.net.SocketTimeoutException,
                    is javax.net.ssl.SSLException -> updateError(e)
                    else -> R.string.update_install_failed
                }
                mutable.value = InstallState(message = message)
            } finally {
                if (!committed) id?.let { abandon(app, it) }
            }
        }
    }

    private fun abandon(context: Context, id: Int) {
        runCatching { context.packageManager.packageInstaller.abandonSession(id) }
    }

    fun showConfirmation(context: Context, intent: Intent) {
        val current = state.value
        if (current.confirm !== intent) return
        mutable.value = current.copy(confirm = null)
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            current.session?.let { abandon(context, it) }
            mutable.value = InstallState(message = R.string.update_install_failed)
        }
    }

    @Suppress("DEPRECATION")
    fun result(context: Context, intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (id < 0 || intent.action != "keenwg.install.$id") return
        if (state.value.session != null && id != state.value.session) return
        mutable.value = when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val prompt = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (prompt != null) InstallState(session = id, confirm = prompt)
                else {
                    abandon(context, id)
                    InstallState(message = R.string.update_install_failed)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> InstallState(message = R.string.update_latest)
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallState(message = R.string.update_cancelled)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallState(message = R.string.update_allow_source)
            PackageInstaller.STATUS_FAILURE_STORAGE -> InstallState(message = R.string.update_space)
            else -> InstallState(message = R.string.update_install_failed)
        }
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = NativeUpdate.result(context, intent)
}
