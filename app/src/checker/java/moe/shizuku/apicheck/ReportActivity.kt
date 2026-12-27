package moe.shizuku.apicheck

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import kotlin.concurrent.thread

/** The whole report, and below it what can be done with it. */
class ReportActivity : Screen() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.report)
        thread {
            val service = ServiceInfo.read(this).takeIf { it.kind != ServiceInfo.Kind.NONE }
            val device = Report.device(service)
            val report = Report.text(this, device, service?.takeIf { it.access }?.packageName)
            runOnUiThread { show(device, report) }
        }
    }

    private fun show(device: Report.Device, report: String) {
        findViewById<TextView>(R.id.details).show(report)
        findViewById<View>(R.id.buttons).visibility = View.VISIBLE
        findViewById<View>(R.id.copy).setOnClickListener {
            copy(report)
            // Android 13 and later show it themselves.
            if (Build.VERSION.SDK_INT < 33) toast(R.string.report_copied)
        }
        findViewById<View>(R.id.share).setOnClickListener {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), null))
        }
        findViewById<View>(R.id.github).setOnClickListener {
            val link = Report.link(device, report)
            if (link.complete) return@setOnClickListener browse(link.url)
            copy(report)
            AlertDialog.Builder(this)
                .setMessage(R.string.report_shortened)
                .setPositiveButton(R.string.report_continue) { _, _ -> browse(link.url) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun copy(report: String) =
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.report_title), report))
}
