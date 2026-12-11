package app.tvremote.lan

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal actual fun aes(encrypt: Boolean, cbc: Boolean, key: ByteArray, data: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(if (cbc) "AES/CBC/NoPadding" else "AES/ECB/NoPadding")
    val mode = if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE
    val spec = SecretKeySpec(key, "AES")
    if (cbc) cipher.init(mode, spec, IvParameterSpec(ByteArray(16))) else cipher.init(mode, spec)
    return cipher.doFinal(data)
}

internal actual fun md5(data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(data)

internal actual fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)
