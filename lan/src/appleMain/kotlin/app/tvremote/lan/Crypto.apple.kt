package app.tvremote.lan

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCCrypt
import platform.CoreCrypto.CC_MD5
import platform.CoreCrypto.CC_MD5_DIGEST_LENGTH
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.kCCAlgorithmAES
import platform.CoreCrypto.kCCDecrypt
import platform.CoreCrypto.kCCEncrypt
import platform.CoreCrypto.kCCOptionECBMode
import platform.CoreCrypto.kCCSuccess
import platform.posix.size_tVar

@OptIn(ExperimentalForeignApi::class)
internal actual fun aes(encrypt: Boolean, cbc: Boolean, key: ByteArray, data: ByteArray): ByteArray {
    require(data.isNotEmpty() && data.size % 16 == 0) { "AES input must be whole 16-byte blocks" }
    val out = ByteArray(data.size)
    val iv = ByteArray(16)
    memScoped {
        val moved = alloc<size_tVar>()
        val status = key.usePinned { k ->
            data.usePinned { d ->
                out.usePinned { o ->
                    iv.usePinned { v ->
                        CCCrypt(
                            (if (encrypt) kCCEncrypt else kCCDecrypt).convert<UInt>(),
                            kCCAlgorithmAES.convert<UInt>(),
                            if (cbc) 0u else kCCOptionECBMode.convert<UInt>(),
                            k.addressOf(0), key.size.convert<ULong>(),
                            if (cbc) v.addressOf(0) else null,
                            d.addressOf(0), data.size.convert<ULong>(),
                            o.addressOf(0), out.size.convert<ULong>(),
                            moved.ptr,
                        )
                    }
                }
            }
        }
        check(status == kCCSuccess) { "CCCrypt failed: $status" }
    }
    return out
}

// MD5 is what the Midea protocol signs with; it is not used for anything this app keeps secret.
@Suppress("DEPRECATION")
@OptIn(ExperimentalForeignApi::class)
internal actual fun md5(data: ByteArray): ByteArray = digest(data, CC_MD5_DIGEST_LENGTH) { src, len, dst ->
    CC_MD5(src, len.convert(), dst)
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun sha256(data: ByteArray): ByteArray = digest(data, CC_SHA256_DIGEST_LENGTH) { src, len, dst ->
    CC_SHA256(src, len.convert(), dst)
}

@OptIn(ExperimentalForeignApi::class)
private inline fun digest(
    data: ByteArray,
    size: Int,
    hash: (kotlinx.cinterop.CPointer<kotlinx.cinterop.ByteVar>, Int, kotlinx.cinterop.CPointer<kotlinx.cinterop.UByteVar>) -> Unit,
): ByteArray {
    val out = ByteArray(size)
    // addressOf(0) needs at least one element, so an empty input hashes a pinned one-byte stand-in with length 0.
    val input = if (data.isEmpty()) ByteArray(1) else data
    input.usePinned { src -> out.usePinned { dst -> hash(src.addressOf(0), data.size, dst.addressOf(0).reinterpret()) } }
    return out
}
