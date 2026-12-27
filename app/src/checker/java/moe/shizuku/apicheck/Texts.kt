package moe.shizuku.apicheck

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** The texts of the app by their resource. The report takes the English ones, a test takes them from the file. */
fun interface Texts {

    fun get(id: Int, vararg args: Any): String

    fun duration(ms: Long): String {
        val minutes = ms / 60_000
        return if (minutes < 60) get(R.string.minutes, minutes) else get(R.string.hours, minutes / 60, minutes % 60)
    }

    companion object {
        fun of(context: Context) = Texts { id, args -> context.getString(id, *args) }

        fun english(context: Context) = of(context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }))
    }
}
