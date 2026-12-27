package moe.shizuku.apicheck

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import rikka.shizuku.Tsuyu
import rikka.shizuku.TsuyuConstants
import rikka.sui.Sui

/** What the service answered to a look. [started] is in ms since the phone started, null if the service does not tell. */
class Answer(val started: Long?)

/** The service as it is right now. */
data class ServiceInfo(
    val kind: Kind,
    val name: String,
    val version: String,
    val running: Boolean,
    val root: Boolean,
    val access: Boolean,
    /** The user refused for good, so another request would not show anything. */
    val refused: Boolean,
    /** Its app, null if it has none that this app can see. */
    val packageName: String?,
    /** Whether it comes back with the phone, null if that is not known. */
    val startsOnBoot: Boolean? = null,
    /** The service gives its app this right for starts without the user. Some manufacturers refuse it. */
    val changesSettings: Boolean = true,
) {
    enum class Kind { TSUYU, SHIZUKU, FORK, NONE }

    enum class Step { INSTALL, OPEN, ASK, NONE }

    /** What the user has to do before a test. */
    val next get() = when {
        kind == Kind.NONE -> Step.INSTALL
        access -> Step.NONE
        running && !refused -> Step.ASK
        else -> Step.OPEN
    }

    /** For the report. */
    val line get() = "$name $version, " + when {
        !running -> "not running"
        root -> "started with root"
        else -> "started with adb"
    } + (if (startsOnBoot == null) "" else if (startsOnBoot) ", start on boot on" else ", start on boot off") +
        if (running && !changesSettings) ", without WRITE_SECURE_SETTINGS" else ""

    companion object {
        // Like 13.6.0.r1086.2650830c. Forks put their name behind the count.
        private val OFFICIAL = Regex("""\d+\.\d+\.\d+\.r\d+\.[0-9a-f]+""")

        /** @param extension whether the running service offers the Tsuyu extension */
        fun kind(extension: Boolean, versionName: String?): Kind = when {
            extension || versionName?.contains("tsuyu") == true -> Kind.TSUYU
            versionName == null || OFFICIAL.matches(versionName) -> Kind.SHIZUKU
            else -> Kind.FORK
        }

        /** Calls the service, so not for the main thread. */
        fun read(context: Context): ServiceInfo = try {
            read(context, ask(PING) != null)
        } catch (e: RuntimeException) {
            // It ended in the middle.
            read(context, false)
        }

        private fun read(context: Context, running: Boolean): ServiceInfo {
            val pm = context.packageManager
            // The app that defines the permission runs the service, whatever its package name.
            val app = runCatching { pm.getPackageInfo(pm.getPermissionInfo(ShizukuProvider.PERMISSION, 0).packageName, 0) }.getOrNull()
            if (!running && app == null) return ServiceInfo(Kind.NONE, "", "", false, false, false, false, null)
            val access = running && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            val kind = kind(access && Tsuyu.isAvailable(), app?.versionName)
            return ServiceInfo(
                kind,
                when {
                    kind == Kind.TSUYU -> "Tsuyu"
                    Sui.isSui() -> "Sui"
                    else -> app?.applicationInfo?.loadLabel(pm)?.toString() ?: "Shizuku"
                },
                app?.versionName ?: if (running) "API ${Shizuku.getVersion()}" else "",
                running,
                running && Shizuku.getUid() == 0,
                access,
                running && !access && Shizuku.shouldShowRequestPermissionRationale(),
                app?.packageName,
                app?.let { startsOnBoot(pm, it.packageName) },
                app == null || pm.checkPermission(Manifest.permission.WRITE_SECURE_SETTINGS, app.packageName) == PackageManager.PERMISSION_GRANTED,
            )
        }

        /** Shizuku and its forks turn on this part of their app together with the setting. */
        private fun startsOnBoot(pm: PackageManager, packageName: String): Boolean? = runCatching {
            pm.getComponentEnabledSetting(ComponentName(packageName, "moe.shizuku.manager.receiver.BootCompleteReceiver")) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }.getOrNull()

        private const val PING = 2_000L

        /**
         * Waits up to [ms] for the service, which hands itself to an app a moment after the app starts. Null if it
         * does not answer. In a thread of its own, because a call to a service that hangs does not return.
         */
        fun ask(ms: Long): Answer? {
            val task = FutureTask {
                while (!answers()) Thread.sleep(100)
                Answer(Tsuyu.startInfo()?.let { SystemClock.elapsedRealtime() - it.getLong(TsuyuConstants.START_UPTIME) })
            }
            thread(isDaemon = true) { task.run() }
            return try {
                task.get(ms, TimeUnit.MILLISECONDS)
            } catch (e: Exception) {
                task.cancel(true)
                null
            }
        }

        /** Asking for the permission fails until the service knows this process. */
        private fun answers() = Shizuku.pingBinder() && runCatching { Shizuku.checkSelfPermission() }.isSuccess
    }
}
