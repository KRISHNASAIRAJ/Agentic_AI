package com.jupiterconnect.nav

/** One normalised turn-by-turn instruction, provider-agnostic. */
data class NavInstruction(
    val title: String,
    val street: String,
    val distanceMeters: Int,
    val etaMinutes: Int = 0,
    val pictogram: Int = STRAIGHT,
    val provider: String = "",
    /** Total distance left to the destination (cluster's "km left" field). */
    val remainingMeters: Int = -1,
    /** Road incidents / advisories in this Maps notification (short dash lines). */
    val incidents: List<String> = emptyList(),
    /** Google-published speed limit when the notification exposes one. */
    val speedLimitKmh: Int? = null,
) {
    val displayLine: String
        get() = listOf(title, street).firstOrNull { it.isNotBlank() } ?: "Navigating"

    companion object {
        const val LEFT = Pictograms.TURN_LEFT
        const val RIGHT = Pictograms.TURN_RIGHT
        const val MERGE = 14
        const val FORK = 15
        const val ROUNDABOUT = Pictograms.ROUNDABOUT
        const val STRAIGHT = Pictograms.CONTINUE_STRAIGHT
    }
}

data class ParsedNav(
    val maneuver: String = "",
    val street: String = "",
    val distanceMeters: Int = -1,
    val etaMinutes: Int = 0,
    val pictogram: Int = NavInstruction.STRAIGHT,
    val speedLimitKmh: Int? = null,
)

/**
 * The cluster text row holds 17 bytes. Longer directions are shown as a
 * sliding window so the whole street name is readable over a few ticks.
 */
object NavScroll {
    const val WIDTH = 17
    private const val GAP = "    "

    /** [offset] advances by a couple of characters on each navigation tick. */
    fun window(text: String, offset: Int): String {
        if (text.length <= WIDTH) return text
        val loop = text + GAP
        val start = Math.floorMod(offset, loop.length)
        val doubled = loop + loop
        return doubled.substring(start, start + WIDTH)
    }
}

/**
 * Roundabout exit lines ("EXIT 2 - MG Road") alternate every [flipMs] between
 * the exit line and "AT ROUNDABOUT <exit>" - both phases carry the exit number,
 * so the rider never loses which exit to take while the wording swaps.
 * Detection is case-insensitive: Google Maps posts the instruction in mixed,
 * all-lower and all-upper case, and the exit must work in every one of them.
 * Pure and clock-injected so the nav bridge can drive it per tick.
 */
class RoundaboutAlternator(private val flipMs: Long = 2_500L) {
    private var exitLine: String? = null
    private var showWord = false
    private var flipAtMs = 0L

    fun shownLine(line: String, nowMs: Long): String {
        if (!isExitLine(line)) {
            reset()
            return line
        }
        if (exitLine != line) {
            exitLine = line
            showWord = false
            flipAtMs = nowMs + flipMs
        } else if (nowMs >= flipAtMs) {
            showWord = !showWord
            flipAtMs = nowMs + flipMs
        }
        if (!showWord) return line
        val exit = EXIT_NUMBER.find(line)?.groupValues?.get(1) ?: return line
        return "$WORD $exit".take(NavScroll.WIDTH)
    }

    fun reset() {
        exitLine = null
        showWord = false
        flipAtMs = 0L
    }

    companion object {
        const val WORD = "AT ROUNDABOUT"
        private val EXIT_NUMBER = Regex("""\bEXIT\s+(\d+)\b""", RegexOption.IGNORE_CASE)

        fun isExitLine(line: String): Boolean =
            line.startsWith("EXIT ", ignoreCase = true) &&
                line.getOrNull(5)?.isDigit() == true
    }
}

/** Parse Google Maps / MapMyIndia notification extras without a maps SDK. */
object NavParsing {
    private val DISTANCE = Regex("""(\d+(?:[.,]\d+)?)\s*(km|mi|ft|m)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val ETA = Regex("""(\d+)\s*(?:min|mins|minutes|hr|hrs|hour|hours)\b""", RegexOption.IGNORE_CASE)
    private val CLOCK = Regex("""\b(\d{1,2}):(\d{2})\s*([AaPp])\.?[Mm]\.?\b""")
    private val ARRIVAL_TEXT = Regex(
        """\s*(?:arrive|arrival|eta|expected)\b[^,;]*""", RegexOption.IGNORE_CASE)

    /** Ordinal-word exits Maps uses ("take the second exit"). */
    private val EXIT_WORDS = mapOf(
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4,
        "fifth" to 5, "sixth" to 6, "seventh" to 7, "eighth" to 8,
    )
    private val EXIT_ORDINAL = Regex("""\b(\d+)(?:st|nd|rd|th)\s+exit\b""", RegexOption.IGNORE_CASE)
    private val EXIT_WORD = Regex(
        """\b(first|second|third|fourth|fifth|sixth|seventh|eighth)\s+exit\b""",
        RegexOption.IGNORE_CASE)
    private val EXIT_PLAIN = Regex("""\bexit\s+(\d+)\b""", RegexOption.IGNORE_CASE)
    private val EXIT_TAIL = Regex("""\bexit\b(.*)$""", RegexOption.IGNORE_CASE)
    private val LEADING_COUNT = Regex("""^\s*\d+(?:st|nd|rd|th)?""")
    private val LEADING_JOIN = Regex(
        """^\s*(?:the\s+)?(?:onto|on|towards|toward|to|for|at|via)\b""", RegexOption.IGNORE_CASE)

    /**
     * Total distance remaining to the destination (the cluster's "km left"
     * field beside the ETA). Maps usually does NOT publish this in the
     * notification — only the distance to the next turn. But some builds put
     * "12.4 km remaining" or "X km to destination" in bigText/subText, so look
     * for those phrases specifically. Returns -1 when genuinely absent.
     */
    private val REMAINING = Regex(
        """(\d+(?:[.,]\d+)?)\s*(km|m)\s*(?:remaining|left|to (?:go|destination|dest))""",
        RegexOption.IGNORE_CASE,
    )
    fun findRemaining(vararg texts: String): Int {
        for (t in texts) {
            if (t.isBlank()) continue
            val m = REMAINING.find(t) ?: continue
            val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
            return if (m.groupValues[2].equals("km", true)) (value * 1000).toInt() else value.toInt()
        }
        return -1
    }

    /**
     * Mappls publishes the trip total as "15.5 km • 27 min • 11:11 pm ETA",
     * with no "remaining" keyword. Recognise a km figure in a string that also
     * carries minutes/ETA - that is the trip distance, not the turn distance.
     */
    private val TRIP_KM = Regex("""(\d+(?:[.,]\d+)?)\s*km\b""", RegexOption.IGNORE_CASE)
    fun findTripDistance(vararg texts: String): Int {
        for (t in texts) {
            if (t.isBlank()) continue
            if (!t.contains("min", true) && !t.contains("eta", true)) continue
            val m = TRIP_KM.find(t) ?: continue
            val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
            return (value * 1000).toInt()
        }
        return -1
    }

    /**
     * Google Maps remaining distance to the destination, from the trip
     * metrics line Maps publishes beside the turn instruction.
     *
     * Measured Google Maps shape (Android 15/16):
     *  title    "550 m"                                (distance to next turn)
     *  text     "Example Road"                         (street)
     *  subText  "6 hr 21 min · 307 km · 4:34 AM ETA"   (duration · REMAINING · ETA)
     * Near the destination the text becomes the metrics line instead:
     *  text     "Drive 1 min (450 m) to Perambra"
     * Newer builds post a clock-only subText ("Arrive 5:58 pm") on the turn
     * notification and carry the trip line on a second (ETA / live-update)
     * notification, so callers pass subText/bigText/text from EVERY Google
     * post - never the title, whose distance is the turn distance.
     */
    private val GOOGLE_REMAINING_PHRASE = Regex(
        """(\d+(?:[.,]\d+)?)\s*(km|mi|m)\s*(?:remaining|left|away|to (?:go|destination|dest))""",
        RegexOption.IGNORE_CASE,
    )
    private val GOOGLE_DURATION = Regex(
        """\d+(?:[.,]\d+)?\s*(?:hr|hrs|hour|hours|min|mins|minute|minutes)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val GOOGLE_DISTANCE = Regex(
        """(\d+(?:[.,]\d+)?)\s*(km|mi|ft|m)(?![A-Za-z])""",
        RegexOption.IGNORE_CASE,
    )
    private val GOOGLE_BARE_DISTANCE = Regex(
        """^\s*(\d+(?:[.,]\d+)?)\s*(km|mi)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    private fun googleToMeters(valueText: String, unit: String): Int {
        val value = valueText.replace(',', '.').toDoubleOrNull() ?: return -1
        return when (unit.lowercase()) {
            "km" -> (value * 1000).toInt()
            "mi" -> (value * 1609.34).toInt()
            "ft" -> (value * 0.3048).toInt()
            else -> value.toInt()
        }
    }

    private fun isGoogleMetricsLine(t: String): Boolean =
        GOOGLE_DURATION.containsMatchIn(t) ||
            CLOCK.containsMatchIn(t) ||
            t.contains("eta", true) ||
            t.contains("arrive", true) ||
            t.contains("arrival", true)

    /**
     * Remaining metres to the destination from Google Maps texts, or -1.
     * Priority: explicit "12.4 km remaining / 8 km away" phrases, then the
     * trip metrics line (duration/clock/ETA context; the km/mi segment is
     * the trip total, a lone metres segment is a sub-1-km remainder), then
     * a bare "12.4 km" (turn distances live in the title, never here).
     * Texts should be ordered subText, bigText, text, then any extras.
     */
    fun findGoogleRemaining(vararg texts: String): Int {
        for (t in texts) {
            if (t.isBlank()) continue
            val m = GOOGLE_REMAINING_PHRASE.find(t) ?: continue
            val meters = googleToMeters(m.groupValues[1], m.groupValues[2])
            if (meters >= 0) return meters
        }
        for (t in texts) {
            if (t.isBlank() || !isGoogleMetricsLine(t)) continue
            val distances = GOOGLE_DISTANCE.findAll(t).toList()
            val trip = distances.firstOrNull {
                val u = it.groupValues[2].lowercase()
                u == "km" || u == "mi"
            } ?: distances.firstOrNull()
            if (trip != null) {
                val meters = googleToMeters(trip.groupValues[1], trip.groupValues[2])
                if (meters >= 0) return meters
            }
        }
        for (t in texts) {
            if (t.isBlank()) continue
            val m = GOOGLE_BARE_DISTANCE.find(t) ?: continue
            val meters = googleToMeters(m.groupValues[1], m.groupValues[2])
            if (meters >= 0) return meters
        }
        return -1
    }

    /**
     * The trip total implied by the last known total and the odometer: while
     * Maps is quiet the remaining distance falls by exactly the kilometres
     * ridden. Returns [anchorMeters] itself when no ride has happened since
     * the anchor, -1 when nothing is anchored.
     */
    fun anchoredRemaining(anchorMeters: Int, anchorOdoKm: Double, odoKm: Double): Int {
        if (anchorMeters < 0) return -1
        if (anchorOdoKm < 0.0 || odoKm <= anchorOdoKm) return anchorMeters
        return (anchorMeters - ((odoKm - anchorOdoKm) * 1000).toInt()).coerceAtLeast(0)
    }

    /**
     * True when [foundMeters] is the NEXT-TURN distance leaking into a
     * remaining-distance source (a title/chip, a RemoteViews text, a per-leg
     * progress bar) while a trip total is already known: the total can never
     * be below the distance to the next turn, and a value that merely repeats
     * it is the turn figure. With nothing anchored yet the value is accepted -
     * a wrong-but-plausible seed is corrected by the next real total, while
     * rejecting it would blank the cluster's "km left".
     */
    fun looksLikeTurnDistance(foundMeters: Int, turnMeters: Int, anchoredMeters: Int): Boolean {
        if (foundMeters < 0 || turnMeters < 0) return false
        if (anchoredMeters < 0) return false
        if (foundMeters < turnMeters) return true
        return foundMeters - turnMeters <= maxOf(100, turnMeters / 20)
    }

    /**
     * Merge a freshly found remaining distance with the odometer anchor and
     * the last held value. Pure logic (unit-tested): a found value wins (the
     * caller re-anchors it at the current odometer) unless it is just the
     * next-turn distance ([turnMeters]) leaking in; between Maps updates
     * the anchor decreases by exactly the kilometres ridden; otherwise the
     * last value is held for [holdMs] so one partial post cannot blank the
     * cluster's "km left".
     */
    fun effectiveRemaining(
        foundMeters: Int,
        anchorMeters: Int,
        anchorOdoKm: Double,
        odoKm: Double,
        lastMeters: Int,
        lastAtMs: Long,
        nowMs: Long,
        holdMs: Long = 60_000L,
        turnMeters: Int = -1,
    ): Int {
        val anchored = anchoredRemaining(anchorMeters, anchorOdoKm, odoKm)
        val found =
            if (looksLikeTurnDistance(foundMeters, turnMeters, anchored)) -1 else foundMeters
        return when {
            found >= 0 -> found
            anchorMeters >= 0 && anchorOdoKm >= 0.0 && odoKm > anchorOdoKm ->
                (anchorMeters - ((odoKm - anchorOdoKm) * 1000).toInt()).coerceAtLeast(0)
            lastMeters >= 0 && nowMs - lastAtMs <= holdMs -> lastMeters
            else -> -1
        }
    }

    /**
     * Remaining metres from a Google Maps Live-Update (ProgressStyle)
     * notification. Measured on device (Maps 26.48, Android 16): with
     * Live Updates on, Maps posts ONLY this template - no custom view,
     * subText is just the arrival clock, and no text field carries the
     * trip distance. The progress extras are the route odometer instead:
     * progressMax is the route length in metres and progress the metres
     * already travelled, so remaining is their difference (this also
     * holds if a build uses max=remaining-metres with progress=0).
     * Guarded against percent-style bars: a max of 100 can never cover a
     * real turn distance, so those never qualify.
     */
    fun progressRemainingMeters(
        template: String,
        progress: Int,
        progressMax: Int,
        turnDistanceMeters: Int,
    ): Int {
        if (!template.contains("ProgressStyle")) return -1
        if (progressMax <= 0 || progress < 0 || progress > progressMax) return -1
        val remaining = progressMax - progress
        if (turnDistanceMeters >= 0 && remaining < turnDistanceMeters) return -1
        return remaining
    }

    /** Compact ETA for app UI: "45 min", "1h", "6h 18m". Mirrors the cluster's hour/minute bytes. */
    fun formatEtaMinutes(minutes: Int): String {
        if (minutes <= 0) return "0 min"
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h <= 0 -> "$m min"
            m == 0 -> "${h}h"
            else -> "${h}h ${m}m"
        }
    }

    /** Spoken ETA for voice replies: "45 minutes", "1 hour", "6 hours 18 minutes". */
    fun formatEtaSpoken(minutes: Int): String {
        if (minutes <= 0) return "0 minutes"
        val h = minutes / 60
        val m = minutes % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts += if (h == 1) "1 hour" else "$h hours"
        if (m > 0 || h <= 0) parts += if (m == 1) "1 minute" else "$m minutes"
        return parts.joinToString(" ")
    }

    /** Extract a distance in metres from any string, or -1. */
    fun findDistance(vararg texts: String): Int {
        for (t in texts) {
            if (t.isBlank()) continue
            val m = DISTANCE.find(t) ?: continue
            val value = m.groupValues[1].replace('/', '.').replace(',', '.').toDoubleOrNull()
                ?: continue
            return when (m.groupValues[2].lowercase()) {
                "km" -> (value * 1000).toInt()
                "mi" -> (value * 1609).toInt()
                "ft" -> (value * 0.3048).toInt()
                else -> value.toInt()
            }
        }
        return -1
    }

    /**
     * Roundabout exit number from any instruction text, or -1.
     * "take the 2nd exit" / "take the second exit" are roundabout wording
     * wherever they appear; a bare "exit 2" only counts when the same text
     * says roundabout (a highway interchange is not a roundabout).
     */
    fun roundaboutExit(vararg texts: String): Int {
        for (t in texts) {
            if (t.isBlank()) continue
            EXIT_ORDINAL.find(t)?.groupValues?.get(1)?.toIntOrNull()
                ?.let { if (it in 1..12) return it }
            EXIT_WORD.find(t)?.groupValues?.get(1)?.lowercase()
                ?.let { EXIT_WORDS[it] }?.let { return it }
        }
        // "Take exit 2" can land in a different notification field from
        // "Roundabout"; accept a plain exit number when ANY field says
        // roundabout, while still ignoring highway interchange exits.
        if (texts.any { it.contains("roundabout", true) }) {
            for (t in texts) {
                EXIT_PLAIN.find(t)?.groupValues?.get(1)?.toIntOrNull()
                    ?.let { if (it in 1..12) return it }
            }
        }
        return -1
    }

    /**
     * Road name that follows the exit phrase ("...take the 2nd exit onto
     * MG Road" -> "MG Road"). Empty when no field names a road.
     */
    private fun roadAfterExit(vararg texts: String): String {
        for (t in texts) {
            val tail = EXIT_TAIL.find(t)?.groupValues?.get(1) ?: continue
            val road = tail
                .replace(LEADING_COUNT, "")
                .replace(LEADING_JOIN, "")
                .replace(ARRIVAL_TEXT, "")
                .replace(CLOCK, "")
                .replace(DISTANCE, "")
                .substringBefore(',')
                .trim(' ', '-', '.', '·', '•', ':')
            if (road.length >= 2) return road
        }
        return ""
    }

    fun parse(title: String, text: String, bigText: String, subText: String): ParsedNav {
        val all = listOf(title, text, bigText, subText).joinToString(" ")

        val distance = DISTANCE.find(all)?.let { m ->
            val value = m.groupValues[1].replace('/', '.').replace(',', '.').toDoubleOrNull() ?: -1.0
            when (m.groupValues[2].lowercase()) {
                "km" -> (value * 1000).toInt()
                "mi" -> (value * 1609).toInt()
                "ft" -> (value * 0.3048).toInt()
                else -> value.toInt()
            }
        } ?: -1

        var eta = ETA.findAll(all).mapNotNull { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            when (m.groupValues[0].substringAfter(m.groupValues[1]).trim().lowercase()) {
                "hr", "hrs", "hour", "hours" -> n * 60
                else -> n
            }
        }.sum()
        if (eta == 0) {
            val c = CLOCK.find(all)
            if (c != null) {
                var hour = c.groupValues[1].toIntOrNull() ?: 0
                val minute = c.groupValues[2].toIntOrNull() ?: 0
                val mer = c.groupValues[3]
                if (mer.equals("p", true) && hour < 12) hour += 12
                if (mer.equals("a", true) && hour == 12) hour = 0
                val now = java.util.Calendar.getInstance()
                val nowMin = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
                var delta = hour * 60 + minute - nowMin
                if (delta < 0) delta += 24 * 60
                eta = delta
            }
        }

        // Resolve the arrow from the full instruction text using the official
        // TVS pictogram table — not hand-picked IDs that render the wrong arrow.
        // Resolve arrow from the TITLE first (it holds the real maneuver like
        // "Head east on"). A bigText may mention "roundabout" in passing and
        // wrongly win if we search all fields at once.
        // Google Maps 2026 title format: "120 m · Turn right after Sri Devi ..."
        // Strip the leading "<distance> · " so the maneuver text is clean.
        val LEADING_DISTANCE = Regex(
            """^\s*\d+(?:[.,]\d+)?\s*(?:km|mi|ft|m)\s*[·•|\-\u2013\u2014:]\s*""",
            RegexOption.IGNORE_CASE)
        val maneuverSource = title.replace(LEADING_DISTANCE, "").trim()
        // Roundabouts: "At the roundabout, take the 2nd exit onto MG Road"
        // truncated to 17 bytes is "At the roundabo" - the exit number never
        // reaches the rider. Restructure the line to lead with the exit so
        // the first window already says which exit to take.
        val exit = roundaboutExit(maneuverSource, title, text, bigText, subText)
        val pictogram = if (exit > 0) Pictograms.roundaboutForExit(exit)
            else Pictograms.fromText(maneuverSource)
                ?: Pictograms.fromText(title)
                ?: Pictograms.fromText(all)
                ?: NavInstruction.STRAIGHT

        val street = listOf(text, bigText, subText, title)
            .map {
                it.replace(ARRIVAL_TEXT, "")
                    .replace(CLOCK, "")
                    .replace(DISTANCE, "")
                    .trim(' ', '-', ',', '.')
            }
            .firstOrNull { it.length > 2 && !it.matches(ETA) && CLOCK.find(it) == null } ?: ""

        val maneuver = if (exit > 0) {
            val road = roadAfterExit(maneuverSource, title, text, bigText, subText)
                .ifBlank { street }
                .takeIf {
                    it.isNotBlank() && !it.contains("exit", true) &&
                        !it.contains("roundabout", true)
                }
                .orEmpty()
            "EXIT $exit" + if (road.isNotBlank()) " - $road" else ""
        } else {
            maneuverSource.ifBlank {
                listOf(text, bigText, subText).firstOrNull { it.isNotBlank() }.orEmpty()
            }
        }.take(120)

        val speedLimit = SPEED_LIMIT.find(
            listOf(title, text, bigText, subText).joinToString(" "),
        )?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 10..150 }

        return ParsedNav(maneuver, street, distance, eta, pictogram, speedLimit)
    }

    private val SPEED_LIMIT = Regex(
        """speed\s*limit\s*(?:of\s*)?(\d{2,3})\s*(?:km/h|kmph|km|mph)?""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Short cluster lines for road advisories Google Maps publishes in the
     * notification (speed limit, speed breaker, congestion, incidents). All
     * detected lines are returned so the dash can rotate them, capped at 17
     * ASCII characters each.
     */
    fun incidentLines(vararg texts: String): List<String> {
        val all = texts.filter { it.isNotBlank() }.joinToString(" ")
        val out = mutableListOf<String>()
        SPEED_LIMIT.find(all)?.groupValues?.get(1)?.let { out += "SPEED LIMIT $it" }
        if (listOf("speed breaker", "speed bump", "speed hump").any { all.contains(it, true) }) {
            out += "SPEED BREAKER"
        }
        if (listOf("heavy congestion", "heavy traffic", "severe traffic",
                "traffic jam", "slowdown", "congestion").any { all.contains(it, true) }
        ) {
            out += "HEAVY CONGESTION"
        }
        when {
            listOf("accident", "collision", "crash").any { all.contains(it, true) } ->
                out += "ACCIDENT AHEAD"
            listOf("road closure", "road closed").any { all.contains(it, true) } ->
                out += "ROAD CLOSED"
            listOf("construction", "road work", "diversion").any { all.contains(it, true) } ->
                out += "ROAD WORK"
            all.contains("hazard", true) -> out += "HAZARD AHEAD"
        }
        return out.distinct().map { it.take(NavScroll.WIDTH) }.take(3)
    }

    private fun String.matches(regex: Regex) = regex.matches(this)
}
