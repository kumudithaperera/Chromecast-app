package app.tvremote.atv

/** Small persistent string settings: NSUserDefaults on iOS, a map in tests. */
interface KeyValueStore {
    fun get(key: String): String?

    /** null removes the key. */
    fun set(key: String, value: String?)
}

data class Tv(val host: String, val name: String)

/** What the remote remembers between launches. */
internal class Prefs(private val store: KeyValueStore) {
    var tv: Tv?
        get() {
            val host = store.get("tv_host") ?: return null
            return Tv(host, store.get("tv_name") ?: host)
        }
        set(value) {
            store.set("tv_host", value?.host)
            store.set("tv_name", value?.name)
        }

    /** SHA-256 of the TV's certificate, remembered on first connection. */
    fun pin(host: String): String? = store.get("pin_$host")

    fun setPin(host: String, fingerprint: String?) = store.set("pin_$host", fingerprint)

    /** True once the remote has fully connected to this TV at least once. */
    fun hasConnected(host: String): Boolean = store.get("ok_$host") == "1"

    fun setConnected(host: String, value: Boolean) = store.set("ok_$host", if (value) "1" else null)
}

/** [text] as a dotted IPv4 address (four parts, 0 to 255, no leading zeros), or null. */
fun parseIpv4(text: String): String? {
    val parts = text.trim().split('.')
    if (parts.size != 4) return null
    val ok = parts.all { p -> p.length in 1..3 && p.all { it in '0'..'9' } && (p.length == 1 || p[0] != '0') && p.toInt() <= 255 }
    return if (ok) parts.joinToString(".") else null
}
