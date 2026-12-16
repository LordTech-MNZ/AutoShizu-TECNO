package moe.shizuku.manager.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.text.method.LinkMovementMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.annotation.RequiresApi
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import moe.shizuku.manager.R
import moe.shizuku.manager.adb.AdbPairingTutorialActivity
import moe.shizuku.manager.automation.AutoStart
import moe.shizuku.manager.databinding.HomeItemContainerBinding
import moe.shizuku.manager.databinding.HomeStartWirelessAdbBinding
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.starter.StarterActivity
import moe.shizuku.manager.utils.EnvironmentUtils
import rikka.core.content.asActivity
import rikka.html.text.HtmlCompat
import rikka.recyclerview.BaseViewHolder
import rikka.recyclerview.BaseViewHolder.Creator
import rikka.shizuku.Shizuku

class StartWirelessAdbViewHolder(private val binding: HomeStartWirelessAdbBinding, root: View) :
    BaseViewHolder<Any?>(root) {

    companion object {
        val CREATOR = Creator<Any> { inflater: LayoutInflater, parent: ViewGroup? ->
            val outer = HomeItemContainerBinding.inflate(inflater, parent, false)
            val inner = HomeStartWirelessAdbBinding.inflate(inflater, outer.root, true)
            StartWirelessAdbViewHolder(inner, outer.root)
        }
    }

    init {
        binding.button1.setOnClickListener { v -> onAdbClicked(v.context) }
        binding.button2.setOnClickListener { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MaterialAlertDialogBuilder(v.context)
                    .setMessage(R.string.auto_repair_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.auto_repair) { _, _ -> onPairClicked(v.context) }
                    .show()
            }
        }
        binding.button3.setOnClickListener { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) showPortDialog(v.context)
        }
        binding.batteryButton.setOnClickListener { v ->
            v.context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${v.context.packageName}")))
        }
        binding.debuggingButton.setOnClickListener { v ->
            v.context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }
        render()
    }

    override fun onBind(payloads: MutableList<Any>) {
        super.onBind(payloads)
        render()
    }

    private fun render() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            binding.autoTitle.setText(R.string.home_wireless_adb_title)
            binding.text1.movementMethod = LinkMovementMethod.getInstance()
            binding.text1.text = context.getString(R.string.home_wireless_adb_description_pre_11)
                .toHtml(HtmlCompat.FROM_HTML_OPTION_TRIM_WHITESPACE)
            binding.button1.setText(R.string.home_root_button_start)
            binding.button2.isVisible = false
            binding.button3.isVisible = false
            binding.batteryButton.isVisible = false
            binding.debuggingButton.isVisible = false
            return
        }
        val paired = AutoStart.paired
        val active = Shizuku.pingBinder()
        val result = if (active) AutoStart.Result.ACTIVE
            else if (!paired) AutoStart.Result.NOT_PAIRED
            else if (!AutoStart.enabled) AutoStart.Result.DISABLED
            else AutoStart.status.value
        val batteryExempt = AutoStart.batteryExempt(context)
        binding.autoTitle.setText(R.string.auto_card_title)
        binding.text1.text = buildString {
            append(context.getString(AutoStart.statusLabel(result)))
            if (paired) {
                append("\n\n")
                append(context.getString(R.string.auto_saved_pair))
            }
            if (!batteryExempt) {
                append("\n\n")
                append(context.getString(R.string.auto_battery_warning))
            }
        }
        binding.button1.setText(when {
            active && AutoStart.enabled -> R.string.auto_connected
            active -> R.string.auto_resume
            !paired -> R.string.auto_pair_button
            else -> R.string.auto_connect
        })
        val working = result in listOf(AutoStart.Result.SEARCHING, AutoStart.Result.CONNECTING, AutoStart.Result.BUSY)
        binding.button1.isEnabled = (!active || !AutoStart.enabled) && !working
        val recovery = result in listOf(AutoStart.Result.AUTH_FAILED, AutoStart.Result.KEY_UNAVAILABLE,
            AutoStart.Result.NO_PORT, AutoStart.Result.ERROR, AutoStart.Result.SERVER_TIMEOUT)
        binding.button2.setText(R.string.auto_repair)
        binding.button2.isVisible = paired && !active && recovery && !working
        binding.button3.setText(R.string.auto_manual_port)
        binding.button3.isVisible = paired && !active && recovery && !working
        binding.batteryButton.isVisible = !batteryExempt
        binding.debuggingButton.isVisible = !AutoStart.wirelessEnabled(context)
    }

    private fun onAdbClicked(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (AutoStart.paired) context.asActivity<HomeActivity>().connectAutomatically()
            else onPairClicked(context)
            return
        }
        val port = EnvironmentUtils.getAdbTcpPort()
        if (port > 0) {
            context.startActivity(Intent(context, StarterActivity::class.java).apply {
                putExtra(StarterActivity.EXTRA_IS_ROOT, false)
                putExtra(StarterActivity.EXTRA_HOST, "127.0.0.1")
                putExtra(StarterActivity.EXTRA_PORT, port)
            })
        } else {
            WadbNotEnabledDialogFragment().show(context.asActivity<FragmentActivity>().supportFragmentManager)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun showPortDialog(context: Context) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = context.getString(R.string.auto_manual_port)
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.auto_manual_port)
            .setMessage(R.string.auto_manual_description)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.auto_connect, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val port = input.text.toString().toIntOrNull()
                if (port == null || port !in 1..65535) input.error = context.getString(R.string.dialog_adb_invalid_port)
                else {
                    context.asActivity<HomeActivity>().connectAutomatically(port)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun onPairClicked(context: Context) {
        if ((context.display?.displayId ?: -1) > 0) {
            AdbPairDialogFragment().show(context.asActivity<FragmentActivity>().supportFragmentManager)
        } else {
            context.startActivity(Intent(context, AdbPairingTutorialActivity::class.java))
        }
    }
}
