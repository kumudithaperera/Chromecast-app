package app.tvremote.shared

import app.tvremote.atv.KeyValueStore
import app.tvremote.lan.AcSetup
import app.tvremote.lan.AcStore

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

/** The air conditioner's address, token and key, as one Keychain item. */
internal class KeychainAcStore(private val secrets: IosSecrets) : AcStore {
    override fun load(): AcSetup? = secrets.get(KEY)?.let { AcSetup.decode(it) }

    override fun save(setup: AcSetup) {
        secrets.set(KEY, setup.encode())
    }

    override fun clear() = secrets.delete(KEY)

    private companion object {
        const val KEY = "midea.ac"
    }
}
