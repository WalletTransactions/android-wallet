package com.example.wallettransactions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** openspec cbr-harica-root: какие ошибки загрузки курсов считаются проблемой сертификата. */
class RateDownloadErrorsTest {

    @Test
    fun handshakeWrappingCertPathFailure_isCertificateProblem() {
        // Так HttpURLConnection на старом телефоне сообщил о корне HARICA.
        val cause = CertPathValidatorException("Trust anchor for certification path not found.")
        val ex = SSLHandshakeException("Chain validation failed").apply { initCause(CertificateException(cause)) }
        assertTrue(RateDownloadErrors.isCertificateProblem(ex))
    }

    @Test
    fun directCertPathException_isCertificateProblem() {
        assertTrue(RateDownloadErrors.isCertificateProblem(CertPathValidatorException("x")))
    }

    @Test
    fun hostnameMismatch_isCertificateProblem() {
        assertTrue(RateDownloadErrors.isCertificateProblem(SSLPeerUnverifiedException("Hostname not verified")))
    }

    @Test
    fun deepCause_isFound() {
        val inner = CertPathValidatorException("x")
        val ex = IOException("outer", RuntimeException("mid", inner))
        assertTrue(RateDownloadErrors.isCertificateProblem(ex))
    }

    @Test
    fun plainNetworkErrors_areNot() {
        assertFalse(RateDownloadErrors.isCertificateProblem(UnknownHostException("www.cbr.ru")))
        assertFalse(RateDownloadErrors.isCertificateProblem(IOException("timeout")))
        assertFalse(RateDownloadErrors.isCertificateProblem(SSLHandshakeException("Handshake failed")))
        assertFalse(RateDownloadErrors.isCertificateProblem(null))
    }
}
