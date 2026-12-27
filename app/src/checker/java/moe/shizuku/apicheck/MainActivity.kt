package moe.shizuku.apicheck

import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.widget.ImageView
import android.widget.TextView
import kotlin.concurrent.thread
import moe.shizuku.apicheck.Checks.Status
import rikka.shizuku.Shizuku

/** The full test with its steps and the next thing to do, the way to the report, and below, folded up, each test alone. */
class MainActivity : Screen() {

    private val store by lazy { Store(this) }
    private var service: ServiceInfo? = null

    /** The service refused the access while this screen was open. */
    private var refused = false

    /** The single tests are open. */
    private var singles = false

    /** The details of the night test are open. */
    private var details = false

    /** Asks who started the service after the restart. */
    private var question: AlertDialog? = null
    private var visible = false

    // Held here, because the preferences forget a listener that nobody else holds.
    private val onResult = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread(::show) }
    private val onAccess = Shizuku.OnRequestPermissionResultListener { _, result ->
        refused = result != PackageManager.PERMISSION_GRANTED
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.main)
        val steps = findViewById<ViewGroup>(R.id.steps)
        repeat(4) { layoutInflater.inflate(R.layout.group, steps) }
        singles = savedInstanceState?.getBoolean("singles") == true
        details = savedInstanceState?.getBoolean("details") == true
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("singles", singles)
        outState.putBoolean("details", details)
    }

    override fun onStart() {
        super.onStart()
        visible = true
        store.prefs.registerOnSharedPreferenceChangeListener(onResult)
        Shizuku.addRequestPermissionResultListener(onAccess)
    }

    override fun onStop() {
        super.onStop()
        visible = false
        question?.dismiss()
        question = null
        store.prefs.unregisterOnSharedPreferenceChangeListener(onResult)
        Shizuku.removeRequestPermissionResultListener(onAccess)
    }

    /** Asks the service, and makes up for a look that the phone did not allow. */
    override fun refresh() {
        thread {
            val read = ServiceInfo.read(this)
            runOnUiThread {
                // Tsuyu may block new requests. Then asking again would do nothing, and nothing would say why.
                service = if (refused && !read.access) read.copy(refused = true) else read
                show()
            }
            if (read.access) {
                QuickTest.cleanUp(this)
                // Without the service, the end of the night test could not stop it.
                if (!store.nightRuns) Logs.stop()
            }
            val overdue = store.nightRuns && (store.night.lastOrNull()?.time ?: 0) + NightTest.next(store.night, store.night.lastOrNull()?.time ?: 0) < System.currentTimeMillis()
            if (overdue || store.restart?.run { !decided && bootsBefore != Watch.boots(this@MainActivity) } == true) Watch.look(this)
        }
    }

    private fun show() {
        // The tests need the start time, which the service tells only an app with access.
        val ready = service?.access == true
        val busy = !store.all && (store.nightRuns || store.restart?.decided == false)
        showSteps()
        showNext(ready, busy)
        card(R.id.report, R.string.report_title, getString(R.string.report_text), null, R.string.report_open, action = ::openReport)
        findViewById<View>(R.id.singles).visibility = if (singles || busy) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.singles_button).show(if (busy) null else if (singles) R.string.singles_hide else R.string.singles_show) {
            singles = !singles
            show()
        }
        card(R.id.quick, R.string.quick_title, getString(R.string.quick_text),
            store.quick?.run { getString(R.string.last_result, date(time), summary(texts)) },
            R.string.open) { startActivity(Intent(this, QuickActivity::class.java)) }
        showRestart(ready)
        showNight(ready)
        askWhoStarted()
    }

    /** What the full test goes through, and how far each of it is. */
    private fun showSteps() {
        val service = service
        step(0, when {
            service == null -> getString(R.string.service_searching)
            service.kind == ServiceInfo.Kind.NONE -> getString(R.string.service_none)
            else -> getString(if (service.running) R.string.service_running else R.string.service_not_running, service.name)
        }, service?.let(::describe), if (service?.access == true) Status.PASSED else null)
        val quick = store.quick
        step(1, getString(R.string.quick_title), quick?.summary(texts) ?: getString(R.string.quick_text), quick?.overall)
        val restart = store.restart?.takeIf { it.decided }
        step(2, getString(R.string.restart_title), restart?.result(texts, true)?.first() ?: getString(R.string.restart_text), restart?.status)
        val night = store.night
        step(3, getString(R.string.night_title), nightState(night) ?: NightTest.result(night, texts, ::clock).firstOrNull() ?: getString(R.string.night_text),
            if (store.nightRuns) null else NightTest.status(night))
    }

    private fun step(index: Int, title: String, text: String?, status: Status?) = findViewById<ViewGroup>(R.id.steps).getChildAt(index).run {
        findViewById<TextView>(R.id.title).show(title)
        findViewById<TextView>(R.id.text).show(text)
        findViewById<ImageView>(R.id.icon).setImageDrawable(icon(status))
    }

    private fun describe(service: ServiceInfo) = if (service.kind == ServiceInfo.Kind.NONE) getString(R.string.service_none_text) else listOfNotNull(
        service.version.ifEmpty { null }?.let { getString(R.string.service_version, it) },
        if (service.running) getString(if (service.root) R.string.service_root else R.string.service_adb) else null,
        if (service.running) getString(if (service.access) R.string.service_access else R.string.service_no_access) else null,
        when (service.kind) {
            ServiceInfo.Kind.SHIZUKU -> getString(R.string.service_plain)
            ServiceInfo.Kind.FORK -> getString(R.string.service_fork)
            else -> null
        },
    ).joinToString(" ")

    /** The one thing to do now. */
    private fun showNext(ready: Boolean, busy: Boolean) {
        val service = service
        val restart = store.restart
        when {
            store.all && store.nightRuns && service?.running == false -> next(getString(R.string.all_night_down, service.name),
                getString(R.string.service_open, service.name), R.string.night_stop, { stopNight(::openReport) }) { open(service) }
            // Nothing to do but wait, so no golden button.
            store.all && store.nightRuns -> next(getString(R.string.all_night, nightEnd()), null, R.string.night_stop, { stopNight(::openReport) })
            store.all -> next(restart?.result(texts, Watch.boots(this) != restart.bootsBefore)?.joinToString(" "), null, R.string.cancel, ::cancelRestart,
                urgent = asksToRestart(restart))
            !busy && store.quick != null && restart?.decided == true && !NightTest.isShort(store.night) -> next(getString(R.string.all_done), getString(R.string.report_open),
                if (ready) R.string.all_again else null, ::startAll, action = ::openReport)
            // Stopped too early, or not begun.
            !busy && ready && store.quick != null && restart?.decided == true -> next(getString(R.string.all_night_missing), getString(R.string.night_begin),
                R.string.all_again, ::startAll) { startNight(all = true) }
            service == null -> next(null, null)
            service.next == ServiceInfo.Step.INSTALL -> next(null, getString(R.string.service_get)) { browse(LATEST) }
            service.next == ServiceInfo.Step.OPEN -> next(
                if (!service.running) getString(R.string.service_start, service.name)
                else getString(if (service.kind == ServiceInfo.Kind.TSUYU) R.string.service_refused_tsuyu else R.string.service_refused, service.name),
                getString(R.string.service_open, service.name)) { open(service) }
            service.next == ServiceInfo.Step.ASK -> next(null, getString(R.string.service_ask)) {
                // It may end just now, and then the screen changes in a moment.
                runCatching { Shizuku.requestPermission(0) }
            }
            busy -> next(getString(R.string.all_busy), getString(R.string.all_button), enabled = false)
            service.startsOnBoot == false -> next(getString(R.string.boot_off, service.name), getString(R.string.service_open, service.name),
                R.string.start_anyway, ::startAll) { open(service) }
            else -> next(null, getString(R.string.all_button), enabled = ready, action = ::startAll)
        }
    }

    private fun next(message: String?, button: String?, more: Int? = null, onMore: () -> Unit = {}, enabled: Boolean = true, urgent: Boolean = false,
                     action: () -> Unit = {}) =
        findViewById<View>(R.id.all).run {
            findViewById<TextView>(R.id.result).apply {
                show(message)
                urge(urgent)
            }
            findViewById<TextView>(R.id.button).apply {
                show(button)
                isEnabled = enabled
                setOnClickListener { action() }
            }
            findViewById<TextView>(R.id.more).show(more, onMore)
        }

    private fun startAll() = confirm(R.string.all_title, getString(R.string.all_start, service?.name)) {
        startActivity(Intent(this, QuickActivity::class.java).putExtra(QuickActivity.ALL, true))
    }

    private fun showRestart(ready: Boolean) {
        val test = store.restart
        val waiting = test?.decided == false
        val card = card(R.id.restart, R.string.restart_title, getString(R.string.restart_text),
            (test?.result(texts, Watch.boots(this) != test.bootsBefore).orEmpty() + needed(ready || waiting)).joinToString("\n"),
            if (store.all) null else if (waiting) R.string.cancel else R.string.start, enabled = waiting || ready) {
            if (waiting) cancelRestart()
            else confirm(R.string.restart_title,
                listOfNotNull(service?.run { if (startsOnBoot == false) getString(R.string.boot_off, name) else null },
                    getString(R.string.restart_start, service?.name)).joinToString("\n\n")) { Watch.beginRestart(this, it.line) }
        }
        card.findViewById<TextView>(R.id.result).urge(asksToRestart(test))
    }

    /** The service does not say so, and only a start by the phone counts. */
    private fun askWhoStarted() {
        val test = store.restart
        if (!visible || question != null || test?.seen == null || test.byHand != null) return
        fun answer(byHand: Boolean) {
            question = null
            store.restart = store.restart?.copy(byHand = byHand)
        }
        question = AlertDialog.Builder(this)
            .setTitle(R.string.restart_title)
            .setMessage(R.string.restart_question)
            .setPositiveButton(R.string.restart_by_phone) { _, _ -> answer(false) }
            .setNegativeButton(R.string.restart_by_me) { _, _ -> answer(true) }
            .setCancelable(false)
            .show()
    }

    /** Nothing goes on until the user restarts the phone. */
    private fun asksToRestart(test: RestartTest?) = test?.decided == false && test.bootsBefore == Watch.boots(this)

    /** Red and pulsing, for what the user must not miss. Only red where animations are off. */
    private fun TextView.urge(on: Boolean) {
        setTextColor(getColor(if (on) R.color.urgent else R.color.text))
        setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (on) 18f else 14f)
        if (!on) clearAnimation()
        else if (animation == null && Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0) {
            startAnimation(AlphaAnimation(1f, 0.25f).apply {
                duration = 700
                repeatCount = Animation.INFINITE
                repeatMode = Animation.REVERSE
            })
        }
    }

    private fun cancelRestart() {
        store.all = false
        store.restart = null
        Watch.schedule(this)
    }

    private fun showNight(ready: Boolean) {
        val samples = store.night
        val runs = store.nightRuns
        val card = card(R.id.night, R.string.night_title, getString(R.string.night_text),
            (listOfNotNull(nightState(samples)) + NightTest.result(samples, texts, ::clock) + needed(ready || runs)).joinToString("\n"),
            if (store.all) null else if (runs) R.string.night_stop else R.string.start, enabled = runs || ready) {
            if (runs) {
                stopNight()
            } else {
                startNight()
            }
        }
        card.findViewById<TextView>(R.id.more).show(
            if (samples.isEmpty()) null else if (details) R.string.details_hide else R.string.details_show) {
            details = !details
            show()
        }
        card.findViewById<TextView>(R.id.details).show(if (details) NightTest.details(samples, ::clock).joinToString("\n") else null)
    }

    /** @param all as the last step of the full test */
    private fun startNight(all: Boolean = false) = confirm(R.string.night_title, getString(R.string.night_start, nightEnd())) {
        store.setService("night", it.line)
        store.night = emptyList()
        store.all = all
        store.nightRuns = true
        thread { Watch.look(this) }
    }

    /** Null while the night test does not run. */
    private fun nightState(samples: List<Sample>): String? = if (!store.nightRuns) null else samples.lastOrNull().let {
        if (it == null) getString(R.string.night_starting) else getString(R.string.night_running, clock(samples.first().time), samples.size, clock(it.time))
    }

    /** With the day, because the test may begin before or after midnight. */
    private fun nightEnd(): String = DateUtils.formatDateTime(this,
        NightTest.end(store.night.firstOrNull()?.time?.takeIf { store.nightRuns } ?: System.currentTimeMillis()),
        DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY)

    /** Why a test cannot start. */
    private fun needed(ready: Boolean) = if (ready) emptyList() else listOf(getString(R.string.quick_needs_access))

    private fun stopNight(then: () -> Unit = {}) {
        val time = System.currentTimeMillis() - (store.night.firstOrNull()?.time ?: 0)
        if (store.night.isEmpty() || time >= NightTest.SHORT) return endNight(then)
        AlertDialog.Builder(this)
            .setTitle(R.string.night_stop)
            .setMessage(getString(R.string.night_short, texts.duration(time)))
            .setPositiveButton(R.string.night_go_on, null)
            .setNegativeButton(R.string.night_stop) { _, _ -> endNight(then) }
            .show()
    }

    private fun endNight(then: () -> Unit) {
        // First, or the last look would begin the night test again.
        store.all = false
        store.nightRuns = false
        thread {
            Watch.look(this, last = true)
            runOnUiThread(then)
        }
    }

    private fun openReport() = startActivity(Intent(this, ReportActivity::class.java))

    private fun card(id: Int, title: Int, text: String, result: String?, button: Int?, enabled: Boolean = true, action: () -> Unit): View =
        findViewById<View>(id).apply {
            findViewById<TextView>(R.id.title).setText(title)
            findViewById<TextView>(R.id.text).show(text)
            findViewById<TextView>(R.id.result).show(result)
            findViewById<TextView>(R.id.button).apply {
                show(button, action)
                isEnabled = enabled
            }
        }

    private fun confirm(title: Int, message: String, start: (ServiceInfo) -> Unit) {
        val service = service ?: return
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.start) { _, _ -> start(service) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun open(service: ServiceInfo) {
        val app = service.packageName ?: return toast(R.string.service_no_app)
        val intent = packageManager.run { getLaunchIntentForPackage(app) ?: getLeanbackLaunchIntentForPackage(app) }
        if (intent != null) startActivity(intent) else toast(R.string.service_no_app)
    }

    private fun date(time: Long) = DateUtils.formatDateTime(this, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)

    /** With the day of the week once that is needed to tell two times apart. */
    private fun clock(time: Long) = DateUtils.formatDateTime(this, time, DateUtils.FORMAT_SHOW_TIME or
        if (System.currentTimeMillis() - time < DateUtils.DAY_IN_MILLIS) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)

    private companion object {
        const val LATEST = "https://github.com/HyperCriSiS/Tsuyu/releases/latest"
    }
}
