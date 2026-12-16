package moe.shizuku.manager.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.ShizukuSettings.LaunchMethod
import moe.shizuku.manager.automation.AutoStart
import moe.shizuku.manager.automation.AutoStartService
import moe.shizuku.manager.starter.Starter
import moe.shizuku.manager.utils.UserHandleCompat
import rikka.shizuku.Shizuku

class BootCompleteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Never open an encrypted key or start wireless ADB before first unlock.
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || UserHandleCompat.myUserId() != 0 || Shizuku.pingBinder()) return
        val app = context.applicationContext
        if (!AutoStart.enabled) return
        if (ShizukuSettings.getLastLaunchMode() != LaunchMethod.ROOT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AutoStartService.request(app)
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (ShizukuSettings.getLastLaunchMode() == LaunchMethod.ROOT) {
                    if (Shell.getShell().isRoot) Shell.cmd(Starter.internalCommand).exec()
                }
            } catch (e: Exception) {
                Log.w("AutoShizu", "Boot start unavailable", e)
            } finally {
                pending.finish()
            }
        }
    }
}
