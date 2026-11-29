package com.example.wallettransactions

import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Разбор ошибок загрузки курсов (openspec cbr-harica-root). Чистая логика без экрана.
 */
object RateDownloadErrors {

    /**
     * Ошибка из-за проверки сертификата сайта-источника: телефон не доверяет цепочке
     * (`CertPathValidatorException: Trust anchor for certification path not found`), сертификат
     * недействителен или не подходит сайту. Ищет причину по всей цепочке `cause`, потому что
     * `HttpURLConnection` заворачивает её в `SSLHandshakeException`.
     */
    @JvmStatic
    fun isCertificateProblem(error: Throwable?): Boolean {
        var current = error
        var depth = 0
        while (current != null && depth < 10) {
            if (current is CertPathValidatorException
                || current is CertificateException
                || current is SSLPeerUnverifiedException
            ) return true
            current = current.cause
            depth++
        }
        return false
    }
}
