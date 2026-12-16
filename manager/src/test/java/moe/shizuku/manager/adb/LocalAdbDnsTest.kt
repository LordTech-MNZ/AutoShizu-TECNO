package moe.shizuku.manager.adb

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class LocalAdbDnsTest {
    private fun response(owner: String, port: Int, id: Int = 10): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeShort(id)
            out.writeShort(0x8400)
            out.writeShort(0)
            out.writeShort(1)
            out.writeShort(0)
            out.writeShort(0)
            owner.split('.').forEach {
                val label = it.toByteArray()
                out.writeByte(label.size)
                out.write(label)
            }
            out.writeByte(0)
            out.writeShort(33)
            out.writeShort(1)
            out.writeInt(120)
            out.writeShort(7)
            out.writeShort(0)
            out.writeShort(0)
            out.writeShort(port)
            out.writeByte(0)
        }
        return bytes.toByteArray()
    }

    @Test fun acceptsAdbConnectSrv() {
        assertEquals(37123, LocalAdbDns.parse(response("adb-test._adb-tls-connect._tcp.local", 37123), 10).port)
    }

    @Test fun ignoresPairingAndOtherServices() {
        assertEquals(-1, LocalAdbDns.parse(response("adb-test._adb-tls-pairing._tcp.local", 37123), 10).port)
        assertEquals(-1, LocalAdbDns.parse(response("other._http._tcp.local", 80), 10).port)
    }

    @Test fun ignoresInvalidPort() {
        assertEquals(-1, LocalAdbDns.parse(response("adb-test._adb-tls-connect._tcp.local", 0), 10).port)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTruncation() {
        LocalAdbDns.parse(response("adb-test._adb-tls-connect._tcp.local", 37123).copyOf(13), 10)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnrelatedTransaction() {
        LocalAdbDns.parse(response("adb-test._adb-tls-connect._tcp.local", 37123, 11), 10)
    }
}
