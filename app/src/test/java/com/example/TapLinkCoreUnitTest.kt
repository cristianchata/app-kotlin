package com.example

import com.example.data.util.DomainValidator
import com.example.location.LocationPolicy
import com.example.push.OfferEventTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapLinkCoreUnitTest {

    @Test
    fun domainValidator_acceptsValidHostnamesAndRejectsUnsafeInputs() {
        assertEquals("reparto.taplink.test", DomainValidator.normalizeAndValidate("  Reparto.TapLink.Test. "))
        assertEquals("app.ejemplo.com", DomainValidator.normalizeAndValidate("app.ejemplo.com"))

        assertNull(DomainValidator.normalizeAndValidate("https://reparto.taplink.test"))
        assertNull(DomainValidator.normalizeAndValidate("reparto.taplink.test/api/v1"))
        assertNull(DomainValidator.normalizeAndValidate("user@reparto.taplink.test"))
        assertNull(DomainValidator.normalizeAndValidate("reparto.taplink.test:8443"))
        assertNull(DomainValidator.normalizeAndValidate("localhost"))
        assertNull(DomainValidator.normalizeAndValidate("127.0.0.1"))
    }

    @Test
    fun buildSafeOfferUrl_reconstructsStrictlyFromConfiguredOrigin() {
        assertEquals(
            "https://reparto.taplink.test/?oferta=42",
            DomainValidator.buildSafeOfferUrl("reparto.taplink.test", "oferta_viaje", "42"),
        )
        assertNull(DomainValidator.buildSafeOfferUrl("reparto.taplink.test", "otro_tipo", "42"))
        assertNull(DomainValidator.buildSafeOfferUrl("reparto.taplink.test", "oferta_viaje", "0"))
        assertNull(DomainValidator.buildSafeOfferUrl("reparto.taplink.test", "oferta_viaje", "-5"))
        assertNull(DomainValidator.buildSafeOfferUrl("reparto.taplink.test", "oferta_viaje", "42&evil=1"))
    }

    @Test
    fun locationPolicy_enforcesBoundsAndFreshness() {
        val now = 1_797_802_200_000L
        assertTrue(LocationPolicy.isValidCoordinates(-12.0951234, -76.7705678))
        assertFalse(LocationPolicy.isValidCoordinates(91.0, 0.0))
        assertFalse(LocationPolicy.isValidCoordinates(0.0, -181.0))

        assertTrue(LocationPolicy.isTimestampAcceptable(now - 10_000L, now))
        assertTrue(LocationPolicy.isTimestampAcceptable(now + 5_000L, now))
        assertFalse(LocationPolicy.isTimestampAcceptable(now - 90_000L, now))
        assertFalse(LocationPolicy.isTimestampAcceptable(now + 15_000L, now))
        assertFalse(LocationPolicy.isTimestampAcceptable(0L, now))
    }

    @Test
    fun offerEventTracker_deduplicatesSameEventId() {
        OfferEventTracker.clearAll()
        assertFalse(OfferEventTracker.markSeenAndCheckDuplicate("187"))
        assertTrue(OfferEventTracker.markSeenAndCheckDuplicate("187"))
        assertFalse(OfferEventTracker.markSeenAndCheckDuplicate("188"))
        assertNotNull(OfferEventTracker.activeAlert)
    }
}
