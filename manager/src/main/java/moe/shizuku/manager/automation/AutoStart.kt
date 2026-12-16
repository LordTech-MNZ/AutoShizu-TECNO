package moe.shizuku.manager.automation

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.adb.AdbClient
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbMdns
import moe.shizuku.manager.adb.PreferenceAdbKeyStore
import moe.shizuku.manager.starter.Starter
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException

/** Uses only the user's existing, authorized wireless ADB connection. */
object AutoStart {
    const val ENABLED = "auto_start_on_open"
    private val busy = AtomicBoolean(false)
    val isBusy: Boolean get() = busy.get()
    val enabled: Boolean get() = ShizukuSettings.getPreferences().getBoolean(ENABLED, true)
    val paired: Boolean get() = ShizukuSettings.getPreferences().getBoolean("auto_pair_ok", false)
    enum class Result { ACTIVE, BUSY, DISABLED, NOT_PAIRED, WIFI_OFF, NO_PORT, AUTH_FAILED, SERVER_TIMEOUT, ERROR }

    fun batteryExempt(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    fun wirelessEnabled(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1 }.getOrDefault(false)

    fun setEnabled(value: Boolean) {
        ShizukuSettings.getPreferences().edit().putBoolean(ENABLED, value).apply()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    suspend fun start(context: Context, attempts: Int = 2, boot: Boolean = false): Result {
        if (!enabled) return Result.DISABLED
        if (Shizuku.pingBinder()) return Result.ACTIVE
        if (!paired) return Result.NOT_PAIRED
        if (!wirelessEnabled(context)) return Result.WIFI_OFF
        if (!busy.compareAndSet(false, true)) return Result.BUSY
        val app = context.applicationContext
        try {
            var result = Result.ERROR
            repeat(attempts.coerceIn(1, 2)) { attempt ->
                if (!enabled) return Result.DISABLED
                if (Shizuku.pingBinder()) return Result.ACTIVE
                result = withContext(Dispatchers.IO) {
                    val port = discover(app, if (boot) 1800 else 4500)
                    if (port !in 1..65535) return@withContext Result.NO_PORT
                    if (!enabled || !wirelessEnabled(app)) return@withContext Result.DISABLED
                    try {
                        val key = AdbKey(PreferenceAdbKeyStore(ShizukuSettings.getPreferences()), "autoshizu")
                        AdbClient("127.0.0.1", port, key, if (boot) 1500 else 3500, if (boot) 1800 else 6000).use {
                            it.connect()
                            it.shellCommand(Starter.internalCommand, null)
                        }
                        // A launched process isn't equivalent to a working Binder.
                        repeat(if (boot) 8 else 24) {
                            if (Shizuku.pingBinder()) return@withContext Result.ACTIVE
                            delay(250)
                        }
                        Result.SERVER_TIMEOUT
                    } catch (e: SSLException) {
                        Log.w("AutoShizu", "ADB authorization failed", e)
                        Result.AUTH_FAILED
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        Log.w("AutoShizu", "Authorized ADB start failed", e)
                        Result.ERROR
                    }
                }
                if (result == Result.ACTIVE || result == Result.AUTH_FAILED || result == Result.DISABLED) return result
                if (attempt + 1 < attempts) delay(700)
            }
            return result
        } finally {
            busy.set(false)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun discover(context: Context, timeout: Long): Int {
        val latch = CountDownLatch(1)
        val found = AtomicInteger(-1)
        val mdns = AdbMdns(context, AdbMdns.TLS_CONNECT) { port ->
            if (port in 1..65535 && found.compareAndSet(-1, port)) latch.countDown()
        }
        try {
            mdns.start()
            latch.await(timeout, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            return -1
        } finally {
            runCatching { mdns.stop() }
        }
        return found.get()
    }
}
