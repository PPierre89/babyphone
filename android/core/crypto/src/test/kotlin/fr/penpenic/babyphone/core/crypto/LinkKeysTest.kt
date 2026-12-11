package fr.penpenic.babyphone.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkKeysTest {

    @Test
    fun `chiffrement authentifié avec données associées`() {
        val cipher = SecretKeyAeadCipher(LinkKeys.generate())
        val sealed = cipher.seal("bonjour".toByteArray(), "aad".toByteArray())
        assertArrayEquals("bonjour".toByteArray(), cipher.open(sealed, "aad".toByteArray()))
        assertNull(cipher.open(sealed, "autre".toByteArray()))
        sealed[sealed.size - 1] = (sealed.last() + 1).toByte()
        assertNull(cipher.open(sealed, "aad".toByteArray()))
    }

    @Test
    fun `IV différent à chaque message`() {
        val cipher = SecretKeyAeadCipher(LinkKeys.generate())
        val a = cipher.seal(ByteArray(4), ByteArray(0))
        val b = cipher.seal(ByteArray(4), ByteArray(0))
        assertFalse(a.copyOf(12).contentEquals(b.copyOf(12)))
    }

    @Test
    fun `preuve d'appairage liée à la clé et aux identifiants`() {
        val secret = Secrets.randomBytes(32)
        val key = ByteArray(91) { 1 }
        val proof = PairingProof.compute(secret, key, "parent_a", "bebe_b")
        assertTrue(PairingProof.verify(secret, key, "parent_a", "bebe_b", proof))
        assertFalse(PairingProof.verify(secret, ByteArray(91) { 2 }, "parent_a", "bebe_b", proof))
        assertFalse(PairingProof.verify(secret, key, "parent_c", "bebe_b", proof))
        assertFalse(PairingProof.verify(Secrets.randomBytes(32), key, "parent_a", "bebe_b", proof))
        // Découpage ambigu impossible grâce aux longueurs
        assertFalse(PairingProof.verify(secret, key, "parent_ab", "ebe_b", proof))
    }

    @Test
    fun `identifiants et base64url`() {
        val id = Secrets.randomId()
        assertEquals(32, id.length)
        assertTrue(id.matches(Regex("^[0-9a-f]+$")))
        assertArrayEquals(byteArrayOf(1, 2, 3), Secrets.unb64(Secrets.b64(byteArrayOf(1, 2, 3))))
        assertNull(Secrets.unb64("@@@"))
    }
}
