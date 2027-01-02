package com.jupiterconnect.traffic

/**
 * Chooses the event the rider most likely means when several India matches are
 * live simultaneously. Senior international cricket wins over A/women/U19,
 * then the match with the most complete live innings wins.
 */
object CricketSelection {
    fun pick(matches: List<TrafficClient.Cricket>): TrafficClient.Cricket? =
        matches.filter { it.live && (it.runs1 > 0 || it.runs2 > 0) }
            .maxByOrNull { score(it) }

    fun score(c: TrafficClient.Cricket): Int {
        val label = "${c.match} ${c.team1} ${c.team2}"
        var score = 0
        if (label.contains("India", true)) score += 100
        if (isSeniorIndia(label)) score += 1_000
        // A live scoreboard with overs is more complete than a header-only or
        // just-started event.
        score += (c.overs1 + c.overs2).coerceAtMost(100)
        score += (c.wickets1 + c.wickets2).coerceAtMost(20)
        score += minOf(c.runs1, 500) / 10
        score += minOf(c.runs2, 500) / 10
        return score
    }

    fun isSeniorIndia(label: String): Boolean {
        if (!label.contains("India", true)) return false
        val lower = label.lowercase()
        val juniorOrSecondary = listOf(
            "india a", "india women", "india u19", "india under-19",
            "u19", "under-19", "youth", "women", "womens", "women's",
            "india blue", "india green", "india red", "india d",
        )
        return juniorOrSecondary.none { lower.contains(it) }
    }

    /** Preserve ESPN's real event label instead of replacing it with IND VS RSA. */
    fun displayLabel(c: TrafficClient.Cricket): String =
        c.match.trim().takeIf { it.isNotBlank() } ?: "${c.team1} VS ${c.team2}"
}
