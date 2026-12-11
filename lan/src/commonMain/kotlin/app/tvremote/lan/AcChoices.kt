package app.tvremote.lan

/** The choices the AC screens offer, and how the AC's own values map onto them. Both apps use these. */
object AcChoices {
    val modes = listOf("Auto" to AcMode.AUTO, "Cool" to AcMode.COOL, "Dry" to AcMode.DRY, "Heat" to AcMode.HEAT, "Fan" to AcMode.FAN)
    val fans = listOf("Auto" to AcFan.AUTO, "Low" to AcFan.LOW, "Medium" to AcFan.MEDIUM, "High" to AcFan.HIGH)
    val swings = listOf("Off" to AcSwing.OFF, "Up–down" to AcSwing.VERTICAL, "Side" to AcSwing.HORIZONTAL, "Both" to AcSwing.BOTH)

    const val MIN_TARGET = 16.0
    const val MAX_TARGET = 30.0

    fun modeIndex(mode: Int): Int = modes.indexOfFirst { it.second == mode }.takeIf { it >= 0 }
        ?: if (mode == AcMode.SMART_DRY) 2 else 0

    /** Above 100 is automatic (the AC reports 101 or 102); otherwise the nearest fixed speed. */
    fun fanIndex(fan: Int): Int = when {
        fan > 100 -> 0
        fan <= 50 -> 1
        fan <= 70 -> 2
        else -> 3
    }

    fun swingIndex(swing: Int): Int = swings.indexOfFirst { it.second == swing }.takeIf { it >= 0 } ?: 0

    /** Dry and Fan ignore the set temperature, so the app greys it out (the AC's own app does too). */
    fun usesTarget(mode: Int): Boolean = mode != AcMode.DRY && mode != AcMode.SMART_DRY && mode != AcMode.FAN

    /** Eco runs only in Cool; Turbo only in Cool and Heat. Sleep works in every mode the app offers. */
    fun ecoAvailable(mode: Int): Boolean = mode == AcMode.COOL

    fun turboAvailable(mode: Int): Boolean = mode == AcMode.COOL || mode == AcMode.HEAT

    /** Whole degrees as "24", halves as "24.5". */
    fun degrees(value: Double): String = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

    /** One step up or down, kept in range and on whole degrees. */
    fun step(target: Double, by: Int): Double = (kotlin.math.round(target) + by).coerceIn(MIN_TARGET, MAX_TARGET)

    /** The header's status line. */
    fun status(ui: AcUi): String = when (ui.status) {
        AcStatus.Online -> ui.state?.let { s ->
            if (!s.power) "Connected · Off" else "Connected · ${doing(s.mode)}"
        } ?: "Connected"
        AcStatus.Connecting -> "Connecting…"
        AcStatus.Unreachable -> "Not connected"
        AcStatus.KeyRejected -> "Key refused"
        AcStatus.Idle -> ui.host ?: "Not set up yet"
    }

    private fun doing(mode: Int) = when (mode) {
        AcMode.COOL -> "Cooling"
        AcMode.HEAT -> "Heating"
        AcMode.DRY, AcMode.SMART_DRY -> "Drying"
        AcMode.FAN -> "Fan only"
        else -> "Auto"
    }

    /** Null when [text] is a valid hex credential of [bytes] bytes, else what's wrong with it. */
    fun credentialProblem(text: String, bytes: Int): String? {
        val t = text.trim()
        val chars = bytes * 2
        return when {
            t.isEmpty() -> null
            t.length == chars && hexToBytes(t) != null -> null
            else -> "Should be $chars characters of 0–9 and a–f. This one has ${t.length}."
        }
    }
}
