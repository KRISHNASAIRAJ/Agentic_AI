package com.jupiterconnect

import com.jupiterconnect.traffic.RoadSpeedLimit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoadSpeedLimitTest {

    @Test
    fun plain_and_unit_suffixed_maxspeed_tags_are_kmh() {
        assertEquals(50, RoadSpeedLimit.parseMaxspeed("50"))
        assertEquals(50, RoadSpeedLimit.parseMaxspeed("50 km/h"))
        assertEquals(60, RoadSpeedLimit.parseMaxspeed("60"))
    }

    @Test
    fun mph_is_converted_and_non_numeric_tags_are_ignored() {
        assertEquals(48, RoadSpeedLimit.parseMaxspeed("30 mph"))
        assertNull(RoadSpeedLimit.parseMaxspeed("none"))
        assertNull(RoadSpeedLimit.parseMaxspeed("walk"))
        assertNull(RoadSpeedLimit.parseMaxspeed(null))
    }

    @Test
    fun most_common_limit_wins_and_a_tie_prefers_the_higher_road() {
        assertEquals(50, RoadSpeedLimit.pickLimit(listOf(50, 50, 30)))
        assertEquals(60, RoadSpeedLimit.pickLimit(listOf(40, 60)))
        assertNull(RoadSpeedLimit.pickLimit(emptyList()))
    }

    @Test
    fun cache_cell_is_coarse_enough_to_reuse_along_one_road() {
        assertEquals(
            RoadSpeedLimit.cellKey(17.42681, 78.33571),
            RoadSpeedLimit.cellKey(17.42684, 78.33568),
        )
    }
}
