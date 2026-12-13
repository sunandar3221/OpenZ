package org.openz

import android.app.Application
import org.openz.core.priv.ShizukuShell
import rikka.shizuku.Shizuku

class OpenZApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Drop the cached user-service handle when Shizuku restarts or dies.
        runCatching { Shizuku.addBinderDeadListener { ShizukuShell.invalidate() } }
        runCatching { Shizuku.addBinderReceivedListenerSticky { ShizukuShell.invalidate() } }
    }
}
