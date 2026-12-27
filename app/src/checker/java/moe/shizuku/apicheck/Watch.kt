package moe.shizuku.apicheck

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import kotlin.concurrent.thread

/**
 * Looks at the service while a restart or night test runs: once Android has started, and when an alarm goes off. It has
 * no service of its own that stays, because that would change how the phone treats this app and maybe the other one.
 */
class Watch : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            try {
                look(context.applicationContext, intent.action == Intent.ACTION_BOOT_COMPLETED)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** A receiver may take 10 seconds in the worst case. */
        private const val WAIT = 8_000L

        fun boots(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

        /** @param all the night test follows on its own */
        fun beginRestart(context: Context, service: String, all: Boolean = false) {
            val store = Store(context)
            store.setService("restart", service)
            store.restart = RestartTest(boots(context))
            store.restartLog = emptyList()
            if (all) store.night = emptyList()
            store.all = all
            schedule(context, store)
        }

        /**
         * Waits for the service, so not for the main thread.
         *
         * @param booted Android has just told about its start
         * @param last   the night test was stopped, and this is for the time since the look before
         */
        @Synchronized
        fun look(context: Context, booted: Boolean = false, last: Boolean = false) {
            val store = Store(context)
            // First, so that the test goes on if the phone ends this app in the middle.
            schedule(context, store)
            val answer = ServiceInfo.ask(WAIT)
            store.restart?.let { store.restart = it.look(boots(context), SystemClock.elapsedRealtime(), answer, booted) }
            if (answer != null) keepRestartLog(context, store)
            // Also without the service: then this one tells whether it came back later.
            if (store.all && !store.nightRuns && store.restart?.decided == true) {
                store.setService("night", store.service("restart"))
                store.nightRuns = true
            }
            if (store.nightRuns || last) {
                if (store.night.isEmpty()) {
                    if (answer != null) Logs.stop()
                    Logs.clear(context)
                    store.nightLog = emptyList()
                }
                store.night += sample(context, answer)
                if (answer != null && store.nightRuns) Logs.follow(context)
            }
            val over = store.nightRuns && NightTest.isOver(store.night)
            if (over || last) {
                store.nightRuns = false
                store.all = false
                // Only what the report needs stays.
                store.nightLog = Logs.night(context, store.night)
                if (answer != null) Logs.stop()
                Logs.clear(context)
            }
            schedule(context, store)
        }

        /** When the time was over that [Store.restartLog] is about, on the clock. 0 if the phone has restarted since, or without that log. */
        fun restartEnd(context: Context, store: Store): Long {
            val test = store.restart?.takeIf { it.decided && store.restartLog.isNotEmpty() && boots(context) == it.bootsBefore + 1 } ?: return 0
            return System.currentTimeMillis() - SystemClock.elapsedRealtime() + (test.seen ?: test.gaveUp!!)
        }

        /** What the phone logged from its start until the service was back, or as long as the test waited. Needs the service. */
        fun keepRestartLog(context: Context, store: Store) {
            val test = store.restart?.takeIf { it.decided && store.restartLog.isEmpty() && boots(context) == it.bootsBefore + 1 } ?: return
            val start = System.currentTimeMillis() - SystemClock.elapsedRealtime()
            store.restartLog = Logs.between(start, start + (test.seen ?: test.gaveUp!!))
        }

        private fun sample(context: Context, answer: Answer?): Sample {
            val power = context.getSystemService(PowerManager::class.java)
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            return Sample(
                System.currentTimeMillis(), boots(context), SystemClock.elapsedRealtime(),
                answer != null, answer?.started,
                power.isInteractive,
                battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
                power.isDeviceIdleMode || Build.VERSION.SDK_INT >= 33 && power.isDeviceLightIdleMode,
                battery?.run { 100 * getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / getIntExtra(BatteryManager.EXTRA_SCALE, 100) } ?: 0,
                Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0,
            )
        }

        /** Sets the alarm for the next look. While no test runs there is none, and a start of the phone does not wake this app. */
        fun schedule(context: Context, store: Store = Store(context)) {
            val now = SystemClock.elapsedRealtime()
            val boots = boots(context)
            val restart = store.restart?.takeIf { !it.over(boots) }
            val next = listOfNotNull(
                restart?.takeIf { !it.decided && boots != it.bootsBefore }?.run { maxOf(deadline, now + 60_000) },
                if (store.nightRuns) now + NightTest.next(store.night, System.currentTimeMillis()) else null,
            ).minOrNull()
            val alarms = context.getSystemService(AlarmManager::class.java)
            val intent = PendingIntent.getBroadcast(context, 0, Intent(context, Watch::class.java), PendingIntent.FLAG_IMMUTABLE)
            if (next != null) alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, intent) else alarms.cancel(intent)
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, Watch::class.java),
                if (restart != null || store.nightRuns) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
