package org.openz.core.plugin

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import org.openz.core.priv.ShizukuShell
import org.openz.plugin.IPlugin
import org.openz.plugin.IPluginHost
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** One command a plugin offers, as "id" + human label. */
data class PluginCommand(val id: String, val label: String)

/** A discovered plugin. [commands] stays empty until the plugin has been bound once. */
data class PluginInfo(
    val packageName: String,
    val serviceName: String,
    val label: String,
    val description: String,
    val apiVersion: Int,
    val versionName: String,
    val enabled: Boolean,
    val commands: List<PluginCommand> = emptyList(),
    val error: String? = null
)

/**
 * Third-party APK plugins. OpenZ only discovers exported services that declare the plugin
 * action, and never runs one unless the user explicitly enabled it.
 *
 * This is untrusted code from another app: it decides what to do with the paths it is given.
 */
object PluginManager {

    const val ACTION_BIND = "org.openz.plugin.BIND"
    const val META_API = "org.openz.plugin.api"
    const val META_DESCRIPTION = "org.openz.plugin.description"

    /** Host API version OpenZ implements. Plugins must target this or lower. */
    const val HOST_API = 1

    private const val PREFS = "openz"
    private const val ENABLED_KEY = "plugins.enabled"
    private const val BIND_TIMEOUT_MS = 7000L

    /** Callbacks the plugin process can invoke through [IPluginHost]. */
    interface Callback {
        fun toast(message: String)
        fun openPath(path: String)
        fun cacheDir(): File
    }

    private class Session(val packageName: String, val connection: ServiceConnection, val plugin: IPlugin)

    private val sessions = HashMap<String, Session>()

    // ------------------------------------------------------------------ discovery

    fun discover(context: Context): List<PluginInfo> {
        val pm = context.packageManager
        val intent = Intent(ACTION_BIND)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, PackageManager.MATCH_ALL)
        }
        val enabled = enabledSet(context)
        return resolved.mapNotNull { info ->
            val service = info.serviceInfo ?: return@mapNotNull null
            val meta = service.metaData ?: return@mapNotNull null
            val api = meta.getInt(META_API, 0)
            if (api <= 0) return@mapNotNull null
            PluginInfo(
                packageName = service.packageName,
                serviceName = service.name ?: return@mapNotNull null,
                label = runCatching { service.loadLabel(pm).toString() }
                    .getOrDefault(service.packageName),
                description = meta.getString(META_DESCRIPTION).orEmpty(),
                apiVersion = api,
                versionName = runCatching { pm.getPackageInfo(service.packageName, 0).versionName }
                    .getOrNull().orEmpty(),
                enabled = service.packageName in enabled
            )
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    fun enabledSet(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(ENABLED_KEY, emptySet())?.toSet() ?: emptySet()

    fun setEnabled(context: Context, packageName: String, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = prefs.getStringSet(ENABLED_KEY, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (enabled) next += packageName else next -= packageName
        prefs.edit().putStringSet(ENABLED_KEY, next).apply()
        if (!enabled) release(context, packageName)
    }

    // ------------------------------------------------------------------ binding

    /**
     * Discovers plugins and, when [bindEnabled] is set, binds every enabled one so its real
     * name, description and command list can be shown.
     */
    fun load(context: Context, callback: Callback, bindEnabled: Boolean): List<PluginInfo> =
        discover(context).map { info ->
            if (!info.enabled) return@map info
            if (info.apiVersion > HOST_API) {
                return@map info.copy(error = "Needs a newer OpenZ")
            }
            if (!bindEnabled) return@map info
            val plugin = bind(context, info, callback)
                ?: return@map info.copy(error = "Cannot start plugin")
            runCatching {
                info.copy(
                    label = plugin.pluginName().ifBlank { info.label },
                    description = plugin.pluginDescription().ifBlank { info.description },
                    commands = plugin.commands().orEmpty().mapNotNull { parseCommand(it) }
                )
            }.getOrElse { info.copy(error = it.message ?: "Plugin error") }
        }

    fun run(context: Context, callback: Callback, info: PluginInfo, commandId: String, path: String): String? {
        if (!info.enabled) return "Plugin is disabled"
        if (info.apiVersion > HOST_API) return "Plugin needs a newer OpenZ"
        val plugin = bind(context, info, callback) ?: return "Cannot start ${info.label}"
        return runCatching {
            plugin.onCommand(commandId, path)
            null
        }.getOrElse { it.message ?: "${info.label} failed" }
    }

    /** Drops every binding; call when the last screen goes away. */
    fun closeAll(context: Context) {
        synchronized(this) {
            val snapshot = sessions.values.toList()
            sessions.clear()
            for (session in snapshot) {
                runCatching { session.plugin.destroy() }
                runCatching { context.unbindService(session.connection) }
            }
        }
    }

    private fun release(context: Context, packageName: String) {
        synchronized(this) {
            val session = sessions.remove(packageName) ?: return
            runCatching { session.plugin.destroy() }
            runCatching { context.unbindService(session.connection) }
        }
    }

    private fun bind(context: Context, info: PluginInfo, callback: Callback): IPlugin? {
        synchronized(this) {
            sessions[info.packageName]?.let { existing ->
                if (runCatching { existing.plugin.asBinder().pingBinder() }.getOrDefault(false)) {
                    return existing.plugin
                }
                sessions.remove(info.packageName)
                runCatching { context.unbindService(existing.connection) }
            }
            val ref = AtomicReference<IPlugin?>(null)
            val latch = CountDownLatch(1)
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    ref.set(if (binder != null && binder.pingBinder()) IPlugin.Stub.asInterface(binder) else null)
                    latch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    latch.countDown()
                }
            }
            val intent = Intent(ACTION_BIND)
                .setComponent(ComponentName(info.packageName, info.serviceName))
            return try {
                if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                    return null
                }
                if (!latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    runCatching { context.unbindService(connection) }
                    return null
                }
                val plugin = ref.get()
                if (plugin == null) {
                    runCatching { context.unbindService(connection) }
                    return null
                }
                val host = PluginHost(callback, context, versionName(context))
                runCatching { plugin.onLoad(host) }
                sessions[info.packageName] = Session(info.packageName, connection, plugin)
                plugin
            } catch (t: Throwable) {
                runCatching { context.unbindService(connection) }
                null
            }
        }
    }

    private fun versionName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull().orEmpty()

    private fun parseCommand(raw: String?): PluginCommand? {
        val line = raw?.trim().orEmpty()
        if (line.isEmpty()) return null
        val id = line.substringBefore('\t').trim()
        val label = line.substringAfter('\t', id).trim()
        if (id.isEmpty()) return null
        return PluginCommand(id, label)
    }
}

/** [IPluginHost] implementation handed to a plugin process. */
internal class PluginHost(
    private val callback: PluginManager.Callback,
    private val context: Context,
    private val hostVersion: String
) : IPluginHost.Stub() {

    override fun hostApiVersion(): Int = PluginManager.HOST_API

    override fun hostVersion(): String = hostVersion

    override fun toast(message: String?) {
        callback.toast(message.orEmpty())
    }

    override fun openPath(path: String?) {
        callback.openPath(path.orEmpty())
    }

    override fun openRead(path: String?): ParcelFileDescriptor? {
        val target = path.orEmpty()
        if (target.isEmpty()) return null
        val file = File(target)
        runCatching { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }
            .getOrNull()?.let { return it }
        // A protected path: borrow the shell, copy into the cache the plugin may read.
        val stream = ShizukuShell.openRead(context, target) ?: return null
        val copy = File(callback.cacheDir(), "read-${target.hashCode().toUInt().toString(16)}")
        return runCatching {
            stream.use { input -> copy.outputStream().use { input.copyTo(it) } }
            ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
        }.getOrNull()
    }

    override fun cacheDir(): String = callback.cacheDir().absolutePath
}
