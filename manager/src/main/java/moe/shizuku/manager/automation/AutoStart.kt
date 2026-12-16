package moe.shizuku.manager.automation

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemProperties
import android.provider.Settings
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.adb.AdbAuthorizationException
import moe.shizuku.manager.adb.AdbClient
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbMdns
import moe.shizuku.manager.adb.PreferenceAdbKeyStore
import moe.shizuku.manager.adb.LocalAdbDns
import moe.shizuku.manager.starter.Starter
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException

/** Reconnects using the saved user-approved key. Never requests new authorization silently. */
object AutoStart {
    const val ENABLED = "auto_start_on_open"
    private const val PAIRED = "auto_pair_ok"
    private const val PORT = "auto_last_authorized_port"
    private val busy = AtomicBoolean(false)
    val isBusy: Boolean get() = busy.get()
    private val prefs get() = ShizukuSettings.getPreferences()
    val enabled: Boolean get() = prefs.getBoolean(ENABLED, true)
    val paired: Boolean get() = prefs.getBoolean(PAIRED, false)
    private val _status = MutableStateFlow(Result.IDLE)
    val status = _status.asStateFlow()

    enum class Result {
        IDLE, SEARCHING, CONNECTING, ACTIVE, BUSY, DISABLED, NOT_PAIRED, WIFI_OFF,
        NO_PORT, AUTH_FAILED, KEY_UNAVAILABLE, SERVER_TIMEOUT, ERROR
    }

    fun batteryExempt(context: Context): Boolean =
        runCatching { context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)

    // Missing/blocked setting is ambiguous; allow discovery instead of declaring Wi-Fi off.
    fun wirelessEnabled(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", -1) != 0 }.getOrDefault(true)

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(ENABLED, value).apply()
        if (!value) _status.value = Result.DISABLED
        else if (_status.value == Result.DISABLED) _status.value = Result.IDLE
    }

    fun statusLabel(result: Result): Int = when (result) {
        Result.IDLE -> if (paired) R.string.auto_ready else R.string.auto_pair_once
        Result.SEARCHING -> R.string.auto_searching
        Result.CONNECTING, Result.BUSY -> R.string.auto_busy
        Result.ACTIVE -> R.string.auto_active
        Result.DISABLED -> R.string.auto_disabled
        Result.NOT_PAIRED -> R.string.auto_pair_once
        Result.WIFI_OFF -> R.string.auto_wifi_off
        Result.NO_PORT -> R.string.auto_no_port
        Result.AUTH_FAILED -> R.string.auto_auth_failed
        Result.KEY_UNAVAILABLE -> R.string.auto_key_unavailable
        Result.SERVER_TIMEOUT -> R.string.auto_server_timeout
        Result.ERROR -> R.string.auto_failed
    }

    private fun finish(result: Result): Result {
        _status.value = result
        return result
    }

    /** Invoke directly on both successful pairing paths, before leaving pairing UI. */
    @RequiresApi(Build.VERSION_CODES.R)
    suspend fun afterPairing(context: Context): Result {
        prefs.edit().putBoolean(PAIRED, true).putBoolean(ENABLED, true).apply()
        ShizukuSettings.setLastLaunchMode(ShizukuSettings.LaunchMethod.ADB)
        // If Android blocks a new foreground service, the pairing service can still
        // finish this immediate attempt. Opening the app starts the monitor later.
        AutoStartService.request(context)
        return start(context)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    suspend fun start(context: Context, explicitPort: Int = 0): Result {
        if (!enabled) return finish(Result.DISABLED)
        if (Shizuku.pingBinder()) return finish(Result.ACTIVE)
        if (!paired) return finish(Result.NOT_PAIRED)
        if (!wirelessEnabled(context)) return finish(Result.WIFI_OFF)
        if (!busy.compareAndSet(false, true)) return Result.BUSY
        val app = context.applicationContext
        try {
            return withContext(Dispatchers.IO) {
                _status.value = Result.SEARCHING
                val key = try {
                    AdbKey(PreferenceAdbKeyStore(prefs), "autoshizu", requireExisting = true)
                } catch (e: Exception) {
                    Log.w("AutoShizu", "Saved key unavailable", e)
                    return@withContext finish(Result.KEY_UNAVAILABLE)
                }
                val tried = mutableSetOf<Int>()
                var last = Result.NO_PORT
                var authenticated = false
                suspend fun attempt(port: Int): Result? {
                    if (port !in 1..65535 || !tried.add(port)) return null
                    if (!enabled || !wirelessEnabled(app)) return Result.DISABLED
                    if (Shizuku.pingBinder()) return Result.ACTIVE
                    _status.value = Result.CONNECTING
                    return try {
                        AdbClient("127.0.0.1", port, key, 2500, 8000, requireTls = true).use { client ->
                            client.connect()
                            authenticated = true
                            if (!enabled) return Result.DISABLED
                            prefs.edit().putInt(PORT, port).apply()
                            client.shellCommand(Starter.internalCommand) { output ->
                                Log.d("AutoShizu", String(output).take(1024))
                            }
                        }
                        repeat(40) {
                            if (Shizuku.pingBinder()) return Result.ACTIVE
                            if (!enabled) return Result.DISABLED
                            delay(250)
                        }
                        Result.SERVER_TIMEOUT
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        if (Shizuku.pingBinder()) return Result.ACTIVE
                        Log.w("AutoShizu", "Local ADB port $port failed", e)
                        val message = e.message.orEmpty().lowercase()
                        when {
                            authenticated -> Result.SERVER_TIMEOUT
                            e is AdbAuthorizationException -> Result.AUTH_FAILED
                            e is SSLHandshakeException && (message.contains("certificate_required") || message.contains("bad_certificate") || message.contains("unknown_ca")) -> Result.AUTH_FAILED
                            else -> Result.ERROR
                        }
                    }
                }

                // System-reported port first, then the last successfully authenticated
                // port. A stale cache never prevents a new discovery.
                val reported = runCatching { SystemProperties.getInt("service.adb.tls.port", -1) }.getOrDefault(-1)
                for (port in listOf(explicitPort, reported, prefs.getInt(PORT, -1))) {
                    val result = attempt(port) ?: continue
                    last = result
                    if (result == Result.ACTIVE || result == Result.DISABLED || authenticated) return@withContext finish(result)
                }
                // Always re-discover after a stale/unreachable cache. mDNS can be slow
                // immediately after pairing or when HiOS restores the Wi-Fi network.
                repeat(2) {
                    if (!enabled) return@withContext finish(Result.DISABLED)
                    if (!wirelessEnabled(app)) return@withContext finish(Result.WIFI_OFF)
                    _status.value = Result.SEARCHING
                    val nsdPort = discover(app, 8500)
                    val port = if (nsdPort in 1..65535) nsdPort else LocalAdbDns.discover(app)
                    val result = attempt(port)
                    if (result != null) {
                        last = result
                        if (result == Result.ACTIVE || result == Result.DISABLED || authenticated) return@withContext finish(result)
                    }
                    if (it == 0) delay(700)
                }
                finish(last)
            }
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
