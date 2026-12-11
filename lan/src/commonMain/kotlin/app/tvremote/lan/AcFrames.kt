package app.tvremote.lan

import kotlin.math.floor

/** Operating modes, as the AC numbers them. */
object AcMode {
    const val AUTO = 1
    const val COOL = 2
    const val DRY = 3
    const val HEAT = 4
    const val FAN = 5
    const val SMART_DRY = 6
}

/** Fan speeds. Some units also accept any value from 1 to 100. */
object AcFan {
    const val AUTO = 102
    const val MAX = 100
    const val HIGH = 80
    const val MEDIUM = 60
    const val LOW = 40
    const val SILENT = 20
}

/** Louver swing. */
object AcSwing {
    const val OFF = 0x0
    const val VERTICAL = 0xC
    const val HORIZONTAL = 0x3
    const val BOTH = 0xF
}

/**
 * What the AC reported. Temperatures are in °C unless [fahrenheit] says the AC's own display shows °F.
 * Change a field with `copy` and pass the result to [AcLink.apply]: every field goes back to the AC, so the
 * ones this app has no control for yet (purifier, follow-me and so on) keep the value the AC reported.
 */
data class AcState(
    val power: Boolean,
    val mode: Int,
    /** 16 to 31 °C in half degrees. */
    val target: Double,
    val fan: Int,
    val swing: Int,
    val indoor: Double?,
    val outdoor: Double?,
    val eco: Boolean,
    val turbo: Boolean,
    val sleep: Boolean,
    val fahrenheit: Boolean,
    val filterAlert: Boolean,
    val displayOn: Boolean,
    /** 0 when the AC reports no fault. */
    val errorCode: Int,
    val purifier: Boolean,
    val followMe: Boolean,
    val freezeProtection: Boolean,
    val auxHeat: Boolean,
    val independentAuxHeat: Boolean,
    val targetHumidity: Int?,
)

/**
 * The AC's own frames (start byte 0xAA), carried inside the LAN packets. Byte layouts follow msmart-ng
 * (MIT), which documents them from Midea's apps.
 */
internal object AcFrames {
    private const val DEVICE_TYPE = 0xAC
    private const val CONTROL = 0x02
    private const val QUERY = 0x03
    private const val STATE_RESPONSE = 0xC0

    /** Asks for the state; the AC answers with a state response. */
    fun query(messageId: Int): ByteArray = frame(
        QUERY,
        bytes(0x41, 0x81, 0x00, 0xFF, 0x03, 0xFF, 0x00, 0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x03),
        messageId,
    )

    /**
     * Flips the AC's display light. The AC has no "set" for it, only a toggle (sent as a query frame, like
     * msmart-ng's ToggleDisplayCommand); it answers with a state response whose [AcState.displayOn] is the new value.
     */
    fun toggleDisplay(messageId: Int, beep: Boolean): ByteArray = frame(
        QUERY,
        bytes(0x41, 0x02 or (if (beep) 0x40 else 0), 0x00, 0xFF, 0x02, 0x00, 0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        messageId,
    )

    /** Sets the whole state; the AC answers with a state response showing what it applied. */
    fun set(state: AcState, messageId: Int, beep: Boolean): ByteArray {
        val whole = floor(state.target).toInt()
        val half = state.target - whole > 0
        var temperature = 0
        var temperatureAlt = 0
        if (whole in 17..30) temperature = (whole - 16) and 0xF else temperatureAlt = (whole - 12) and 0x1F
        if (half) temperature = temperature or 0x10
        return frame(
            CONTROL,
            bytes(
                0x40,
                0x02 or (if (beep) 0x40 else 0) or (if (state.power) 0x01 else 0),
                temperature or ((state.mode and 0x7) shl 5),
                state.fan,
                0x7F, 0x7F, 0x00,
                0x30 or (state.swing and 0x3F),
                (if (state.followMe) 0x80 else 0) or (if (state.turbo) 0x20 else 0),
                (if (state.eco) 0x80 else 0) or (if (state.purifier) 0x20 else 0) or (if (state.auxHeat) 0x08 else 0),
                (if (state.sleep) 0x01 else 0) or (if (state.turbo) 0x02 else 0) or (if (state.fahrenheit) 0x04 else 0),
                0, 0, 0, 0, 0, 0, 0,
                temperatureAlt,
                (state.targetHumidity ?: 40) and 0x7F,
                0x00,
                if (state.freezeProtection) 0x80 else 0,
                if (state.independentAuxHeat) 0x08 else 0,
                0x00,
            ),
            messageId,
        )
    }

    /** The state in [frame], or null when it is another kind of message. Throws when the frame is damaged. */
    fun parseState(frame: ByteArray): AcState? {
        if (frame.size < 13 || frame.u(0) != 0xAA) throw AcException(AcException.Kind.Protocol, "not an AC frame")
        if (checksum(frame, 1, frame.size - 1) != frame.u(frame.size - 1)) throw AcException(AcException.Kind.Protocol, "frame checksum")
        if (frame.u(2) != DEVICE_TYPE || frame.u(10) != STATE_RESPONSE) return null
        // Some units put a CRC-8 in the payload's last byte, others a second checksum.
        val end = frame.size - 2
        val sum = frame.u(end)
        if (crc8(frame, 10, end) != sum && checksum(frame, 10, end) != sum) throw AcException(AcException.Kind.Protocol, "payload check")
        val p = frame.copyOfRange(10, end)
        if (p.size < 17) throw AcException(AcException.Kind.Protocol, "short state")

        val fahrenheit = p.u(10) and 0x04 != 0
        var target = (p.u(2) and 0xF) + 16.0 + (if (p.u(2) and 0x10 != 0) 0.5 else 0.0)
        val alt = p.u(13) and 0x1F
        if (alt != 0) target = alt + 12.0 + (if (p.u(2) and 0x10 != 0) 0.5 else 0.0)
        return AcState(
            power = p.u(1) and 0x01 != 0,
            mode = (p.u(2) shr 5) and 0x7,
            target = target,
            fan = p.u(3) and 0x7F,
            swing = p.u(7) and 0xF,
            indoor = temperature(p.u(11), (p.u(15) and 0xF) / 10.0, fahrenheit),
            outdoor = temperature(p.u(12), (p.u(15) shr 4) / 10.0, fahrenheit),
            eco = p.u(9) and 0x10 != 0,
            turbo = p.u(8) and 0x20 != 0 || p.u(10) and 0x02 != 0,
            sleep = p.u(10) and 0x01 != 0,
            fahrenheit = fahrenheit,
            filterAlert = p.u(13) and 0x20 != 0,
            displayOn = p.u(14) != 0x70,
            errorCode = p.u(16),
            purifier = p.u(9) and 0x20 != 0,
            followMe = p.u(8) and 0x80 != 0,
            freezeProtection = p.size >= 22 && p.u(21) and 0x80 != 0,
            auxHeat = p.u(9) and 0x08 != 0,
            independentAuxHeat = p.u(8) and 0x40 != 0,
            targetHumidity = if (p.size >= 20) p.u(19) and 0x7F else null,
        )
    }

    private fun temperature(raw: Int, decimals: Double, fahrenheit: Boolean): Double? {
        if (raw == 0xFF) return null
        val t = (raw - 50) / 2.0
        val whole = t.toInt().toDouble()
        if (!fahrenheit && decimals != 0.0) return whole + if (t >= 0) decimals else -decimals
        if (decimals >= 0.5) return whole + if (t >= 0) 0.5 else -0.5
        return t
    }

    internal fun frame(type: Int, body: ByteArray, messageId: Int): ByteArray {
        val payload = body + messageId.toByte()
        val data = payload + crc8(payload, 0, payload.size).toByte()
        val header = ByteArray(10)
        header[0] = 0xAA.toByte()
        header[1] = (data.size + 10).toByte()
        header[2] = DEVICE_TYPE.toByte()
        header[9] = type.toByte()
        val withoutSum = header + data
        return withoutSum + checksum(withoutSum, 1, withoutSum.size).toByte()
    }

    private fun checksum(b: ByteArray, from: Int, to: Int): Int {
        var sum = 0
        for (i in from until to) sum += b.u(i)
        return (-sum) and 0xFF
    }

    /** CRC-8/MAXIM (reflected polynomial 0x8C), the table msmart-ng calls CRC8_854. */
    private fun crc8(b: ByteArray, from: Int, to: Int): Int {
        var crc = 0
        for (i in from until to) {
            crc = crc xor b.u(i)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0x8C else crc ushr 1 }
        }
        return crc
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}

internal fun ByteArray.u(i: Int): Int = this[i].toInt() and 0xFF
