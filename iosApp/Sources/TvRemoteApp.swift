import Shared
import SwiftUI

@main
struct TvRemoteApp: App {
    @Environment(\.scenePhase) private var scenePhase
    private let remote: RemoteApp = {
        let keychain = Keychain()
        return RemoteApp(
            tls: TlsConnector(keychain: keychain),
            browserTls: TlsConnector(keychain: nil),
            keychain: keychain,
            secrets: Secrets(),
            bonjour: Bonjour()
        )
    }()

    var body: some Scene {
        WindowGroup {
            // Compose handles the safe areas itself.
            ComposeScreen(remote: remote).ignoresSafeArea()
        }
        .onChange(of: scenePhase) { phase in
            // No network while in the background: the links close at once and reopen on return.
            switch phase {
            case .active: remote.onForeground()
            case .background: remote.onBackground()
            default: break
            }
        }
    }
}

private struct ComposeScreen: UIViewControllerRepresentable {
    let remote: RemoteApp

    func makeUIViewController(context: Context) -> UIViewController {
        remote.viewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
