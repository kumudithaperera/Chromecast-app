package app.tvremote.shared

import app.tvremote.lan.PrintDocument
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where a file handed to the app (the share sheet's "Open in") waits until the user prints or drops it. */
internal class PrintInbox {
    private val _pending = MutableStateFlow<PrintDocument?>(null)
    val pending: StateFlow<PrintDocument?> = _pending.asStateFlow()

    private val _rejected = MutableStateFlow<String?>(null)

    /** The name of a file that couldn't be opened, until the user has seen the message. */
    val rejected: StateFlow<String?> = _rejected.asStateFlow()

    fun offer(document: PrintDocument) {
        _pending.value?.close()
        _pending.value = document
    }

    fun reject(name: String) {
        _rejected.value = name
    }

    fun clear() {
        _pending.value?.close()
        _pending.value = null
    }

    fun dismissRejected() {
        _rejected.value = null
    }
}
