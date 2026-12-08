package app.tvremote.protocol

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.kCCHmacAlgSHA256
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import platform.posix.arc4random_uniform

@OptIn(ExperimentalForeignApi::class)
internal actual fun hmacSha256(key: ByteArray, message: ByteArray): ByteArray {
    val out = ByteArray(CC_SHA256_DIGEST_LENGTH)
    // addressOf(0) needs at least one element; an empty input passes a one-byte stand-in with length 0.
    val k = if (key.isEmpty()) ByteArray(1) else key
    val m = if (message.isEmpty()) ByteArray(1) else message
    k.usePinned { kp ->
        m.usePinned { mp ->
            out.usePinned { op ->
                CCHmac(kCCHmacAlgSHA256, kp.addressOf(0), key.size.convert(), mp.addressOf(0), message.size.convert(), op.addressOf(0))
            }
        }
    }
    return out
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun secureRandomBytes(n: Int): ByteArray {
    val out = ByteArray(n)
    if (n == 0) return out
    val status = out.usePinned { SecRandomCopyBytes(kSecRandomDefault, n.convert(), it.addressOf(0)) }
    check(status == errSecSuccess) { "SecRandomCopyBytes failed" }
    return out
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun secureRandomInt(bound: Int): Int {
    require(bound > 0)
    return arc4random_uniform(bound.convert()).toInt()
}
