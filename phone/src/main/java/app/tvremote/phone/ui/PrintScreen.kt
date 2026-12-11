package app.tvremote.phone.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.lan.Paper
import app.tvremote.lan.PrintDocument
import app.tvremote.lan.PrintOptions
import app.tvremote.lan.PrintQuality
import app.tvremote.lan.PrintResult
import app.tvremote.lan.PrinterController
import app.tvremote.phone.R
import kotlinx.coroutines.launch

// The same screen as the iPhone's shared/.../PrintScreen.kt, in this app's Material components. Keep them in step.

private fun decodePreview(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

/** Print a file that was shared to the app: a preview, the print settings, and Print. */
@Composable
fun PrintScreen(document: PrintDocument, printer: PrinterController, onBack: () -> Unit, onSent: () -> Unit) {
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf(PrintOptions()) }
    var page by remember { mutableStateOf(0) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var previewFailed by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<Int?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val sending = sent != null

    LaunchedEffect(document, page) {
        previewFailed = false
        preview = runCatching { decodePreview(document.preview(page, 900)) }.getOrNull()
        previewFailed = preview == null
    }

    Column(Modifier.fillMaxSize()) {
        AcHeader("Print", document.name, null, onBack = { if (!sending) onBack() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(Radius.Medium)).background(Tok.Panel).padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val shown = preview
                if (shown != null) {
                    Image(
                        shown, "Page ${page + 1} of ${document.pageCount}",
                        Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp)), contentScale = ContentScale.Fit,
                    )
                } else if (previewFailed) {
                    Text("Can't show a preview of this page", style = MaterialTheme.typography.bodyLarge, color = Tok.Dim)
                } else {
                    CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), color = Tok.Signal, strokeWidth = 2.dp)
                }
            }
            if (document.pageCount > 1) {
                Spacer(Modifier.height(10.dp))
                // Equal-width buttons either side keep the page count in the middle.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Previous", { page-- }, Modifier.weight(1f), enabled = page > 0 && !sending, height = 40.dp)
                    Text("Page ${page + 1} of ${document.pageCount}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = Tok.Dim)
                    PillButton("Next", { page++ }, Modifier.weight(1f), enabled = page < document.pageCount - 1 && !sending, height = 40.dp)
                }
            }
            Spacer(Modifier.height(22.dp))

            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Copies", style = MaterialTheme.typography.titleSmall, color = Tok.Bone, modifier = Modifier.weight(1f))
                PillButton("−", { options = options.copy(copies = options.copies - 1) }, enabled = options.copies > PrintOptions.MIN_COPIES && !sending, height = 44.dp)
                Text(
                    "${options.copies}",
                    style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                    color = Tok.Bone,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.width(52.dp).semantics { contentDescription = "${options.copies} copies" },
                )
                PillButton("+", { options = options.copy(copies = options.copies + 1) }, enabled = options.copies < PrintOptions.MAX_COPIES && !sending, height = 44.dp)
            }
            Spacer(Modifier.height(10.dp))
            OptionRow("Colour", if (options.color) "Colour" else "Black & white") {
                Segmented(listOf("Colour", "Black & white"), if (options.color) 0 else 1, { if (!sending) options = options.copy(color = it == 0) }, height = 48.dp)
            }
            OptionRow("Quality", options.quality.label) {
                Segmented(PrintQuality.entries.map { it.label }, options.quality.ordinal, { if (!sending) options = options.copy(quality = PrintQuality.entries[it]) }, height = 48.dp)
            }
            OptionRow("Paper", options.paper.label) {
                Segmented(Paper.entries.map { it.label }, options.paper.ordinal, { if (!sending) options = options.copy(paper = Paper.entries[it]) }, height = 48.dp)
            }
            problem?.let {
                ProblemCard("Couldn't print", it) {}
                Spacer(Modifier.height(16.dp))
            }
        }
        PillButton(
            sent?.let { "Sending page ${minOf(it + 1, document.pageCount)} of ${document.pageCount}…" }
                ?: ("Print" + if (document.pageCount == 1) "" else " ${document.pageCount} pages"),
            onClick = {
                problem = null
                sent = 0
                scope.launch {
                    val result = printer.print(document, options) { sent = it }
                    sent = null
                    when (result) {
                        PrintResult.Sent -> onSent()
                        PrintResult.Unreachable -> problem = "The printer didn't answer. Check it is on and on this Wi-Fi, then try again."
                        PrintResult.Refused -> problem = "The printer wouldn't take this. Check it isn't stopped or out of paper, then try again."
                        PrintResult.BadDocument -> problem = "This file couldn't be turned into pages to print."
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp, top = 8.dp),
            primary = true,
            enabled = !sending,
            icon = R.drawable.ic_printer,
        )
    }
}
