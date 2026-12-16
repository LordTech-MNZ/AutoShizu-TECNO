package moe.shizuku.manager.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import moe.shizuku.manager.MainActivity
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import rikka.shizuku.Shizuku

/** User-visible monitor. It only reconnects to the phone's authorized local ADB. */
@RequiresApi(Build.VERSION_CODES.R)
class AutoStartService : Service() {
    companion object {
        private const val CHANNEL = "autoshizu_auto"
        private const val ID = 20
        private const val STOP = "org.autoshizu.tecno.fork.STOP_AUTOMATION"

        fun request(context: Context, port: Int = 0): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !AutoStart.enabled || !AutoStart.paired) return false
            return runCatching {
                context.startForegroundService(Intent(context, AutoStartService::class.java).putExtra("port", port))
                true
            }.getOrElse {
                Log.w("AutoShizu", "Background monitor not allowed", it)
                false
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AutoStartService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wake = Channel<Int>(Channel.CONFLATED)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.auto_start_title), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            AutoStart.setEnabled(false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!AutoStart.enabled || !AutoStart.paired || ShizukuSettings.getLastLaunchMode() == ShizukuSettings.LaunchMethod.ROOT) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(ID, notification(AutoStart.status.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            Log.w("AutoShizu", "Foreground monitor unavailable", e)
            stopSelf()
            return START_NOT_STICKY
        }
        wake.trySend(intent?.getIntExtra("port", 0) ?: 0)
        if (!started) {
            started = true
            scope.launch {
                AutoStart.status.collect { result ->
                    getSystemService(NotificationManager::class.java).notify(ID, notification(result))
                }
            }
            scope.launch {
                var port = wake.receive()
                while (AutoStart.enabled && AutoStart.paired) {
                    if (ShizukuSettings.getLastLaunchMode() == ShizukuSettings.LaunchMethod.ROOT) break
                    val result = AutoStart.start(this@AutoStartService, port)
                    // Never hammer a denied connection, or treat discovery failure
                    // as a revoked pairing. New authorization can be initiated by the user.
                    val delayMs = when (result) {
                        AutoStart.Result.ACTIVE -> 25000L
                        AutoStart.Result.BUSY -> 3000L
                        AutoStart.Result.AUTH_FAILED, AutoStart.Result.KEY_UNAVAILABLE -> 120000L
                        else -> 20000L
                    }
                    port = withTimeoutOrNull(delayMs) { wake.receive() } ?: 0
                }
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun notification(result: AutoStart.Result): Notification {
        val open = PendingIntent.getActivity(this, 20, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 21, Intent(this, AutoStartService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_system_icon)
            .setContentTitle(getString(R.string.auto_start_title))
            .setContentText(getString(AutoStart.statusLabel(result)))
            .setStyle(Notification.BigTextStyle().bigText(getString(AutoStart.statusLabel(result))))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.auto_pause), stop).build())
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
