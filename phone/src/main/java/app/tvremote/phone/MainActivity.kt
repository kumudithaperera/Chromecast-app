package app.tvremote.phone

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tvremote.phone.atv.Keys
import app.tvremote.phone.ui.AppRoot
import app.tvremote.phone.ui.Appearance
import app.tvremote.phone.ui.TvRemoteTheme
import app.tvremote.phone.ui.isDark

class MainActivity : ComponentActivity() {
    private val app get() = application as RemoteApp

    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return@registerForActivityResult
        app.controller.text(text)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // System bars start in the palette the app will open in; the effect below keeps them in step.
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val startDark = when (app.prefs.appearance) {
            Appearance.System -> systemDark
            Appearance.Light -> false
            Appearance.Dark -> true
        }
        setBars(startDark)
        setContent {
            var appearance by remember { mutableStateOf(app.prefs.appearance) }
            val dark = isDark(appearance)
            DisposableEffect(dark) {
                setBars(dark)
                onDispose { }
            }
            TvRemoteTheme(appearance) {
                AppRoot(
                    appearance = appearance,
                    onAppearance = {
                        appearance = it
                        app.prefs.appearance = it
                    },
                    controller = app.controller,
                    ac = app.ac,
                    printer = app.printer,
                    printInbox = app.printInbox,
                    discovery = app.discovery,
                    browser = app.browser,
                    prefs = app.prefs,
                    notes = app.notes,
                    onVoice = ::startVoiceTyping,
                )
            }
        }
        // A PDF or picture shared to the app opens the print screen, but not again after a rotation.
        handledShare = savedInstanceState?.getString(HANDLED_SHARE)
        handleShared(intent, skipHandled = true)
    }

    /** Status and navigation bar icons: light on the dark palette, dark on the light one. */
    private fun setBars(dark: Boolean) {
        val bars = if (dark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(HANDLED_SHARE, handledShare)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShared(intent, skipHandled = false)
    }

    /** The file last opened from a share, so a rotation or restore doesn't open it again. */
    private var handledShare: String? = null

    private fun handleShared(intent: Intent?, skipHandled: Boolean) {
        if (intent?.action != Intent.ACTION_SEND || intent.type == "text/plain") return
        val uri = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri == null || (skipHandled && uri.toString() == handledShare)) return
        handledShare = uri.toString()
        app.printInbox.open(uri)
    }

    override fun onStart() {
        super.onStart()
        app.controller.onForeground()
        app.ac.onForeground()
        app.printer.onForeground()
    }

    override fun onStop() {
        super.onStop()
        app.controller.onBackground()
        app.ac.onBackground()
        app.printer.onBackground()
    }

    private companion object {
        const val HANDLED_SHARE = "handled_share"
    }

    private fun startVoiceTyping() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say what to type on the TV")
        try {
            speech.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No speech recognition app on this phone", Toast.LENGTH_SHORT).show()
        }
    }

    // The phone's volume buttons change the TV's volume while the remote is open.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val tvKey = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> Keys.VOLUME_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> Keys.VOLUME_DOWN
            else -> null
        }
        if (tvKey != null && app.controller.isConnected) {
            app.controller.key(tvKey)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            app.controller.isConnected
        ) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
}
