package app.tvremote.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.atv.Connection
import app.tvremote.atv.PairingStage

private val HEX_KEYS = listOf(
    listOf("1", "2", "3", "A"),
    listOf("4", "5", "6", "B"),
    listOf("7", "8", "9", "C"),
    listOf("0", "D", "E", "F"),
)

private const val CODE_LENGTH = 6

/**
 * "Pair: enter code" from the Android app: the code boxes and a hex keypad, no system keyboard.
 * The code lives only in this screen's state and is cleared once submitted.
 */
@Composable
internal fun PairScreen(state: Connection.Pairing, tvName: String, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var shownError by remember { mutableStateOf(state.error) }
    LaunchedEffect(state.error) { shownError = state.error }
    val waiting = state.stage == PairingStage.Starting
    val busy = state.stage == PairingStage.Verifying
    val ready = code.length == CODE_LENGTH && !busy && !waiting

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(28.dp))
        Txt("Pair with\n$tvName", Type.Display)
        Spacer(Modifier.height(10.dp))
        Txt(
            when (state.stage) {
                PairingStage.Starting -> "Asking the TV for a code…"
                PairingStage.EnterCode -> "Type the 6-character code shown on your TV."
                PairingStage.Verifying -> "Checking the code…"
            },
            Type.Body,
        )
        Spacer(Modifier.height(24.dp))
        Row(
            Modifier.fillMaxWidth().semantics { contentDescription = "Code: ${code.toList().joinToString(" ")}" },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (i in 0 until CODE_LENGTH) {
                val border = when {
                    shownError != null -> Tok.Fault
                    i == code.length && !waiting -> Tok.Signal
                    else -> Color.Transparent
                }
                Box(
                    Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(10.dp)).background(Tok.Panel)
                        .border(2.dp, border, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) { Txt(code.getOrNull(i)?.toString().orEmpty(), Type.Mono.copy(fontSize = 26.sp)) }
            }
        }
        shownError?.let { error ->
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Top) {
                Ico(Icon.Alert, tint = Tok.Fault, size = 18.dp)
                Spacer(Modifier.width(10.dp))
                Txt(error, Type.Body.copy(color = Tok.Fault, fontSize = 15.sp))
            }
        }
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HEX_KEYS.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { k ->
                        PhysicalKey(
                            k,
                            onPress = {
                                if (code.length < CODE_LENGTH && !waiting && !busy) {
                                    code += k
                                    shownError = null
                                }
                            },
                            modifier = Modifier.weight(1f).height(60.dp),
                        ) { Txt(k, Type.Mono.copy(fontSize = 20.sp)) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextAction("Cancel", onCancel, Modifier.weight(1f))
                PhysicalKey("Delete", onPress = {
                    code = code.dropLast(1)
                    shownError = null
                }, modifier = Modifier.weight(1f).height(60.dp), repeat = true) { Ico(Icon.Delete) }
                PillButton(
                    if (busy) "Checking…" else "Pair",
                    onClick = {
                        onSubmit(code)
                        code = ""
                    },
                    modifier = Modifier.weight(2f),
                    primary = true,
                    enabled = ready,
                    height = 60.dp,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
