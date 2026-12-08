package app.tvremote.shared

import app.tvremote.atv.Connector
import app.tvremote.atv.Transport
import app.tvremote.atv.TransportException
import app.tvremote.atv.TransportException.Kind
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import platform.Foundation.NSData
import platform.Foundation.dataWithBytes
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

@OptIn(ExperimentalForeignApi::class)
internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.dataWithBytes(it.addressOf(0), size.toULong()) }

private sealed interface Event {
    class Ready(val certificate: ByteArray) : Event
    class Data(val bytes: ByteArray) : Event
    class Closed(val kind: Int) : Event
}

/** Adapts the Swift callbacks to the coroutine [Transport] the shared protocol code uses. */
internal class IosConnector(private val tls: IosTls) : Connector {
    override suspend fun connect(host: String, port: Int): Transport {
        // Callbacks arrive on the Swift queue; the channel hands them to the caller's coroutine.
        val events = Channel<Event>(Channel.UNLIMITED)
        val connection = tls.connect(host, port, object : IosTlsListener {
            override fun onReady(peerCertificateDer: NSData) {
                events.trySend(Event.Ready(peerCertificateDer.toByteArray()))
            }

            override fun onData(data: NSData) {
                events.trySend(Event.Data(data.toByteArray()))
            }

            override fun onClosed(kind: Int) {
                events.trySend(Event.Closed(kind))
            }
        })
        val first = try {
            events.receive()
        } catch (e: CancellationException) {
            connection.close()
            throw e
        }
        return when (first) {
            is Event.Ready -> IosTransport(connection, events, first.certificate)
            is Event.Closed -> throw TransportException(kindOf(first.kind) ?: Kind.Unreachable)
            is Event.Data -> {
                connection.close()
                throw TransportException(Kind.Failed)
            }
        }
    }
}

private fun kindOf(close: Int): Kind? = when (close) {
    TlsClose.CLEAN -> null
    TlsClose.UNREACHABLE -> Kind.Unreachable
    TlsClose.TLS -> Kind.Tls
    TlsClose.LOCAL_NETWORK_DENIED -> Kind.LocalNetworkDenied
    TlsClose.REFUSED -> Kind.Refused
    else -> Kind.Failed
}

private class IosTransport(
    private val connection: IosTlsConnection,
    private val events: Channel<Event>,
    override val peerCertificate: ByteArray,
) : Transport {
    private var asked = false
    private var closed: Event.Closed? = null

    override suspend fun read(): ByteArray? {
        closed?.let { return end(it) }
        // At most one request is outstanding, so unread data never piles up here.
        if (!asked) {
            asked = true
            connection.receive()
        }
        return when (val e = events.receive()) {
            is Event.Data -> {
                asked = false
                e.bytes
            }
            is Event.Closed -> {
                closed = e
                end(e)
            }
            is Event.Ready -> throw TransportException(Kind.Failed)
        }
    }

    private fun end(e: Event.Closed): ByteArray? = kindOf(e.kind)?.let { throw TransportException(it) }

    override fun send(bytes: ByteArray) = connection.send(bytes.toNSData())

    override fun close() = connection.close()
}
