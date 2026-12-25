package com.piwi.apkcopy

import com.android.apksig.ApkSigner as GoogleApkSigner
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Date

object ApkSigner {

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    fun sign(inputApk: File, outputApk: File, certDn: String = "CN=ApkUstasi, O=Piwi, C=TR") {
        val keyGen = KeyPairGenerator.getInstance("RSA")
        keyGen.initialize(2048)
        val keyPair = keyGen.generateKeyPair()

        val now = System.currentTimeMillis()
        val startDate = Date(now - 24L * 60 * 60 * 1000)
        val endDate = Date(now + 365L * 25 * 24 * 60 * 60 * 1000)
        val serial = BigInteger.valueOf(now)
        val dn = X500Name(certDn)

        val certBuilder = JcaX509v3CertificateBuilder(
            dn, serial, startDate, endDate, dn, keyPair.public
        )
        val contentSigner = JcaContentSignerBuilder("SHA256withRSA")
            .setProvider(BouncyCastleProvider.PROVIDER_NAME)
            .build(keyPair.private)

        val cert: X509Certificate = JcaX509CertificateConverter()
            .setProvider(BouncyCastleProvider.PROVIDER_NAME)
            .getCertificate(certBuilder.build(contentSigner))

        val signerConfig = GoogleApkSigner.SignerConfig.Builder(
            "APKUSTASI",
            keyPair.private,
            listOf(cert)
        ).build()

        if (outputApk.exists()) outputApk.delete()

        val apkSigner = GoogleApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setMinSdkVersion(24)
            .build()

        apkSigner.sign()
    }
}
