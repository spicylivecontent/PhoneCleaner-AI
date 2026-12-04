package com.phonecleaner.ai.adb

import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

/**
 * The app's own ADB identity: an RSA key and a self-signed certificate, created
 * once and kept in the app's private storage. The phone remembers it after pairing.
 */
class AdbKeys(val privateKey: PrivateKey, val certificate: Certificate) {
    companion object {
        fun loadOrCreate(dir: File): AdbKeys {
            val keyFile = File(dir, "adb_key.pk8")
            val certFile = File(dir, "adb_cert.der")
            runCatching {
                val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certFile.readBytes()))
                return AdbKeys(key, cert)
            }
            val keys = generate()
            dir.mkdirs()
            keyFile.writeBytes(keys.privateKey.encoded)
            certFile.writeBytes(keys.certificate.encoded)
            return keys
        }

        fun generate(): AdbKeys {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val name = X500Name("CN=PhoneCleaner AI")
            val algorithm = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
            val now = System.currentTimeMillis()
            val tbs = V3TBSCertificateGenerator().apply {
                setSerialNumber(ASN1Integer(BigInteger(63, SecureRandom()).add(BigInteger.ONE)))
                setSignature(algorithm)
                setIssuer(name)
                setSubject(name)
                setStartDate(Time(Date(now - 86_400_000L)))
                setEndDate(Time(Date(now + 30L * 365 * 86_400_000L)))
                setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.public.encoded))
            }.generateTBSCertificate()
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(pair.private)
                update(tbs.getEncoded("DER"))
                sign()
            }
            val der = DERSequence(ASN1EncodableVector().apply {
                add(tbs)
                add(algorithm)
                add(DERBitString(signature))
            }).encoded
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der))
            return AdbKeys(pair.private, cert)
        }
    }
}
