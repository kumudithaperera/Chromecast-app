package app.tvremote.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.tvremote.atv.Connection
import app.tvremote.atv.Tv
import app.tvremote.atv.TvController
import kotlinx.coroutines.flow.StateFlow

/** Finds TVs on the Wi-Fi while [start]ed. */
internal interface Discovery {
    val found: StateFlow<List<Tv>>

    /** True when iOS refused the search because Local Network access is off. */
    val localNetworkDenied: StateFlow<Boolean>
    fun start()
    fun stop()
}

/** Choose a TV, pair with it, then the remote. */
@Composable
internal fun App(controller: TvController, discovery: Discovery, openSettings: () -> Unit) {
    val ui by controller.state.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val pairing = ui.connection as? Connection.Pairing

    Box(Modifier.fillMaxSize().background(Tok.Ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        when {
            ui.tv == null || picking -> TvPickerScreen(
                discovery = discovery,
                current = ui.tv,
                isPaired = controller::isPaired,
                onPick = {
                    picking = false
                    controller.choose(it)
                },
                onBack = if (ui.tv != null) ({ picking = false }) else null,
                openSettings = openSettings,
            )
            pairing != null -> PairScreen(
                state = pairing,
                tvName = ui.tv?.name ?: "your TV",
                onSubmit = controller::submitCode,
                onCancel = controller::cancelPairing,
            )
            else -> RemoteScreen(ui, controller, onSwitchTv = { picking = true }, openSettings = openSettings)
        }
    }
}
