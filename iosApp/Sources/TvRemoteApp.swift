import Shared
import SwiftUI

@main
struct TvRemoteApp: App {
    var body: some Scene {
        WindowGroup {
            // Compose handles the safe areas itself.
            ComposeScreen().ignoresSafeArea()
        }
    }
}

private struct ComposeScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
