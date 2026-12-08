package app.tvremote.shared

import androidx.compose.ui.window.ComposeUIViewController
import app.tvremote.atv.TvController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIViewController

/** The app's one object, made by Swift with the platform pieces Kotlin can't do itself. Call it on the main thread. */
class RemoteApp(tls: IosTls, keychain: IosKeychain, bonjour: IosBonjour) {
    private val controller = TvController(
        connector = IosConnector(tls),
        store = Defaults(),
        // Making an RSA key takes a moment; keep it off the main thread.
        identity = { withContext(Dispatchers.Default) { clientCertificate(keychain) } },
        clientName = "iPhone",
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    )
    private val discovery = IosDiscovery(bonjour)

    fun viewController(): UIViewController = ComposeUIViewController {
        App(controller, discovery, openSettings = ::openSettings)
    }

    fun onForeground() {
        discovery.setForeground(true)
        controller.onForeground()
    }

    fun onBackground() {
        discovery.setForeground(false)
        controller.onBackground()
    }

    private fun openSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>(), null)
    }
}
