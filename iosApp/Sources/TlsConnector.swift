import Foundation
import Network
import os
import Security
import Shared

/// TLS to the TV: with this phone's client certificate for the remote, or none (`keychain` nil) for the
/// TV browser, which doesn't ask for one. The TV's certificate is self-signed, so the handshake accepts
/// it and hands its bytes to the shared Kotlin code, which checks the saved pin before anything is sent.
/// This verify block is the only place the app relaxes certificate checks.
final class TlsConnector: IosTls {
    private let keychain: Keychain?

    init(keychain: Keychain?) {
        self.keychain = keychain
    }

    func connect(host: String, port: Int32, listener: IosTlsListener) -> IosTlsConnection {
        let connection = TlsConnection(host: host, port: port, identity: keychain?.identity(), listener: listener)
        connection.start()
        return connection
    }
}

/// The TV's leaf certificate, captured during the handshake.
private final class Peer {
    var certificate: Data?
}

private let log = Logger(subsystem: "app.tvremote.phone", category: "tls")

private final class TlsConnection: IosTlsConnection {
    private static let connectTimeout = 5
    /// TCP connect plus the TLS handshake.
    private static let setupTimeout: DispatchTimeInterval = .seconds(10)

    private let queue: DispatchQueue
    private let connection: NWConnection
    private let listener: IosTlsListener
    private let peer: Peer
    private var ready = false
    private var finished = false

    init(host: String, port: Int32, identity: SecIdentity?, listener: IosTlsListener) {
        self.listener = listener
        let queue = DispatchQueue(label: "app.tvremote.tls")
        self.queue = queue
        let tls = NWProtocolTLS.Options()
        let options = tls.securityProtocolOptions
        sec_protocol_options_set_min_tls_protocol_version(options, .TLSv12)
        if let identity, let secIdentity = sec_identity_create(identity) {
            sec_protocol_options_set_local_identity(options, secIdentity)
        }
        let peer = Peer()
        self.peer = peer
        sec_protocol_options_set_verify_block(options, { _, trust, complete in
            let chain = SecTrustCopyCertificateChain(sec_trust_copy_ref(trust).takeRetainedValue()) as? [SecCertificate]
            peer.certificate = chain?.first.map { SecCertificateCopyData($0) as Data }
            complete(true)
        }, queue)
        let tcp = NWProtocolTCP.Options()
        tcp.connectionTimeout = Self.connectTimeout
        tcp.noDelay = true
        connection = NWConnection(
            host: NWEndpoint.Host(host),
            port: NWEndpoint.Port(rawValue: UInt16(clamping: port)) ?? 6466,
            using: NWParameters(tls: tls, tcp: tcp)
        )
    }

    func start() {
        connection.stateUpdateHandler = { [weak self] state in self?.handle(state) }
        connection.start(queue: queue)
        queue.asyncAfter(deadline: .now() + Self.setupTimeout) { [weak self] in
            guard let self, !self.ready else { return }
            self.finish(TlsClose.shared.UNREACHABLE)
        }
    }

    private func handle(_ state: NWConnection.State) {
        switch state {
        case .ready:
            guard let peerCertificate = peer.certificate else {
                finish(TlsClose.shared.TLS)
                return
            }
            ready = true
            listener.onReady(peerCertificateDer: peerCertificate)
        case .waiting(let error):
            // Waiting means the network can't reach the TV right now. Local Network access off looks like this too.
            if connection.currentPath?.unsatisfiedReason == .localNetworkDenied {
                finish(TlsClose.shared.LOCAL_NETWORK_DENIED)
            } else {
                finish(Self.kind(of: error, ready: ready))
            }
        case .failed(let error):
            finish(Self.kind(of: error, ready: ready))
        case .cancelled:
            finish(TlsClose.shared.CLEAN)
        default:
            break
        }
    }

    private static func kind(of error: NWError, ready: Bool) -> Int32 {
        log.error("TV connection ended: \(error.debugDescription, privacy: .public)")
        if ready { return TlsClose.shared.FAILED }
        if case .tls = error { return TlsClose.shared.TLS }
        if case .posix(let code) = error, code == .ECONNREFUSED { return TlsClose.shared.REFUSED }
        return TlsClose.shared.UNREACHABLE
    }

    func send(data: Data) {
        queue.async { [weak self] in
            guard let self, self.ready, !self.finished else { return }
            self.connection.send(content: data, completion: .contentProcessed { [weak self] error in
                if error != nil { self?.finish(TlsClose.shared.FAILED) }
            })
        }
    }

    /// Asks for the next bytes; they arrive in one `onData` or `onClosed` call.
    func receive() {
        queue.async { [weak self] in
            guard let self, !self.finished else { return }
            self.connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, isComplete, error in
                guard let self, !self.finished else { return }
                if let data, !data.isEmpty {
                    self.listener.onData(data: data)
                } else if error != nil {
                    self.finish(TlsClose.shared.FAILED)
                } else if isComplete {
                    self.finish(TlsClose.shared.CLEAN)
                }
            }
        }
    }

    func close() {
        queue.async { [weak self] in self?.finish(TlsClose.shared.CLEAN) }
    }

    private func finish(_ kind: Int32) {
        guard !finished else { return }
        finished = true
        connection.cancel()
        listener.onClosed(kind: kind)
    }
}
