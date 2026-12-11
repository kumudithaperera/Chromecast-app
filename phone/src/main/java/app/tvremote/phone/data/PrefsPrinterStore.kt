package app.tvremote.phone.data

import android.content.Context
import app.tvremote.lan.PrinterSetup
import app.tvremote.lan.PrinterStore

/** The chosen printer's address and name, in private prefs. Not secret. */
class PrefsPrinterStore(context: Context) : PrinterStore {
    private val prefs = context.getSharedPreferences("printer", Context.MODE_PRIVATE)

    override fun load(): PrinterSetup? {
        val host = prefs.getString("host", null) ?: return null
        return PrinterSetup(host, prefs.getString("name", null) ?: host)
    }

    override fun save(setup: PrinterSetup) {
        prefs.edit().putString("host", setup.host).putString("name", setup.name).apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}
