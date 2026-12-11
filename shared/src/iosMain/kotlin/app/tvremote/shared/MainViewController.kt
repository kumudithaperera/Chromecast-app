package app.tvremote.shared

import androidx.compose.ui.window.ComposeUIViewController
import app.tvremote.atv.TvController
import app.tvremote.atv.browser.BrowserLink
import app.tvremote.lan.AcController
import app.tvremote.lan.PosixLanConnector
import app.tvremote.lan.PrinterController
import app.tvremote.lan.PosixLanUdp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController

/** The app's one object, made by Swift with the platform pieces Kotlin can't do itself. Call it on the main thread. */
class RemoteApp(tls: IosTls, browserTls: IosTls, keychain: IosKeychain, secrets: IosSecrets, bonjour: IosBonjour, private val documents: IosDocuments) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val defaults = Defaults()
    private val controller = TvController(
        connector = IosConnector(tls),
        store = defaults,
        // Making an RSA key takes a moment; keep it off the main thread.
        identity = { withContext(Dispatchers.Default) { clientCertificate(keychain) } },
        clientName = "iPhone",
        scope = scope,
    )
    private val browser = BrowserLink(IosConnector(browserTls), KeychainStore(secrets), scope)
    private val discovery = IosDiscovery(bonjour)
    private val ac = AcController(KeychainAcStore(secrets), PosixLanConnector(), PosixLanUdp(), scope)
    private val printInbox = PrintInbox()
    private val printer = PrinterController(DefaultsPrinterStore(defaults), PosixLanConnector(), PosixLanConnector(800), PosixLanUdp(), scope)

    private var root: UIViewController? = null

    fun viewController(): UIViewController = ComposeUIViewController {
        App(controller, discovery, browser, defaults, ac, printer, printInbox, ::decodePreview, openSettings = ::openSettings, onStyle = ::setStyle)
    }.also { root = it }

    /** Light or dark for the status bar and keyboard; System hands the choice back to the phone. */
    private fun setStyle(appearance: Appearance) {
        root?.overrideUserInterfaceStyle = when (appearance) {
            Appearance.System -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            Appearance.Light -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
            Appearance.Dark -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
        }
    }

    /** A PDF or picture handed to the app (the share sheet's "Open in"): offers it for printing. */
    fun openDocument(path: String) {
        val name = path.substringAfterLast('/')
        val document = documents.open(path)
        if (document == null) printInbox.reject(name) else printInbox.offer(IosPrintDocument(document))
    }

    fun onForeground() {
        discovery.setForeground(true)
        controller.onForeground()
        browser.onForeground()
        ac.onForeground()
        printer.onForeground()
    }

    fun onBackground() {
        discovery.setForeground(false)
        controller.onBackground()
        browser.onBackground()
        ac.onBackground()
        printer.onBackground()
    }

    private fun openSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>(), null)
    }
}
