package com.labteto.dshmobile.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class DeepSeekPriceTextTest {
    @Test fun aPositiveUnitPriceBelowOneCentNeverBecomesFree() {
        assertEquals("0.0025", formatDeepSeekPrice(0.0025))
        assertEquals("0.00000001", formatDeepSeekPrice(1e-8))
        assertEquals("13.504", formatDeepSeekPrice(13.504))
    }

    @Test fun ordinaryPricesKeepTheirDigitsWithoutTrailingZerosOrFloatNoise() {
        assertEquals("0", formatDeepSeekPrice(0.0))
        assertEquals("0.3", formatDeepSeekPrice(0.1 + 0.2))
        assertEquals("0.1", formatDeepSeekPrice(0.7 - 0.6))
        assertEquals("0.1234567890123456", formatDeepSeekPrice(0.1234567890123456))
        assertEquals("13.5", formatDeepSeekPrice(13.50))
        assertEquals("27", formatDeepSeekPrice(27.0))
        assertEquals("1234567.89", formatDeepSeekPrice(1234567.89))
    }

    @Test fun aMissingOrInvalidRateIsNotAZeroPrice() {
        listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0).forEach { invalid ->
            assertEquals("—", formatDeepSeekPrice(invalid))
        }
    }
}
