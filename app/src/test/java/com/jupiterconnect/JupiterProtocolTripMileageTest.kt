package com.jupiterconnect

import com.jupiterconnect.protocol.InboundId
import com.jupiterconnect.protocol.Telemetry
import com.jupiterconnect.protocol.decodeFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Trip mileage as the cluster displays it: trip distance from the 0x10
 * speedometer frame (bytes 14..16, u24 BE / 10) paired with the average
 * economy byte from the 0x19 ECONOMY frame (byte 8). The cluster reports
 * mileage only some time after the ride starts and returns it to 0 at
 * ignition-off; the app must mirror that instead of keeping a stale value.
 */
class JupiterProtocolTripMileageTest {

    private fun frame(id: Int): ByteArray = ByteArray(20).apply {
        this[0] = 0x5A
        this[1] = id.toByte()
        this[19] = 0xFF.toByte()
    }

    /** 0x19 ECONOMY: byte 8 = average economy, byte 9 = instant, 11..12 = DTE. */
    private fun economyFrame(avgKmpl: Int, instKmpl: Int): ByteArray =
        frame(InboundId.ECONOMY).apply {
            this[8] = avgKmpl.toByte()
            this[9] = instKmpl.toByte()
            this[11] = 0
            this[12] = 120.toByte()
        }

    /** 0x10 SPEEDOMETER_1: byte 12 bit 7 inverted = ignition, 14..16 = trip tenths. */
    private fun speedoFrame(ignitionOn: Boolean, tripTenths: Int): ByteArray =
        frame(InboundId.SPEEDOMETER_1).apply {
            this[12] = if (ignitionOn) 0 else 0x80.toByte()
            this[14] = (tripTenths ushr 16).toByte()
            this[15] = (tripTenths ushr 8).toByte()
            this[16] = tripTenths.toByte()
        }

    @Test
    fun trip_mileage_pairs_trip_meter_with_cluster_average() {
        var t = decodeFrame(economyFrame(58, 44), Telemetry(connected = true))!!
        assertEquals(58, t.averageFuelEconomy)
        assertEquals(44, t.instantEconomy)
        assertEquals(120, t.distanceToEmptyKm)

        t = decodeFrame(speedoFrame(ignitionOn = true, tripTenths = 124), t)!!
        assertTrue(t.ignitionOn)
        assertEquals(12.4, t.tripMeterKm, 0.001)
        // Riding with ignition on: the displayed trip mileage is the cluster byte.
        assertEquals(58, t.tripMileageKmpl)
    }

    @Test
    fun ignition_off_zeroes_trip_mileage_but_keeps_trip_distance() {
        var t = decodeFrame(economyFrame(58, 44), Telemetry(connected = true))!!
        t = decodeFrame(speedoFrame(ignitionOn = true, tripTenths = 124), t)!!
        assertEquals(58, t.tripMileageKmpl)

        t = decodeFrame(speedoFrame(ignitionOn = false, tripTenths = 124), t)!!
        assertFalse(t.ignitionOn)
        assertEquals(0, t.averageFuelEconomy)
        assertEquals(0, t.instantEconomy)
        assertEquals(0, t.tripMileageKmpl)
        // Trip A/B distance itself persists on the cluster across ignition cycles.
        assertEquals(12.4, t.tripMeterKm, 0.001)
    }

    @Test
    fun trip_mileage_is_zero_when_disconnected_or_ignition_off() {
        // Link dropped at power-down: no final ignition-off frame arrives, so
        // the carried-over average must not be shown as the current trip value.
        assertEquals(
            0,
            Telemetry(connected = false, ignitionOn = true, averageFuelEconomy = 58)
                .tripMileageKmpl)
        assertEquals(
            0,
            Telemetry(connected = true, ignitionOn = false, averageFuelEconomy = 58)
                .tripMileageKmpl)
        assertEquals(
            58,
            Telemetry(connected = true, ignitionOn = true, averageFuelEconomy = 58)
                .tripMileageKmpl)
    }
}
