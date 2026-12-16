package moe.shizuku.manager.adb

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlin.random.Random

/**
 * Bounded DNS-SD fallback for firmware where Android NSD never calls back.
 * Queries just the standard mDNS ADB-connect service on the phone's own Wi-Fi
 * address and multicast group. Responses from other devices are ignored.
 * A returned port must still authenticate via loopback TLS.
 */
object LocalAdbDns {
    private const val SERVICE = "_adb-tls-connect._tcp.local"
    private const val PTR = 12
    private const val SRV = 33
    private const val DNS_PORT = 5353

    fun discover(context: Context): Int {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val addresses = runCatching {
            connectivity.allNetworks
                .filter { connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
                .flatMap { connectivity.getLinkProperties(it)?.linkAddresses.orEmpty() }
                .map { it.address }
                .filterIsInstance<Inet4Address>()
                .distinct()
                .take(2)
        }.getOrDefault(emptyList())
        if (addresses.isEmpty()) return -1
        val lock = runCatching {
            context.applicationContext.getSystemService(WifiManager::class.java)
                .createMulticastLock("AutoShizu:localDNS").apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        try {
            for (address in addresses) {
                try {
                    DatagramSocket(InetSocketAddress(address, 0)).use { socket ->
                        val id = Random.nextInt(1, 65536)
                        val multicast = InetAddress.getByName("224.0.0.251")
                        fun send(name: String, type: Int) {
                            val bytes = query(id, name, type)
                            socket.send(DatagramPacket(bytes, bytes.size, address, DNS_PORT))
                            runCatching { socket.send(DatagramPacket(bytes, bytes.size, multicast, DNS_PORT)) }
                        }
                        send(SERVICE, PTR)
                        val queried = mutableSetOf<String>()
                        val deadline = SystemClock.elapsedRealtime() + 2000
                        val buffer = ByteArray(4096)
                        while (SystemClock.elapsedRealtime() < deadline) {
                            socket.soTimeout = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1).toInt()
                            val packet = DatagramPacket(buffer, buffer.size)
                            try {
                                socket.receive(packet)
                            } catch (_: SocketTimeoutException) {
                                break
                            }
                            if (packet.address != address || packet.port != DNS_PORT) continue
                            val records = runCatching { parse(packet.data.copyOf(packet.length), id) }.getOrNull() ?: continue
                            if (records.port > 0) return records.port
                            for (instance in records.instances) {
                                if (queried.size < 3 && queried.add(instance)) send(instance, SRV)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.d("AutoShizu", "Local DNS-SD fallback unavailable", e)
                }
            }
        } finally {
            runCatching { lock?.let { if (it.isHeld) it.release() } }
        }
        return -1
    }

    private fun query(id: Int, name: String, type: Int): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeShort(id)
            out.writeShort(0)
            out.writeShort(1)
            repeat(3) { out.writeShort(0) }
            name.split('.').forEach { label ->
                val data = label.toByteArray(Charsets.US_ASCII)
                require(data.size in 1..63)
                out.writeByte(data.size)
                out.write(data)
            }
            out.writeByte(0)
            out.writeShort(type)
            out.writeShort(0x8001) // IN, request unicast reply
        }
        return bytes.toByteArray()
    }

    internal data class Records(val port: Int, val instances: List<String>)

    internal fun parse(data: ByteArray, id: Int): Records {
        require(data.size >= 12)
        fun u8(i: Int): Int = data[i].toInt() and 255
        fun u16(i: Int): Int = (u8(i) shl 8) or u8(i + 1)
        require(u16(0) == id || u16(0) == 0)
        require(u16(2) and 0x8000 != 0)
        fun name(start: Int): Pair<String, Int> {
            var pos = start
            var next = -1
            val labels = mutableListOf<String>()
            val visited = mutableSetOf<Int>()
            repeat(128) {
                require(pos in data.indices && visited.add(pos))
                val n = u8(pos++)
                if (n == 0) return labels.joinToString(".").lowercase() to if (next < 0) pos else next
                if (n and 0xc0 == 0xc0) {
                    require(pos < data.size)
                    val target = ((n and 63) shl 8) or u8(pos++)
                    if (next < 0) next = pos
                    pos = target
                } else {
                    require(n in 1..63 && pos + n <= data.size)
                    labels.add(data.copyOfRange(pos, pos + n).toString(Charsets.US_ASCII))
                    pos += n
                }
            }
            error("DNS name too long")
        }
        var pos = 12
        val qd = u16(4)
        require(qd <= 16)
        repeat(qd) { pos = name(pos).second + 4; require(pos <= data.size) }
        val total = u16(6) + u16(8) + u16(10)
        require(total <= 128)
        val instances = mutableListOf<String>()
        repeat(total) {
            val (owner, next) = name(pos)
            pos = next
            require(pos + 10 <= data.size)
            val type = u16(pos)
            val clazz = u16(pos + 2) and 0x7fff
            val size = u16(pos + 8)
            pos += 10
            require(pos + size <= data.size)
            if (clazz == 1 && type == SRV && size >= 7 && owner.endsWith(".$SERVICE")) {
                val port = u16(pos + 4)
                if (port in 1..65535) return Records(port, instances)
            }
            if (clazz == 1 && type == PTR && owner == SERVICE && size > 0) {
                val instance = name(pos).first
                if (instance.endsWith(".$SERVICE")) instances.add(instance)
            }
            pos += size
        }
        return Records(-1, instances)
    }
}
