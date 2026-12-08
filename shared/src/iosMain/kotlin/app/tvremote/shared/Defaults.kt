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
