package app.tvremote.shared

import app.tvremote.atv.KeyValueStore

/** The browser link's credential store, kept in the Keychain through Swift. */
internal class KeychainStore(private val secrets: IosSecrets) : KeyValueStore {
    override fun get(key: String): String? = secrets.get(key)

    /**
     * A failed Keychain write is not thrown: this runs inside the link's pairing callback, where an
     * exception would end the app. The link keeps working; the next connection asks for a code again.
     */
    override fun set(key: String, value: String?) {
        if (value == null) secrets.delete(key) else secrets.set(key, value)
    }
}
