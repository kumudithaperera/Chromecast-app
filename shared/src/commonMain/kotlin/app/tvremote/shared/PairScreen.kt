package app.tvremote.shared

import androidx.compose.runtime.Composable
import app.tvremote.atv.Connection
import app.tvremote.atv.PairingStage

private val HEX_KEYS = listOf(
    listOf("1", "2", "3", "A"),
    listOf("4", "5", "6", "B"),
    listOf("7", "8", "9", "C"),
    listOf("0", "D", "E", "F"),
)

/**
 * "Pair: enter code" from the Android app: the code boxes and a hex keypad, no system keyboard.
 * The code lives only in this screen's state and is cleared once submitted.
 */
@Composable
internal fun PairScreen(state: Connection.Pairing, tvName: String, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    val busy = state.stage == PairingStage.Verifying
    CodeEntry(
        title = "Pair with\n$tvName",
        subtitle = when (state.stage) {
            PairingStage.Starting -> "Asking the TV for a code…"
            PairingStage.EnterCode -> "Type the 6-character code shown on your TV."
            PairingStage.Verifying -> "Checking the code…"
        },
        rows = HEX_KEYS,
        actionLabel = if (busy) "Checking…" else "Pair",
        onSubmit = onSubmit,
        onCancel = onCancel,
        error = state.error,
        busy = busy,
        waiting = state.stage == PairingStage.Starting,
    )
}
