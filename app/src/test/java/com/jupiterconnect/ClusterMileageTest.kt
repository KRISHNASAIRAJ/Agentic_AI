package com.jupiterconnect

import com.jupiterconnect.protocol.InboundId
import com.jupiterconnect.protocol.Telemetry
import com.jupiterconnect.protocol.decodeFrame
import com.jupiterconnect.session.ClusterMileage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trip mileage must come from the cluster's 0x19 byte, never a manual guess. */
class ClusterMileageTest {

    private fun frame(id: Int): ByteArray = ByteArray(20).apply {
        this[0] = 0x5A
        this[1] = id.toByte()
        this[19] = 0xFF.toByte()
    }

    private fun economyFrame(avg: Int): ByteArray = frame(InboundId.ECONOMY).apply {
        this[8] = avg.toByte()
    }

    private fun speedoFrame(ignitionOn: Boolean): ByteArray =
        frame(InboundId.SPEEDOMETER_1).apply {
            this[12] = if (ignitionOn) 0x20 else 0x80.toByte()
        }

    @Test
    fun capture_uses_raw_cluster_economy_even_when_live_flags_flicker() {
        // Telemetry.tripMileageKmpl is gated on connected && ignitionOn; a
        // transient flag glitch must not stop the ride from capturing 0x19.
        val flickered = Telemetry(
            connected = false, ignitionOn = false, averageFuelEconomy = 58)
        assertEquals(0, flickered.tripMileageKmpl)
        assertEquals(58, ClusterMileage.capture(0, flickered.averageFuelEconomy, true))
    }

    @Test
    fun capture_ignores_implausible_and_zero_bytes_within_one_ride() {
        assertEquals(58, ClusterMileage.capture(58, 0, true))
        assertEquals(58, ClusterMileage.capture(58, 255, true))
        assertEquals(58, ClusterMileage.capture(58, 3, true))
        assertEquals(62, ClusterMileage.capture(58, 62, true))
        assertEquals(62, ClusterMileage.capture(62, 61, rideActive = false))
    }

    @Test
    fun saved_ride_has_cluster_value_only_and_never_a_manual_estimate() {
        assertEquals(58, ClusterMileage.forRide(58))
        // No cluster reading means 0 (hidden on the dash), never a calculated
        // distance / litres figure.
        assertEquals(0, ClusterMileage.forRide(0))
        assertTrue(ClusterMileage.valid(58))
        assertFalse(ClusterMileage.valid(0))
    }

    @Test
    fun economy_frame_zero_does_not_wipe_last_plausible_value() {
        var t = decodeFrame(economyFrame(58), Telemetry(connected = true, ignitionOn = true))!!
        assertEquals(58, t.averageFuelEconomy)
        t = decodeFrame(economyFrame(0), t)!!
        assertEquals(58, t.averageFuelEconomy)
        assertEquals(58, t.tripMileageKmpl)
    }

    @Test
    fun ignition_off_clears_economy_for_the_next_ride() {
        var t = decodeFrame(economyFrame(58), Telemetry(connected = true))!!
        t = decodeFrame(speedoFrame(true), t)!!
        assertEquals(58, t.tripMileageKmpl)
        t = decodeFrame(speedoFrame(false), t)!!
        assertEquals(0, t.averageFuelEconomy)
        assertEquals(0, t.tripMileageKmpl)
    }
}
