package com.jupiterconnect

import com.jupiterconnect.travel.RoadMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RoadMatcherTest {
    @Test
    fun parses_osrm_geojson_route_geometry() {
        val body = """
            {
              "code":"Ok",
              "routes":[{
                "distance":1234.5,
                "geometry":{"coordinates":[
                  [78.4867,17.3850],
                  [78.4870,17.3852],
                  [78.4873,17.3854]
                ]}
              }]
            }
        """.trimIndent()
        val result = RoadMatcher.parseRoute(body)
        assertNotNull(result)
        assertEquals(3, result!!.points.size)
        assertEquals(17.3850, result.points.first().first, 0.000001)
        assertEquals(78.4867, result.points.first().second, 0.000001)
        assertEquals(1234.5, result.roadDistanceM, 0.01)
    }

    @Test
    fun rejects_failed_or_empty_route() {
        assertNull(RoadMatcher.parseRoute("""{"code":"NoRoute"}"""))
        assertNull(RoadMatcher.parseRoute("not json"))
    }
}
