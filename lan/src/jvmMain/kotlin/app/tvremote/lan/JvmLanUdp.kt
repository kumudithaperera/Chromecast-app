package app.tvremote.lan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.time.Duration
import kotlin.time.TimeSource

/** UDP for Android and for checks run on a computer. A sweep sends to each address of the Wi-Fi, not a broadcast. */
class JvmLanUdp : LanUdp {
    override suspend fun ask(host: String?, ports: List<Int>, request: ByteArray, listen: Duration): List<Pair<String, ByteArray>> =
        withContext(Dispatchers.IO) {
            val targets = if (host != null) listOf(InetAddress.getByName(host)) else subnetHosts()
            val replies = mutableListOf<Pair<String, ByteArray>>()
            try {
                DatagramSocket().use { socket ->
                    targets.forEach { to ->
                        ports.forEach { port -> runCatching { socket.send(DatagramPacket(request, request.size, to, port)) } }
                    }
                    socket.soTimeout = 200
                    val buffer = ByteArray(MAX_REPLY)
                    val end = TimeSource.Monotonic.markNow() + listen
                    while (end.hasNotPassedNow()) {
                        ensureActive()
                        val packet = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(packet)
                            replies += packet.address.hostAddress to buffer.copyOf(packet.length)
                        } catch (_: SocketTimeoutException) {
                        }
                    }
                }
            } catch (e: IOException) {
                throw AcException(AcException.Kind.Unreachable, e.message)
            }
            replies
        }

    override suspend fun hosts(): List<String> = withContext(Dispatchers.IO) { subnetHosts().map { it.hostAddress } }

    /** Every address of the first private IPv4 network this device is on, at most 1022 of them. */
    private fun subnetHosts(): List<InetAddress> {
        val address = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .firstOrNull { (it.address as? Inet4Address)?.isSiteLocalAddress == true }
            ?: return emptyList()
        val self = address.address.address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }
        return subnetAddresses(self, address.networkPrefixLength.toInt()).map { ip ->
            InetAddress.getByAddress(byteArrayOf((ip ushr 24).toByte(), (ip ushr 16).toByte(), (ip ushr 8).toByte(), ip.toByte()))
        }
    }
}
