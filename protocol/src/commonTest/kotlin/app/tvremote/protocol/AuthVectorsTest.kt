package app.tvremote.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Fixed outputs, recorded on the JVM before Auth moved to common code and
 * checked against Python's hmac module. Every platform must produce them.
 */
class AuthVectorsTest {
    private fun hmacHex(key: ByteArray, msg: String) = Auth.hex(Auth.hmac(key, msg))

    // RFC 4231 test cases 1, 2 and 6.
    @Test fun hmacMatchesRfc4231() {
        assertEquals(
            "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7",
            hmacHex(ByteArray(20) { 0x0b }, "Hi There"),
        )
        assertEquals(
            "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
            hmacHex("Jefe".encodeToByteArray(), "what do ya want for nothing?"),
        )
        assertEquals(
            "60e431591ee0b67f0d8a26aacbf5b77f8e0bc6213728c5140546040f0ee37f54",
            hmacHex(ByteArray(131) { 0xaa.toByte() }, "Test Using Larger Than Block-Size Key - Hash Key First"),
        )
    }

    private val fp = "ab".repeat(32)
    private val key = "11".repeat(32)
    private val nonce = "22".repeat(16)

    @Test fun proofsAreFixed() {
        val client = "6dffcd964b95e96c488515c32522327129aaa044adb4976ed732a215f310dec7"
        val server = "c882d03a0471755175d84ca7849ad51f1fc7c2afef8cd62d60dd17c2b96584de"
        assertEquals(client, Auth.proof(key, nonce, fp, Auth.CLIENT))
        assertEquals(server, Auth.proof(key, nonce, fp, Auth.SERVER))
        assertTrue(Auth.verify(key, nonce, fp, Auth.SERVER, server))
        assertFalse(Auth.verify(key, nonce, fp, Auth.SERVER, client))
        assertFalse(Auth.verify(key, nonce, fp, Auth.SERVER, server.dropLast(1)))
        assertFalse(Auth.verify(key, nonce, fp, Auth.SERVER, ""))
    }

    @Test fun commitmentsAreFixed() {
        val n = ByteArray(16) { it.toByte() }
        val nh = "000102030405060708090a0b0c0d0e0f"
        assertEquals(nh, Passkey.hex(n))
        val phone = "650f3641b31de8960fe083f7a37f0b8ca21aafefe0c876a9304f0d5059f36079"
        val tv = "7c6859e5f72224605aac3f081e076c85887ecd2ed1c4c131dd8accd97bb40494"
        assertEquals(phone, Passkey.commit(Passkey.PHONE, 0, n, fp, 1))
        assertEquals(tv, Passkey.commit(Passkey.TV, 19, n, fp, 0))
        assertTrue(Passkey.opens(phone, Passkey.PHONE, 0, nh, fp, 1))
        assertFalse(Passkey.opens(phone, Passkey.PHONE, 0, nh, fp, 0))
        assertTrue(Passkey.opens(tv, Passkey.TV, 19, nh, fp, 0))
        assertFalse(Passkey.opens(tv, Passkey.TV, 19, nh.uppercase(), fp, 0))
        assertFalse(Passkey.opens(tv, Passkey.TV, 19, nh.drop(2), fp, 0))
    }

    @Test fun randomValuesHaveTheRightShape() {
        assertTrue(Regex("[0-9]{6}").matches(Auth.newCode()))
        assertTrue(Regex("[0-9a-f]{32}").matches(Auth.newNonce()))
        assertTrue(Regex("[0-9a-f]{16}").matches(Auth.newId()))
        assertTrue(Regex("[0-9a-f]{64}").matches(Auth.newSecret()))
        assertEquals(16, Passkey.newNonce().size)
        assertEquals(1, Passkey.bit("000001", 0))
        assertEquals(1, Passkey.bit("524288", 19))
        assertEquals(Credential("0123456789abcdef", key, fp), Credential.decode("0123456789abcdef:$key:$fp"))
    }
}
