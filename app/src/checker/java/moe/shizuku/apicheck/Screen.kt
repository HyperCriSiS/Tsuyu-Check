package moe.shizuku.apicheck

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.TextView
import android.widget.Toast
import moe.shizuku.apicheck.Checks.Status
import rikka.shizuku.Shizuku

/** A scrolling screen from edge to edge. */
abstract class Screen : Activity() {

    protected val texts by lazy { Texts.of(this) }

    private val onService = Shizuku.OnBinderReceivedListener { refresh() }
    private val onServiceGone = Shizuku.OnBinderDeadListener { refresh() }

    /** When the screen opens, and when the service comes or goes while it is open. */
    protected open fun refresh() = Unit

    override fun onStart() {
        super.onStart()
        Shizuku.addBinderReceivedListener(onService)
        Shizuku.addBinderDeadListener(onServiceGone)
        refresh()
    }

    override fun onStop() {
        super.onStop()
        Shizuku.removeBinderReceivedListener(onService)
        Shizuku.removeBinderDeadListener(onServiceGone)
    }

    override fun setContentView(layout: Int) {
        super.setContentView(layout)
        if (Build.VERSION.SDK_INT < 30) return
        window.setDecorFitsSystemWindows(false)
        // What scrolls fades out under the clock, or their texts would mix.
        val page = getColor(R.color.page)
        val shade = View(this)
        shade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(page, page and 0xF2FFFFFF.toInt(), page and 0xFFFFFF))
        addContentView(shade, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        findViewById<View>(R.id.screen).setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            shade.layoutParams = shade.layoutParams.apply { height = bars.top * 5 / 4 }
            WindowInsets.CONSUMED
        }
    }

    /** Shows a text or, without one, hides its view. */
    protected fun TextView.show(value: String?) {
        // A text that is set again is read out again and loses the focus.
        if (value.orEmpty() != text.toString()) text = value.orEmpty()
        visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    protected fun TextView.show(value: Int?, action: () -> Unit = {}) {
        show(value?.let(::getString))
        setOnClickListener { action() }
    }

    protected fun icon(status: Status?): Drawable = getDrawable(when (status) {
        Status.PASSED -> R.drawable.ic_passed
        Status.FAILED -> R.drawable.ic_failed
        else -> R.drawable.ic_none
    })!!

    protected fun browse(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            toast(R.string.no_browser)
        }
    }

    protected fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
