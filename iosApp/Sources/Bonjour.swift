import dnssd
import Foundation
import Network
import Shared

/// Finds TVs advertising the Android TV Remote service. Bonjour gives a service name, not an address,
/// so each one is resolved by briefly opening a plain TCP connection over IPv4 and reading where it went.
final class Bonjour: IosBonjour {
    private static let resolveTimeout: DispatchTimeInterval = .seconds(5)

    private var browser: NWBrowser?
    private var resolving: [String: NWConnection] = [:]
    private var listener: IosBonjourListener?

    func start(listener: IosBonjourListener) {
        stop()
        self.listener = listener
        let browser = NWBrowser(for: .bonjour(type: "_androidtvremote2._tcp", domain: nil), using: .tcp)
        browser.stateUpdateHandler = { [weak self] state in
            switch state {
            case .waiting(let error), .failed(let error):
                if case .dns(let code) = error, code == DNSServiceErrorType(kDNSServiceErr_PolicyDenied) {
                    self?.listener?.onDenied()
                }
            default:
                break
            }
        }
        browser.browseResultsChangedHandler = { [weak self] _, changes in
            for change in changes {
                switch change {
                case .added(let result):
                    self?.resolve(result.endpoint)
                case .removed(let result):
                    if case .service(let name, _, _, _) = result.endpoint { self?.listener?.onLost(name: name) }
                default:
                    break
                }
            }
        }
        browser.start(queue: .main)
        self.browser = browser
    }

    func stop() {
        browser?.cancel()
        browser = nil
        resolving.values.forEach { $0.cancel() }
        resolving.removeAll()
        listener = nil
    }

    private func resolve(_ endpoint: NWEndpoint) {
        guard case .service(let name, _, _, _) = endpoint, resolving[name] == nil else { return }
        let parameters = NWParameters.tcp
        (parameters.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options)?.version = .v4
        let connection = NWConnection(to: endpoint, using: parameters)
        resolving[name] = connection
        connection.stateUpdateHandler = { [weak self, weak connection] state in
            guard let self, let connection else { return }
            switch state {
            case .ready:
                if case .hostPort(let host, _) = connection.currentPath?.remoteEndpoint, case .ipv4(let address) = host {
                    // Drop any "%en0" interface suffix.
                    let ip = "\(address)".split(separator: "%").first.map(String.init) ?? ""
                    self.listener?.onFound(name: name, host: ip)
                }
                self.finish(name)
            case .failed, .waiting:
                self.finish(name)
            default:
                break
            }
        }
        connection.start(queue: .main)
        DispatchQueue.main.asyncAfter(deadline: .now() + Self.resolveTimeout) { [weak self, weak connection] in
            // Only time out this lookup: browsing may have restarted and begun a newer one for the same name.
            guard let self, let connection, self.resolving[name] === connection else { return }
            self.finish(name)
        }
    }

    private func finish(_ name: String) {
        resolving.removeValue(forKey: name)?.cancel()
    }
}
