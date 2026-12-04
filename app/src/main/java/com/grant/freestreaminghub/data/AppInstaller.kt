package com.grant.freestreaminghub.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.grant.freestreaminghub.HubApp
import java.io.File

/**
 * Installs a downloaded update with Android's PackageInstaller: the file goes into an install
 * session, and Android shows its own "Do you want to update this app?" screen. Needs
 * REQUEST_INSTALL_PACKAGES in the manifest plus the user turning on "Install unknown apps" for
 * Sports LIVE once (Android 8+ asks per app). Desktop has its own file with updates off.
 */
object AppInstaller {
    const val supported = true

    private val ctx get() = HubApp.appContext

    val versionCode: Int get() =
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toInt() else it.versionCode }

    fun canInstall(): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** Opens Settings at "Install unknown apps" for this app. */
    fun openPermissionSettings() {
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }.onFailure {
            // Some TVs don't have the per-app screen: the general security settings instead.
            runCatching { ctx.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Where the download goes (the app's cache; one file, replaced each time). */
    fun downloadFile(): File = File(ctx.cacheDir, "update.apk").apply { delete() }

    /** The version code inside an app file, or null if it isn't one of ours. */
    fun archiveVersionCode(file: File): Int? {
        @Suppress("DEPRECATION")
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, 0) ?: return null
        if (info.packageName != ctx.packageName) return null
        return info.longVersionCode.toInt()
    }

    fun install(file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val result = Intent(ctx, InstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(ctx, id, result, flags).intentSender)
        }
    }
}

/** Android reports the install's progress here: show its confirm screen, or note a failure. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app restarts as the new version
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updates.installFailed("The update was cancelled.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                Updates.installFailed("This TV's copy can't be updated in place (different signing key). Uninstall Sports LIVE and install it again with Downloader.")
            else -> Updates.installFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "The update didn't install.")
        }
    }
}
