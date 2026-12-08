package app.tvremote.shared

import app.tvremote.atv.ProtoMessage
import app.tvremote.atv.Tv
import app.tvremote.atv.parseIpv4
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Runs the Bonjour search while the picker wants it and the app is in the foreground. */
internal class IosDiscovery(private val bonjour: IosBonjour) : Discovery {
    private val _found = MutableStateFlow<List<Tv>>(emptyList())
    override val found: StateFlow<List<Tv>> = _found
    private val _denied = MutableStateFlow(false)
    override val localNetworkDenied: StateFlow<Boolean> = _denied

    private val byName = LinkedHashMap<String, Tv>()
    private var wanted = false
    private var foreground = true
    private var running = false

    private val listener = object : IosBonjourListener {
        override fun onFound(name: String, host: String) {
            val ip = parseIpv4(host) ?: return
            byName[name] = Tv(ip, name.take(ProtoMessage.MAX_STRING))
            publish()
        }

        override fun onLost(name: String) {
            byName.remove(name)
            publish()
        }

        override fun onDenied() {
            _denied.value = true
        }
    }

    // Two names can resolve to one address; show it once.
    private fun publish() {
        _found.value = byName.values.distinctBy { it.host }.sortedBy { it.name.lowercase() }
    }

    override fun start() {
        wanted = true
        update()
    }

    override fun stop() {
        wanted = false
        update()
    }

    fun setForeground(value: Boolean) {
        foreground = value
        update()
    }

    private fun update() {
        val run = wanted && foreground
        if (run == running) return
        running = run
        if (run) {
            byName.clear()
            _found.value = emptyList()
            _denied.value = false
            bonjour.start(listener)
        } else {
            bonjour.stop()
        }
    }
}
