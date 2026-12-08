package app.tvremote.protocol

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private val random = SecureRandom()

internal actual fun hmacSha256(key: ByteArray, message: ByteArray): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(message)
}

internal actual fun secureRandomBytes(n: Int): ByteArray = ByteArray(n).also(random::nextBytes)

internal actual fun secureRandomInt(bound: Int): Int = random.nextInt(bound)
