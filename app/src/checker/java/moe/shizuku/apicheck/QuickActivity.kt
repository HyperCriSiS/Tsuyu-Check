package moe.shizuku.apicheck

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.ImageView
import android.widget.TextView
import kotlin.concurrent.thread
import moe.shizuku.apicheck.Checks.Group
import moe.shizuku.apicheck.Checks.Status

/** The quick test: what it does, its button and one row per group, which opens the technical lines. */
class QuickActivity : Screen() {

    private val rows = mutableMapOf<Group, View>()

    /** Opened to do all tests, of which this is the first. */
    private val all get() = intent.getBooleanExtra(ALL, false)

    /** Null while the service was not asked yet. */
    private var ready: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.quick)
        val list = findViewById<ViewGroup>(R.id.groups)
        for (group in Group.entries) {
            val row = layoutInflater.inflate(R.layout.group, list, false)
            row.findViewById<TextView>(R.id.title).setText(group.title)
            row.setOnClickListener {
                if (!QuickTest.opened.remove(group)) QuickTest.opened.add(group)
                show()
            }
            row.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    val label = getString(if (group in QuickTest.opened) R.string.details_hide else R.string.details_show)
                    if (host.isClickable) info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, label))
                }
            }
            rows[group] = row
            list.addView(row)
        }
        if (all && savedInstanceState == null) QuickTest.start(this, all = true)
    }

    override fun onStart() {
        super.onStart()
        QuickTest.onChange = ::show
        show()
    }

    override fun refresh() {
        thread {
            val access = ServiceInfo.read(this).access
            runOnUiThread {
                ready = access
                show()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        QuickTest.onChange = {}
        // Android may stop an app in the background at any time, and then the small app would stay on the phone.
        if (!isChangingConfigurations) QuickTest.cancel()
    }

    private fun show() {
        val running = QuickTest.running
        // The main screen says how it goes on.
        if (all && !running && Store(this).all) return finish()
        val result = if (running) QuickTest.result else Store(this).quick
        findViewById<TextView>(R.id.button).apply {
            show(if (running) R.string.stop else R.string.start) { if (running) QuickTest.cancel() else QuickTest.start(this@QuickActivity, all); show() }
            isEnabled = running || ready == true
        }
        findViewById<TextView>(R.id.result).show(when {
            running -> getString(R.string.quick_running).let { if (all) getString(R.string.all_step, 1, it) else it }
            ready == false -> getString(R.string.quick_needs_access)
            else -> result?.run { summary(texts) + "\n" + getString(R.string.quick_rows) }
        })
        if (running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        findViewById<View>(R.id.groups).visibility = if (result == null) View.GONE else View.VISIBLE
        for ((group, row) in rows) {
            val lines = result?.lines.orEmpty().filter { it.group == group }
            val status = result?.status(group)
            row.findViewById<TextView>(R.id.text).show(getString(if (status == null && running) R.string.status_waiting else status.title))
            row.findViewById<ImageView>(R.id.icon).setImageDrawable(icon(status))
            row.isClickable = lines.isNotEmpty()
            row.isFocusable = lines.isNotEmpty()
            row.findViewById<TextView>(R.id.details).show(
                if (group in QuickTest.opened) lines.joinToString("\n") { "${mark(it.status)} ${it.text}" } else null)
        }
    }

    private fun mark(status: Status) = when (status) {
        Status.PASSED -> "PASS"
        Status.FAILED -> "FAIL"
        Status.NOT_OFFERED -> "NONE"
    }

    companion object {
        const val ALL = "all"
    }
}
