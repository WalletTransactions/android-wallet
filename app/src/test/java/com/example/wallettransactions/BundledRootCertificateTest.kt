package com.example.wallettransactions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date

/**
 * openspec cbr-harica-root: вшитый корень «HARICA TLS RSA Root CA 2021» настоящий и подключён
 * к network_security_config только для cbr.ru.
 */
@RunWith(RobolectricTestRunner::class)
class BundledRootCertificateTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun root(): X509Certificate =
        context.resources.openRawResource(R.raw.harica_tls_rsa_root_2021).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
        }

    @Test
    fun rootIsHaricaRsa2021_selfSigned_andValid() {
        val c = root()
        assertTrue(c.subjectX500Principal.name.contains("HARICA TLS RSA Root CA 2021"))
        assertEquals("корень самоподписан", c.subjectX500Principal, c.issuerX500Principal)
        c.verify(c.publicKey) // подпись корня сходится с его же ключом
        c.checkValidity(Date())
        assertTrue("корень действует ещё много лет", c.notAfter.after(Date(Date().time + 365L * 24 * 3600 * 1000)))
    }

    @Test
    fun rootFingerprintIsPinned() {
        val digest = MessageDigest.getInstance("SHA-256").digest(root().encoded)
        val hex = digest.joinToString("") { "%02X".format(it) }
        // Отпечаток опубликованного корня HARICA; подмена файла в APK ломает тест.
        assertEquals("D95D0E8EDA79525BF9BEB11B14D2100D3294985F0C62D9FABD9CD999ECCB7B1D", hex)
    }

    @Test
    fun networkConfig_givesRootOnlyToCbr() {
        val xml = context.resources.getXml(R.xml.network_security_config)
        var inDomainConfig = false
        val domains = ArrayList<String>()
        val rawAnchors = ArrayList<String>()
        var rawOutsideDomainConfig = false
        var event = xml.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (xml.name) {
                    "domain-config" -> inDomainConfig = true
                    "domain" -> if (inDomainConfig) { xml.next(); domains.add(xml.text) }
                    "certificates" -> {
                        val src = xml.getAttributeValue(null, "src") ?: ""
                        if (src.startsWith("@")) {
                            if (inDomainConfig) rawAnchors.add(src) else rawOutsideDomainConfig = true
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG && xml.name == "domain-config") {
                inDomainConfig = false
            }
            event = xml.next()
        }
        assertEquals(listOf("cbr.ru"), domains)
        assertEquals(1, rawAnchors.size)
        assertTrue("вшитый корень не должен попадать в base-config", !rawOutsideDomainConfig)
    }
}
