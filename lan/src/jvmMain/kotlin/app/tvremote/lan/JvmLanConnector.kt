package app.tvremote.lan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** Plain TCP for Android and for checks run on a computer. */
class JvmLanConnector(private val connectTimeoutMillis: Int = 5_000) : LanConnector {
    override suspend fun connect(host: String, port: Int): LanSocket = withContext(Dispatchers.IO) {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(host, port), connectTimeoutMillis)
            // Short read timeouts let a cancelled read (the caller's answer timeout) return quickly.
            socket.soTimeout = 250
            JvmSocket(socket)
        } catch (e: IOException) {
            socket.close()
            throw AcException(AcException.Kind.Unreachable, e.message)
        }
    }
}

private class JvmSocket(private val socket: Socket) : LanSocket {
    private val input = socket.getInputStream()
    private val output = socket.getOutputStream()
    private val buffer = ByteArray(4096)

    override suspend fun read(): ByteArray? = withContext(Dispatchers.IO) {
        var n: Int
        do {
            ensureActive()
            n = try {
                input.read(buffer)
            } catch (_: SocketTimeoutException) {
                TIMED_OUT
            } catch (e: IOException) {
                throw AcException(AcException.Kind.Unreachable, e.message)
            }
        } while (n == TIMED_OUT)
        if (n < 0) null else buffer.copyOf(n)
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        try {
            output.write(bytes)
            output.flush()
        } catch (e: IOException) {
            throw AcException(AcException.Kind.Unreachable, e.message)
        }
    }

    override fun close() = socket.close()

    private companion object {
        const val TIMED_OUT = -2
    }
}
