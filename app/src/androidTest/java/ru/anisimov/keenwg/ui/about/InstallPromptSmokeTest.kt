package ru.anisimov.keenwg.ui.about

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeTrue
import ru.anisimov.keenwg.ui.theme.KeenWgTheme
import ru.anisimov.keenwg.R
import java.io.File

class InstallPromptSmokeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cancelSystemPromptOnEmulator() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("promptTest") == "yes" &&
            android.os.Build.MODEL.contains("sdk_gphone"))
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent { KeenWgTheme { AppUpdateAction { null } } }
        val pm = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        if (android.os.Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        val id = pm.createSession(params)
        try {
            val file = File(ctx.applicationInfo.sourceDir)
            pm.openSession(id).use { session ->
                session.openWrite("base.apk",0,file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(ctx, InstallResultReceiver::class.java).setAction("keenwg.install.$id")
                val flags = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(ctx,id,intent,flags).intentSender)
            }
            compose.waitUntil(50000) { NativeUpdate.state.value.message != 0 }
            org.junit.Assert.assertEquals(R.string.update_cancelled, NativeUpdate.state.value.message)
        } finally {
            runCatching { pm.abandonSession(id) }
        }
    }
}
