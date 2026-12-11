@file:OptIn(ExperimentalForeignApi::class)

package app.tvremote.lan

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import platform.posix.AF_INET
import platform.posix.EAGAIN
import platform.posix.EINPROGRESS
import platform.posix.EINTR
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.INET_ADDRSTRLEN
import platform.posix.IPPROTO_TCP
import platform.posix.O_NONBLOCK
import platform.posix.POLLIN
import platform.posix.POLLOUT
import platform.posix.SOCK_DGRAM
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.SO_NOSIGPIPE
import platform.posix.TCP_NODELAY
import platform.posix.close
import platform.posix.connect
import platform.posix.errno
import platform.posix.fcntl
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.posix.getsockopt
import platform.darwin.ifaddrs
import platform.darwin.inet_ntop
import platform.darwin.inet_pton
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.recv
import platform.posix.recvfrom
import platform.posix.send
import platform.posix.sendto
import platform.posix.setsockopt
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import kotlin.concurrent.AtomicInt
import kotlin.time.Duration
import kotlin.time.TimeSource

// BSD sockets for iOS (and macOS in tests). Every wait is a short poll() so cancelling a coroutine stops it quickly.
// Plain sockets need only the Local Network permission on iOS, not the multicast entitlement a broadcast needs.

/** Plain TCP to a device on the Wi-Fi. */
class PosixLanConnector(private val connectTimeoutMillis: Int = 5_000) : LanConnector {
    override suspend fun connect(host: String, port: Int): LanSocket = withContext(Dispatchers.IO) {
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd < 0) unreachable("socket")
        try {
            prepare(fd)
            option(fd, IPPROTO_TCP, TCP_NODELAY)
            val started = memScoped {
                val address = ipv4(host, port) ?: unreachable("bad address $host")
                connect(fd, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
            }
            if (started != 0 && errno != EINPROGRESS) unreachable("connect")
            if (started != 0) {
                var waited = 0
                while (!ready(fd, POLLOUT.toShort())) {
                    ensureActive()
                    waited += WAIT_MILLIS
                    if (waited >= connectTimeoutMillis) unreachable("connect timed out")
                }
                val error = memScoped {
                    val value = alloc<IntVar>()
                    val size = alloc<socklen_tVar>().apply { this.value = sizeOf<IntVar>().convert() }
                    getsockopt(fd, SOL_SOCKET, SO_ERROR, value.ptr, size.ptr)
                    value.value
                }
                if (error != 0) unreachable("connect error $error")
            }
            PosixSocket(fd)
        } catch (e: Throwable) {
            close(fd)
            throw e
        }
    }
}

private class PosixSocket(private val fd: Int) : LanSocket {
    private val closed = AtomicInt(0)
    private val buffer = ByteArray(4096)

    override suspend fun read(): ByteArray? = withContext(Dispatchers.IO) {
        while (true) {
            ensureActive()
            if (closed.value != 0) return@withContext null
            if (!ready(fd, POLLIN.toShort())) continue
            val n = buffer.usePinned { recv(fd, it.addressOf(0), buffer.size.convert(), 0) }.toInt()
            when {
                n > 0 -> return@withContext buffer.copyOf(n)
                n == 0 -> return@withContext null
                errno == EAGAIN || errno == EINTR -> continue
                else -> unreachable("recv")
            }
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        var sent = 0
        while (sent < bytes.size) {
            ensureActive()
            if (closed.value != 0) unreachable("closed")
            val n = bytes.usePinned { send(fd, it.addressOf(sent), (bytes.size - sent).convert(), 0) }.toInt()
            when {
                n >= 0 -> sent += n
                errno == EAGAIN || errno == EINTR -> ready(fd, POLLOUT.toShort())
                else -> unreachable("send")
            }
        }
    }

    override fun close() {
        if (closed.compareAndSet(0, 1)) close(fd)
    }
}

/** UDP on the Wi-Fi: one address, or a sweep of every address on the phone's network. */
class PosixLanUdp : LanUdp {
    override suspend fun ask(host: String?, ports: List<Int>, request: ByteArray, listen: Duration): List<Pair<String, ByteArray>> =
        withContext(Dispatchers.IO) {
            val targets = if (host != null) listOf(host) else subnetHosts()
            val fd = socket(AF_INET, SOCK_DGRAM, 0)
            if (fd < 0) unreachable("socket")
            val replies = mutableListOf<Pair<String, ByteArray>>()
            try {
                prepare(fd)
                memScoped {
                    targets.forEach { to ->
                        ports.forEach { port ->
                            val address = ipv4(to, port) ?: return@forEach
                            // A burst can fill the send buffer; wait for room once, then move on.
                            repeat(2) {
                                val n = request.usePinned {
                                    sendto(fd, it.addressOf(0), request.size.convert(), 0, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
                                }
                                if (n >= 0) return@forEach
                                ready(fd, POLLOUT.toShort())
                            }
                        }
                    }
                }
                val buffer = ByteArray(MAX_REPLY)
                val end = TimeSource.Monotonic.markNow() + listen
                while (end.hasNotPassedNow()) {
                    ensureActive()
                    if (!ready(fd, POLLIN.toShort())) continue
                    memScoped {
                        val from = alloc<sockaddr_in>()
                        val size = alloc<socklen_tVar>().apply { value = sizeOf<sockaddr_in>().convert() }
                        val n = buffer.usePinned { recvfrom(fd, it.addressOf(0), buffer.size.convert(), 0, from.ptr.reinterpret(), size.ptr) }.toInt()
                        if (n > 0) {
                            val text = allocArray<ByteVar>(INET_ADDRSTRLEN)
                            inet_ntop(AF_INET, from.sin_addr.ptr, text, INET_ADDRSTRLEN.convert())
                            replies += text.toKString() to buffer.copyOf(n)
                        }
                    }
                }
            } finally {
                close(fd)
            }
            replies
        }

    override suspend fun hosts(): List<String> = withContext(Dispatchers.IO) { subnetHosts() }

    /** The other addresses on the Wi-Fi (en0), or on the first other private IPv4 network. */
    private fun subnetHosts(): List<String> = memScoped {
        val list = allocPointerTo<ifaddrs>()
        if (getifaddrs(list.ptr) != 0) return emptyList()
        try {
            var best: Pair<Int, Int>? = null
            var cursor: CPointer<ifaddrs>? = list.value
            while (cursor != null) {
                val entry = cursor.pointed
                val addr = entry.ifa_addr
                val mask = entry.ifa_netmask
                if (addr != null && mask != null && addr.pointed.sa_family.toInt() == AF_INET) {
                    val self = hostOrder(addr.reinterpret<sockaddr_in>().pointed.sin_addr.s_addr)
                    val prefix = hostOrder(mask.reinterpret<sockaddr_in>().pointed.sin_addr.s_addr).countOneBits()
                    val name = entry.ifa_name?.toKString()
                    if (isPrivate(self) && (best == null || name == "en0")) best = self to prefix
                }
                cursor = entry.ifa_next
            }
            val (self, prefix) = best ?: return emptyList()
            subnetAddresses(self, prefix).map { ip -> "${ip ushr 24 and 0xFF}.${ip ushr 16 and 0xFF}.${ip ushr 8 and 0xFF}.${ip and 0xFF}" }
        } finally {
            freeifaddrs(list.value)
        }
    }
}

private const val WAIT_MILLIS = 100

private fun unreachable(why: String): Nothing = throw AcException(AcException.Kind.Unreachable, why)

/** Non-blocking, and no SIGPIPE when the other side has gone. */
private fun prepare(fd: Int) {
    fcntl(fd, F_SETFL, fcntl(fd, F_GETFL, 0) or O_NONBLOCK)
    option(fd, SOL_SOCKET, SO_NOSIGPIPE)
}

private fun option(fd: Int, level: Int, name: Int) = memScoped {
    val one = alloc<IntVar>().apply { value = 1 }
    setsockopt(fd, level, name, one.ptr, sizeOf<IntVar>().convert())
}

/** Waits up to [WAIT_MILLIS] for [events] on [fd]. */
private fun ready(fd: Int, events: Short): Boolean = memScoped {
    val p = alloc<pollfd>().apply {
        this.fd = fd
        this.events = events
    }
    poll(p.ptr, 1u, WAIT_MILLIS) > 0
}

private fun MemScope.ipv4(host: String, port: Int): sockaddr_in? {
    val a = alloc<sockaddr_in>()
    a.sin_len = sizeOf<sockaddr_in>().convert()
    a.sin_family = AF_INET.convert()
    // Network byte order on a little-endian CPU.
    a.sin_port = (((port and 0xFF) shl 8) or ((port shr 8) and 0xFF)).convert()
    return if (inet_pton(AF_INET, host, a.sin_addr.ptr) == 1) a else null
}

/** s_addr holds the address in network byte order; as an Int on a little-endian CPU the bytes are reversed. */
private fun hostOrder(sAddr: UInt): Int {
    val v = sAddr.toInt()
    return ((v and 0xFF) shl 24) or ((v shr 8 and 0xFF) shl 16) or ((v shr 16 and 0xFF) shl 8) or (v ushr 24 and 0xFF)
}

private fun isPrivate(ip: Int): Boolean {
    val a = ip ushr 24 and 0xFF
    val b = ip ushr 16 and 0xFF
    return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
}
