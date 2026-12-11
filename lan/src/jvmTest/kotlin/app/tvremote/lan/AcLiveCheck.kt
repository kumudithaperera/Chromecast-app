package app.tvremote.lan

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Checks against the real AC on this Wi-Fi. Skipped unless the environment names it:
 *
 *   AC_HOST=192.168.0.109 ./gradlew :lan:jvmTest --tests '*AcLiveCheck*'
 *
 * The state check also needs AC_ID and files holding the token and key as hex (AC_TOKEN_FILE, AC_KEY_FILE),
 * so they stay out of shell history. Prints the state, never the token or key. Only changesTheTargetAndRestoresIt (AC_CHANGE=1) changes the AC.
 */
class AcLiveCheck {
    private val host = System.getenv("AC_HOST")

    @Test
    fun answersDiscovery() {
        assumeTrue("AC_HOST not set", host != null)
        val info = DatagramSocket().use { socket ->
            socket.soTimeout = 2_000
            AcDiscovery.ports.firstNotNullOfOrNull { port ->
                socket.send(DatagramPacket(AcDiscovery.request, AcDiscovery.request.size, InetAddress.getByName(host), port))
                val buffer = ByteArray(1024)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                    AcDiscovery.parse(packet.address.hostAddress, buffer.copyOf(packet.length))
                } catch (_: SocketTimeoutException) {
                    null
                }
            }
        }
        assertNotNull(info, "no discovery answer from $host (a firewall can drop the reply)")
        println("AC: version ${info.version}, type 0x${info.type.toString(16)}, port ${info.port}, id ${info.id}, name ${info.name}")
        assertEquals(0xAC, info.type)
    }

    @Test
    fun sweepFindsTheAc() = runBlocking {
        assumeTrue("AC_HOST not set", host != null)
        val found = findAcs(JvmLanUdp())
        println("sweep found: ${found.map { "${it.host} v${it.version}" }}")
        assertNotNull(found.firstOrNull { it.host == host }, "the sweep did not find $host")
        Unit
    }

    @Test
    fun readsTheState() = runBlocking {
        val id = System.getenv("AC_ID")
        val tokenFile = System.getenv("AC_TOKEN_FILE")
        val keyFile = System.getenv("AC_KEY_FILE")
        assumeTrue("AC_HOST, AC_ID, AC_TOKEN_FILE and AC_KEY_FILE not all set", host != null && id != null && tokenFile != null && keyFile != null)
        val token = assertNotNull(hexToBytes(File(tokenFile).readText()), "token file is not hex")
        val key = assertNotNull(hexToBytes(File(keyFile).readText()), "key file is not hex")
        val link = AcLink(JvmLanConnector(), host, 6444, id.toLong(), token, key)
        try {
            println("AC state: ${link.state()}")
        } finally {
            link.close()
        }
    }

    /**
     * Changes the real AC: lowers the target by one degree, reads it back, then restores the original state.
     * Runs only with AC_CHANGE=1 on top of the variables above.
     */
    @Test
    fun changesTheTargetAndRestoresIt() = runBlocking {
        val id = System.getenv("AC_ID")
        val tokenFile = System.getenv("AC_TOKEN_FILE")
        val keyFile = System.getenv("AC_KEY_FILE")
        assumeTrue(
            "AC_CHANGE=1 and AC_HOST, AC_ID, AC_TOKEN_FILE, AC_KEY_FILE not all set",
            System.getenv("AC_CHANGE") == "1" && host != null && id != null && tokenFile != null && keyFile != null,
        )
        val token = assertNotNull(hexToBytes(File(tokenFile).readText()), "token file is not hex")
        val key = assertNotNull(hexToBytes(File(keyFile).readText()), "key file is not hex")
        val link = AcLink(JvmLanConnector(), host, 6444, id.toLong(), token, key)
        try {
            val before = link.state()
            println("before:   target ${before.target}, mode ${before.mode}, power ${before.power}")
            val changed = link.apply(before.copy(target = before.target - 1))
            println("set:      target ${changed.target}")
            delay(1_500)
            val readBack = link.state()
            println("read back: target ${readBack.target}")
            val restored = link.apply(before)
            delay(1_500)
            val after = link.state()
            println("restored: target ${after.target}, mode ${after.mode}, power ${after.power} (answer to restore: ${restored.target})")
            assertEquals(before.target - 1, readBack.target)
            assertEquals(before.target, after.target)
            assertEquals(before.mode, after.mode)
            assertEquals(before.power, after.power)
        } finally {
            link.close()
        }
    }

    /**
     * Flips the real AC's display light, reads it back, then flips it again to put it as it was.
     * Runs only with AC_CHANGE=1 on top of the variables above.
     */
    @Test
    fun flipsTheDisplayLightAndRestoresIt() = runBlocking {
        val id = System.getenv("AC_ID")
        val tokenFile = System.getenv("AC_TOKEN_FILE")
        val keyFile = System.getenv("AC_KEY_FILE")
        assumeTrue(
            "AC_CHANGE=1 and AC_HOST, AC_ID, AC_TOKEN_FILE, AC_KEY_FILE not all set",
            System.getenv("AC_CHANGE") == "1" && host != null && id != null && tokenFile != null && keyFile != null,
        )
        val token = assertNotNull(hexToBytes(File(tokenFile).readText()), "token file is not hex")
        val key = assertNotNull(hexToBytes(File(keyFile).readText()), "key file is not hex")
        val link = AcLink(JvmLanConnector(), host, 6444, id.toLong(), token, key)
        try {
            val before = link.state()
            println("before:    display ${if (before.displayOn) "on" else "off"} (power ${before.power})")
            val flipped = link.toggleDisplay()
            println("toggle answered: display ${if (flipped.displayOn) "on" else "off"}")
            delay(2_000)
            val readBack = link.state()
            println("read back: display ${if (readBack.displayOn) "on" else "off"}")
            val restored = link.toggleDisplay()
            delay(2_000)
            val after = link.state()
            println("restored:  display ${if (after.displayOn) "on" else "off"} (answer to restore: ${if (restored.displayOn) "on" else "off"})")
            assertEquals(!before.displayOn, readBack.displayOn)
            assertEquals(before.displayOn, after.displayOn)
            assertEquals(before.power, after.power)
            assertEquals(before.target, after.target)
        } finally {
            link.close()
        }
    }
}
