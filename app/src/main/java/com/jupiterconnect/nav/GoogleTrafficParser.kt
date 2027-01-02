package com.jupiterconnect.nav

/**
 * Traffic facts published by Google Maps notifications/extras only.
 *
 * This deliberately does not call or model any third-party traffic service.
 * If Google does not expose delay/length, the list stays empty and the cluster
 * simply keeps showing the normal maneuver/incident content.
 */
object GoogleTrafficParser {
    data class Advisory(
        val level: Level,
        val delayMin: Int? = null,
        val lengthM: Int? = null,
        val text: String = "",
    )

    enum class Level { SLOW, HEAVY, JAM, UNKNOWN }

    private val DELAY_AFTER = Regex(
        """(\d{1,3})\s*(?:min(?:ute)?s?)\s*(?:delay|delays|delayed)""",
        RegexOption.IGNORE_CASE)
    private val DELAY_BEFORE = Regex(
        """(?:delay|delayed|delays)\D{0,18}(\d{1,3})\s*(?:min(?:ute)?s?)""",
        RegexOption.IGNORE_CASE)
    private val PLUS_DELAY = Regex(
        """\+\s*(\d{1,3})\s*(?:min|mins|m)\b""", RegexOption.IGNORE_CASE)
    private val LENGTH_OF = Regex(
        """(\d+(?:\.\d+)?)\s*(km|kms|kilomet(?:er|re)s?|m|met(?:er|re)s?)\s+of\s+(?:slow|heavy|dense)?\s*traffic""",
        RegexOption.IGNORE_CASE)
    private val TRAFFIC_FOR = Regex(
        """traffic\s+(?:for|over|across)\s+(\d+(?:\.\d+)?)\s*(km|kms|kilomet(?:er|re)s?|m|met(?:er|re)s?)""",
        RegexOption.IGNORE_CASE)

    fun advisories(vararg texts: String?): List<Advisory> {
        val combined = texts.filterNotNull().filter { it.isNotBlank() }.joinToString(" ")
        if (combined.isBlank() || !looksLikeTrafficContext(combined)) return emptyList()

        val out = ArrayList<Advisory>()
        val level = when {
            combined.contains("traffic jam", true) || combined.contains("jammed", true) -> Level.JAM
            combined.contains("heavy traffic", true) ||
                combined.contains("severe traffic", true) ||
                combined.contains("heavy congestion", true) -> Level.HEAVY
            combined.contains("slow traffic", true) ||
                combined.contains("slowdown", true) ||
                combined.contains("congestion", true) -> Level.SLOW
            else -> Level.UNKNOWN
        }
        if (level != Level.UNKNOWN) out += Advisory(level, text = combined.take(120))

        val delay = DELAY_AFTER.find(combined)?.groupValues?.get(1)?.toIntOrNull()
            ?: DELAY_BEFORE.find(combined)?.groupValues?.get(1)?.toIntOrNull()
            ?: PLUS_DELAY.takeIf {
                combined.contains("traffic", true) || combined.contains("congestion", true)
            }?.find(combined)?.groupValues?.get(1)?.toIntOrNull()
        if (delay != null && delay in 1..240) {
            out += Advisory(Level.UNKNOWN, delayMin = delay, text = combined.take(120))
        }

        val lengthMatch = LENGTH_OF.find(combined) ?: TRAFFIC_FOR.find(combined)
        if (lengthMatch != null) {
            val value = lengthMatch.groupValues[1].toDoubleOrNull()
            val unit = lengthMatch.groupValues[2].lowercase()
            val metres = when {
                value == null -> null
                unit.startsWith("km") || unit.startsWith("kilomet") -> (value * 1000).toInt()
                else -> value.toInt()
            }
            if (metres != null && metres in 20..200_000) {
                out += Advisory(Level.UNKNOWN, lengthM = metres, text = combined.take(120))
            }
        }
        return out.distinctBy { it.level to (it.delayMin to it.lengthM) }
    }

    /** Cluster-ready, wire-width lines. Returns no fabricated values. */
    fun lines(vararg texts: String?): List<String> {
        val result = ArrayList<String>()
        for (a in advisories(*texts)) {
            when {
                a.delayMin != null -> result += "+${a.delayMin} MIN"
                a.lengthM != null -> result += formatLength(a.lengthM)
                a.level == Level.HEAVY -> result += "HEAVY TRAFFIC"
                a.level == Level.JAM -> result += "TRAFFIC JAM"
                a.level == Level.SLOW -> result += "SLOW TRAFFIC"
            }
        }
        return result.map { it.take(17) }.distinct().take(3)
    }

    private fun formatLength(metres: Int): String =
        if (metres >= 1000) {
            val km = metres / 1000.0
            val text = if (km >= 10) km.toInt().toString()
            else String.format(java.util.Locale.US, "%.1f", km).trimEnd('0').trimEnd('.')
            "TRAFFIC ${text}KM"
        } else "TRAFFIC ${metres}M"

    private fun looksLikeTrafficContext(text: String): Boolean =
        text.contains("traffic", true) || text.contains("congestion", true) ||
            text.contains("slowdown", true) || text.contains("jam", true)
}
