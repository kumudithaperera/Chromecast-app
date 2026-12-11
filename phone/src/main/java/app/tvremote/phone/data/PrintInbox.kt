package app.tvremote.phone.data

import android.content.Context
import android.net.Uri
import app.tvremote.lan.PrintDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where a file shared to the app waits until the user prints or drops it. */
class PrintInbox(private val context: Context, private val scope: CoroutineScope) {
    private val _pending = MutableStateFlow<PrintDocument?>(null)
    val pending: StateFlow<PrintDocument?> = _pending.asStateFlow()

    private val _rejected = MutableStateFlow<String?>(null)

    /** The name of a file that couldn't be opened, until the user has seen the message. */
    val rejected: StateFlow<String?> = _rejected.asStateFlow()

    /** Opens [uri] (a PDF or picture another app shared) and offers it for printing. */
    fun open(uri: Uri) {
        val name = PrintFiles.nameOf(context, uri) ?: "that file"
        scope.launch(Dispatchers.IO) {
            val document = PrintFiles.open(context, uri)
            if (document == null) _rejected.value = name else offer(document)
        }
    }

    private fun offer(document: PrintDocument) {
        _pending.value?.close()
        _pending.value = document
    }

    fun clear() {
        _pending.value?.close()
        _pending.value = null
    }

    fun dismissRejected() {
        _rejected.value = null
    }
}
