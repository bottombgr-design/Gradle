package org.netplatform.designsystem.components


import org.junit.Assert.assertEquals
import org.junit.Test

class ChartMathTest {
    @Test
    fun emptySeriesStaysEmpty() = assertEquals(emptyList<Float>(), normalizeSamples(emptyList()))

    @Test
    fun scalesAgainstThePeak() =
        assertEquals(listOf(0.25f, 1f, 0.5f), normalizeSamples(listOf(1f, 4f, 2f)))

    @Test
    fun allZeroSeriesDoesNotDivideByZero() =
        assertEquals(listOf(0f, 0f), normalizeSamples(listOf(0f, 0f)))

    @Test
    fun invalidSamplesCountAsZero() = assertEquals(
        listOf(0f, 0f, 0f, 1f),
        normalizeSamples(listOf(-3f, Float.NaN, Float.POSITIVE_INFINITY, 2f)),
    )
}
