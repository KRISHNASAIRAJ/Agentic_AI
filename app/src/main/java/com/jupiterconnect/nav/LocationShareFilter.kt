package com.jupiterconnect.nav

/**
 * Shared live/one-time location notifications from chat apps are map pins,
 * not text messages: they must never open a message card on the cluster.
 * Ordinary chat text that merely mentions a place stays visible.
 */
object LocationShareFilter {

    private val LOCATION_BODIES = setOf(
        "location",
        "live location",
        "current location",
        "shared a location",
        "shared location",
        "location shared",
        "live location shared",
        "pin a location",
    )

    private val MAPS_LINKS = listOf(
        "maps.app.goo.gl",
        "goo.gl/maps",
        "google.com/maps",
        "maps.google.com",
        "goo.gl/m",
    )

    fun isLocationShare(body: String, title: String = ""): Boolean {
        val b = body.trim().lowercase()
        val t = title.trim().lowercase()
        // WhatsApp often prefixes the pin emoji ("📍 Location").
        val normalized = b.trimStart { !it.isLetterOrDigit() }
        if (b in LOCATION_BODIES || normalized in LOCATION_BODIES) return true
        if (MAPS_LINKS.any { b.contains(it) }) return true
        if (t in LOCATION_BODIES || t.endsWith(" shared a location")) return true
        if (t == "location" && b.isBlank()) return true
        return false
    }
}
