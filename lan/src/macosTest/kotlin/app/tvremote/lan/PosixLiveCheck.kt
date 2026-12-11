@file:OptIn(ExperimentalForeignApi::class)

package app.tvremote.lan

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The iPhone's socket code (PosixLan.kt) against the real AC, run on the Mac. Does nothing unless AC_HOST is set;
 * reading the state also needs AC_ID, AC_TOKEN_FILE and AC_KEY_FILE, as for AcLiveCheck. Changes nothing.
 */
class PosixLiveCheck {
    private fun env(name: String) = getenv(name)?.toKString()

    @Test
    fun sweepFindsTheAcAndReadsItsState() = runBlocking {
        val host = env("AC_HOST") ?: return@runBlocking
        val found = findAcs(PosixLanUdp())
        println("sweep found: ${found.map { "${it.host} v${it.version} id ${it.id}" }}")
        val ac = assertNotNull(found.firstOrNull { it.host == host }, "the sweep did not find $host")
        assertTrue(findAcs(PosixLanUdp(), host).isNotEmpty(), "no answer when asked directly")

        val token = env("AC_TOKEN_FILE")?.let { readText(it) } ?: return@runBlocking
        val key = env("AC_KEY_FILE")?.let { readText(it) } ?: return@runBlocking
        val link = AcLink(PosixLanConnector(), ac.host, ac.port, ac.id, hexToBytes(token)!!, hexToBytes(key)!!)
        try {
            println("state over posix: ${link.state()}")
        } finally {
            link.close()
        }
    }
}

private fun readText(path: String): String {
    val file = platform.posix.fopen(path, "r") ?: error("can't open $path")
    try {
        val out = StringBuilder()
        kotlinx.cinterop.memScoped {
            val buffer = allocArray<kotlinx.cinterop.ByteVar>(512)
            while (platform.posix.fgets(buffer, 512, file) != null) out.append(buffer.toKString())
        }
        return out.toString().trim()
    } finally {
        platform.posix.fclose(file)
    }
}
