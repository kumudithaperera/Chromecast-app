package app.tvremote.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The D-pad alone on a dark screen. The keys react but control nothing yet. */
@Composable
internal fun DPadScreen() {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Tok.Ground).windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        DPad(onKey = {}, diameter = minOf(276.dp, maxWidth, maxHeight))
    }
}
