package moe.shizuku.apicheck

import android.app.Application
import kotlin.concurrent.thread
import rikka.shizuku.Shizuku

class CheckApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // The service hands itself to every app that uses it as soon as it runs, which also starts this one.
        Shizuku.addBinderReceivedListener {
            if (Store(this).restart?.decided == false) thread { Watch.look(this) }
        }
    }
}
