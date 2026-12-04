package com.phonecleaner.ai

import com.phonecleaner.ai.adb.AdbKeys
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.Signature
import java.security.cert.X509Certificate

class AdbKeysTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun createsValidSelfSignedIdentityAndReloadsIt() {
        val keys = AdbKeys.loadOrCreate(tmp.root)
        val cert = keys.certificate as X509Certificate
        cert.checkValidity()
        cert.verify(cert.publicKey)
        assertEquals("RSA", keys.privateKey.algorithm)
        // The private key matches the certificate.
        val data = "hello".toByteArray()
        val sig = Signature.getInstance("SHA256withRSA").run { initSign(keys.privateKey); update(data); sign() }
        assert(Signature.getInstance("SHA256withRSA").run { initVerify(cert.publicKey); update(data); verify(sig) })
        val again = AdbKeys.loadOrCreate(tmp.root)
        assertArrayEquals(keys.certificate.encoded, again.certificate.encoded)
        assertArrayEquals(keys.privateKey.encoded, again.privateKey.encoded)
    }
}
