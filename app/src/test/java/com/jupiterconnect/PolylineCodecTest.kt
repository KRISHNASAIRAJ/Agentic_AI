package com.jupiterconnect.travel

import org.junit.Assert.assertEquals
import org.junit.Test

class PolylineCodecTest {
    @Test
    fun encodeDecodeRoundTripsCoordinates() {
        val points = listOf(
            17.3850 to 78.4867,
            17.3861 to 78.4879,
            17.3842 to 78.4901,
        )
        val encoded = PolylineCodec.encode(points)
        val decoded = PolylineCodec.decode(encoded)
        assertEquals(points.size, decoded.size)
        points.zip(decoded).forEach { (a, b) ->
            assertEquals(a.first, b.first, 1e-5)
            assertEquals(a.second, b.second, 1e-5)
        }
    }

    @Test
    fun emptyAndNegativeDeltasAreStable() {
        assertEquals("", PolylineCodec.encode(emptyList()))
        val points = listOf(17.00001 to 78.00001, 16.99999 to 77.99999)
        val decoded = PolylineCodec.decode(PolylineCodec.encode(points))
        assertEquals(2, decoded.size)
        assertEquals(16.99999, decoded[1].first, 1e-5)
        assertEquals(77.99999, decoded[1].second, 1e-5)
    }
}
