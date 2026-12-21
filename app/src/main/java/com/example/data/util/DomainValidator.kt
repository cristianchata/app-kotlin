package com.example.data.util

import java.util.Locale

object DomainValidator {
    private val HOSTNAME_LABEL = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")
    private val POSITIVE_DECIMAL_ID = Regex("^[0-9]+$")
    const val OFFER_EVENT_TYPE = "oferta_viaje"

    /**
     * Normalizes a user-supplied courier domain (removes accidental whitespace and trailing dot).
     * Rejects schemes, paths, queries, fragments, ports, userinfo, and invalid hostname characters.
     */
    fun normalizeAndValidate(raw: String): String? {
        val candidate = raw.trim().lowercase(Locale.ROOT).trimEnd('.')
        if (candidate.isEmpty() || candidate.length > 253) return null
        if (candidate.contains("://") || candidate.contains('/') || candidate.contains('?') ||
            candidate.contains('#') || candidate.contains('@') || candidate.contains(':') ||
            candidate.any { it.isWhitespace() }
        ) {
            return null
        }
        val labels = candidate.split('.')
        if (labels.size < 2) return null
        if (labels.any { !HOSTNAME_LABEL.matches(it) }) return null
        // Disallow purely numeric last label (raw IPs are not valid TLS courier domains)
        if (labels.last().all { it.isDigit() }) return null
        return candidate
    }

    fun apiBaseUrl(domain: String): String {
        val safeDomain = normalizeAndValidate(domain) ?: "reparto.taplink.test"
        return "https://$safeDomain/api/v1/"
    }

    fun webPanelUrl(domain: String): String {
        val safeDomain = normalizeAndValidate(domain) ?: "reparto.taplink.test"
        return "https://$safeDomain/"
    }

    /**
     * Strictly validates incoming FCM offer data and reconstructs the browser URL
     * using ONLY the configured HTTPS origin and `?oferta=<viaje_id>`.
     * Ignores any arbitrary `url` value sent in the notification payload.
     */
    fun buildSafeOfferUrl(domain: String, type: String?, viajeId: String?): String? {
        if (type != OFFER_EVENT_TYPE) return null
        val cleanId = viajeId?.trim() ?: return null
        if (!isPositiveTripId(cleanId)) return null
        val safeDomain = normalizeAndValidate(domain) ?: return null
        return "https://$safeDomain/?oferta=$cleanId"
    }

    fun isPositiveTripId(viajeId: String?): Boolean {
        val cleanId = viajeId?.trim() ?: return false
        if (cleanId.isEmpty() || cleanId.length > 20) return false
        if (!POSITIVE_DECIMAL_ID.matches(cleanId)) return false
        return cleanId.any { it != '0' }
    }
}
