package moe.shizuku.apicheck

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** The last results. Each comes with the service it is about, because that may be another one by now. */
@SuppressLint("ApplySharedPref") // A receiver may be over before an apply is through.
class Store(context: Context) {

    val prefs: SharedPreferences = context.getSharedPreferences("tests", Context.MODE_PRIVATE)

    var quick: QuickTest.Result?
        get() = prefs.getString("quick", null)?.let(QuickTest.Result::read)
        set(value) = put("quick", value?.store())

    var restart: RestartTest?
        get() = prefs.getString("restart", null)?.let(RestartTest::read)
        set(value) = put("restart", value?.store())

    var night: List<Sample>
        get() = prefs.getString("night", "")!!.lines().filter(String::isNotEmpty).map(Sample::read)
        set(value) = put("night", value.joinToString("\n", transform = Sample::store))

    /** What the phone logged before the service ended, and how it treats its app. */
    var nightLog: List<String> by lines("night_log")
    var system: List<String> by lines("system")

    /** What it logged during the quick test if a part failed, after the restart, and last. */
    var quickLog: List<String> by lines("quick_log")
    var restartLog: List<String> by lines("restart_log")
    var recentLog: List<String> by lines("recent_log")

    var nightRuns: Boolean
        get() = prefs.getBoolean("night_runs", false)
        set(value) {
            prefs.edit().putBoolean("night_runs", value).commit()
        }

    /** The restart test and the night test follow each other on their own. */
    var all: Boolean
        get() = prefs.getBoolean("all", false)
        set(value) {
            prefs.edit().putBoolean("all", value).commit()
        }

    /** The service that [test] was started with. */
    fun service(test: String): String = prefs.getString(test + "_service", "")!!

    fun setService(test: String, line: String) = put(test + "_service", line)

    private fun lines(key: String) = object : ReadWriteProperty<Store, List<String>> {
        override fun getValue(thisRef: Store, property: KProperty<*>) = prefs.getString(key, "")!!.lines().filter(String::isNotEmpty)
        override fun setValue(thisRef: Store, property: KProperty<*>, value: List<String>) = put(key, value.joinToString("\n"))
    }

    private fun put(key: String, value: String?) {
        prefs.edit().putString(key, value).commit()
    }
}
