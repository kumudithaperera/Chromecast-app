package app.tvremote.shared

import app.tvremote.atv.KeyValueStore
import platform.Foundation.NSUserDefaults

internal class Defaults : KeyValueStore {
    private val defaults = NSUserDefaults.standardUserDefaults

    override fun get(key: String): String? = defaults.stringForKey(key)

    override fun set(key: String, value: String?) {
        if (value == null) defaults.removeObjectForKey(key) else defaults.setObject(value, key)
    }
}

/** The chosen printer (not secret) in the app's ordinary settings. */
internal class DefaultsPrinterStore(private val defaults: KeyValueStore) : app.tvremote.lan.PrinterStore {
    override fun load(): app.tvremote.lan.PrinterSetup? {
        val host = defaults.get(HOST) ?: return null
        return app.tvremote.lan.PrinterSetup(host, defaults.get(NAME) ?: host)
    }

    override fun save(setup: app.tvremote.lan.PrinterSetup) {
        defaults.set(HOST, setup.host)
        defaults.set(NAME, setup.name)
    }

    override fun clear() {
        defaults.set(HOST, null)
        defaults.set(NAME, null)
    }

    private companion object {
        const val HOST = "printer.host"
        const val NAME = "printer.name"
    }
}
