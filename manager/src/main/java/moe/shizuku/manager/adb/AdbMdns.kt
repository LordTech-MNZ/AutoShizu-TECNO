package moe.shizuku.manager.adb

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.lifecycle.Observer
import java.net.InetAddress
import java.net.NetworkInterface

/** Only resolves services advertised by this phone; never connects to another device. */
@RequiresApi(Build.VERSION_CODES.R)
class AdbMdns(
    context: Context, private val serviceType: String,
    private val observer: Observer<Int>
) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val nsdManager = app.getSystemService(NsdManager::class.java)
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val wifi = app.getSystemService(WifiManager::class.java)
    private var multicast: WifiManager.MulticastLock? = null
    @Volatile private var registered = false
    @Volatile private var running = false
    private var serviceName: String? = null
    private val pending = ArrayDeque<NsdServiceInfo>()
    private val seen = mutableSetOf<String>()
    private var resolving = false

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) {
            registered = true
            if (!running) runCatching { nsdManager.stopServiceDiscovery(this) }
        }
        override fun onStartDiscoveryFailed(type: String, error: Int) {
            Log.w(TAG, "Discovery start failed: $error ($type)")
            registered = false
            handler.post { if (running) releaseLock() }
        }
        override fun onDiscoveryStopped(type: String) { registered = false }
        override fun onStopDiscoveryFailed(type: String, error: Int) {
            registered = false
            Log.w(TAG, "Discovery stop failed: $error")
        }
        override fun onServiceFound(info: NsdServiceInfo) {
            handler.post {
                if (running && seen.add(info.serviceName)) {
                    pending.addLast(info)
                    resolveNext()
                }
            }
        }
        override fun onServiceLost(info: NsdServiceInfo) {
            handler.post {
                seen.remove(info.serviceName)
                if (running && info.serviceName == serviceName) observer.onChanged(-1)
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        try {
            multicast = wifi?.createMulticastLock("AutoShizu:mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Multicast lock unavailable", e)
        }
        try {
            nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            running = false
            releaseLock()
            Log.w(TAG, "Discovery unavailable", e)
        }
    }

    fun stop() {
        running = false
        if (registered) runCatching { nsdManager.stopServiceDiscovery(listener) }
        handler.post {
            pending.clear()
            seen.clear()
            resolving = false
        }
        releaseLock()
    }

    @Synchronized private fun releaseLock() {
        runCatching { multicast?.let { if (it.isHeld) it.release() } }
        multicast = null
    }

    private fun resolveNext() {
        if (!running || resolving || pending.isEmpty()) return
        val info = pending.removeFirst()
        resolve(info, 0)
    }

    private fun resolve(info: NsdServiceInfo, retry: Int) {
        if (!running) return
        resolving = true
        try {
            nsdManager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, error: Int) {
                    handler.post {
                        if (!running) return@post
                        if (retry < 2) handler.postDelayed({ resolve(info, retry + 1) }, 350L * (retry + 1))
                        else {
                            Log.w(TAG, "Resolution failed: $error")
                            resolving = false
                            resolveNext()
                        }
                    }
                }
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    handler.post {
                        if (!running) return@post
                        resolving = false
                        val host = resolved.host
                        if (resolved.port in 1..65535 && host != null && isLocal(host)) {
                            serviceName = resolved.serviceName
                            Log.i(TAG, "Local $serviceType port resolved: ${resolved.port}")
                            observer.onChanged(resolved.port)
                        }
                        resolveNext()
                    }
                }
            })
        } catch (e: Exception) {
            resolving = false
            Log.w(TAG, "Resolution unavailable", e)
            handler.postDelayed({ resolveNext() }, 350)
        }
    }

    private fun isLocal(host: InetAddress): Boolean {
        if (host.isLoopbackAddress) return true
        // Compare raw addresses to disregard IPv6 scope suffix differences.
        fun matches(address: InetAddress) = host.address.contentEquals(address.address)
        val fromConnectivity = runCatching {
            connectivity.allNetworks.any { network ->
                connectivity.getLinkProperties(network)?.linkAddresses?.any { matches(it.address) } == true
            }
        }.getOrDefault(false)
        if (fromConnectivity) return true
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.asSequence()?.any { iface ->
                iface.inetAddresses.asSequence().any { matches(it) }
            } == true
        }.getOrDefault(false)
    }

    companion object {
        const val TLS_CONNECT = "_adb-tls-connect._tcp"
        const val TLS_PAIRING = "_adb-tls-pairing._tcp"
        const val TAG = "AdbMdns"
    }
}
