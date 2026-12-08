package app.tvremote.atv

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH

@OptIn(ExperimentalForeignApi::class)
actual fun sha256(data: ByteArray): ByteArray {
    val out = ByteArray(CC_SHA256_DIGEST_LENGTH)
    // addressOf(0) needs at least one element, so an empty input hashes a pinned one-byte stand-in with length 0.
    val input = if (data.isEmpty()) ByteArray(1) else data
    input.usePinned { src ->
        out.usePinned { dst ->
            CC_SHA256(src.addressOf(0), data.size.convert(), dst.addressOf(0).reinterpret())
        }
    }
    return out
}
