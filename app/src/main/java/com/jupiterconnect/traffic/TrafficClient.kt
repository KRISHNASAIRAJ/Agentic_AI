package com.jupiterconnect.traffic

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/** Free, keyless data sources. No TVS account and no TVS cloud endpoints. */
object TrafficClient {

    data class Weather(val code: Int, val tempC: Int, val desc: String, val aqi: Int, val rainPct: Int)
    data class Cricket(
        val team1: String, val team2: String,
        val runs1: Int, val wickets1: Int, val overs1: Int,
        val runs2: Int, val wickets2: Int, val overs2: Int,
        val state: Int, val live: Boolean = true,
        val match: String = "",
    )
    data class Market(val nifty: Double, val niftyPct: Double, val sensex: Double, val sensexPct: Double)
    data class News(val headline: String)
    internal data class CricketCandidate(
        val leagueId: String,
        val eventId: String,
        val name: String,
        val shortName: String,
    )

    private const val ESPN = "https://site.api.espn.com"
    // League 1000 was retired by ESPN (404), which is why no score ever arrived.
    // The regional scoreboard header lists every league currently in action,
    // including India tours, India A, women's and U19 series.
    private const val CRICKET_HEADER =
        "$ESPN/apis/personalized/v2/scoreboard/header?region=in&sport=cricket&tz=Asia%2FCalcutta"

    private fun get(url: String): String? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "JupiterConnect/1.1")
        conn.setRequestProperty("Accept", "application/json,text/xml;q=0.9,*/*;q=0.8")
        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        conn.disconnect()
        body
    }.getOrNull()

    /**
     * Proper locality name for coordinates from OpenStreetMap reverse
     * geocoding (keyless). Used when Android's Geocoder returns nothing or
     * only a Maps plus code, so the dash shows a real place instead of the
     * hardcoded fallback city.
     */
    fun reversePlace(lat: Double, lon: Double): String? {
        val body = get(
            "https://nominatim.openstreetmap.org/reverse?format=jsonv2" +
                "&lat=$lat&lon=$lon&zoom=14&addressdetails=1"
        ) ?: return null
        val addr = runCatching { JSONObject(body).getJSONObject("address") }.getOrNull()
            ?: return null
        val keys = listOf(
            "suburb", "neighbourhood", "quarter", "city_district", "district",
            "city", "town", "village", "hamlet", "state_district", "state",
        )
        return keys.firstNotNullOfOrNull { key ->
            addr.optString(key, "").trim().takeIf { it.isNotBlank() }
        }
    }

    /** Open-Meteo current weather + US AQI, both keyless. */
    fun weather(lat: Double, lon: Double): Weather? {
        val w = get(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code&timezone=Asia%2FKolkata"
        ) ?: return null
        val aqiJson = get(
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon" +
                "&current=us_aqi&timezone=Asia%2FKolkata"
        )
        val current = runCatching { JSONObject(w).getJSONObject("current") }.getOrNull() ?: return null
        val code = current.optInt("weather_code", 0)
        val temp = current.optDouble("temperature_2m", 0.0).toInt()
        val aqi = runCatching {
            JSONObject(aqiJson ?: "{}").getJSONObject("current").optInt("us_aqi", 0)
        }.getOrDefault(0)
        return Weather(code, temp, describe(code), aqi, 0)
    }

    private fun describe(code: Int) = when (code) {
        0 -> "CLEAR"; 1, 2 -> "PARTLY CLOUDY"; 3 -> "OVERCAST"
        45, 48 -> "FOG"; in 51..57 -> "DRIZZLE"; in 61..67 -> "RAIN"
        in 71..77, 85, 86 -> "SNOW"; in 80..82 -> "SHOWERS"
        95, 96, 99 -> "THUNDER"; else -> "CLEAR"
    }

    private data class Innings(val team: String, val runs: Int, val wickets: Int, val overs: Int)

    /**
     * Live India matches from the regional header. The header carries the
     * league id and event id; scores live on that league's scoreboard. Names
     * like "India A Women v England A Women" match plain "India", so all
     * senior, A, women's and U19 sides are covered without a team whitelist.
     */
    internal fun cricketCandidatesDetailed(headerJson: String): List<CricketCandidate> {
        val sports = runCatching { JSONObject(headerJson).getJSONArray("sports") }.getOrNull()
            ?: return emptyList()
        val found = mutableListOf<CricketCandidate>()
        for (s in 0 until sports.length()) {
            val leagues = sports.optJSONObject(s)?.optJSONArray("leagues") ?: continue
            for (l in 0 until leagues.length()) {
                val league = leagues.optJSONObject(l) ?: continue
                val leagueId = league.optString("id")
                val events = league.optJSONArray("events") ?: continue
                for (e in 0 until events.length()) {
                    val event = events.optJSONObject(e) ?: continue
                    val name = event.optString("name")
                    val shortName = event.optString("shortName")
                    val combined = "$name $shortName"
                    if (!combined.contains("India", true)) continue
                    if (!event.optString("status").equals("in", true)) continue
                    val eventId = event.optString("id")
                    if (leagueId.isNotBlank() && eventId.isNotBlank()) {
                        found += CricketCandidate(leagueId, eventId, name, shortName)
                    }
                }
            }
        }
        return found.take(8)
    }

    internal fun cricketCandidates(headerJson: String): List<Pair<String, String>> =
        cricketCandidatesDetailed(headerJson).map { it.leagueId to it.eventId }

    /** Pull one side's current innings. Older APIs only exposed a `score` string. */
    private fun inningsOf(competitor: JSONObject): Innings {
        val team = runCatching { competitor.getJSONObject("team") }.getOrDefault(JSONObject())
        val names = team.optString("displayName") + " " + team.optString("name") +
            " " + team.optString("location") + " " + team.optString("abbreviation")
        val code = if (names.contains("India", true)) "IND"
            else team.optString("abbreviation").ifBlank {
                team.optString("shortDisplayName").ifBlank { team.optString("displayName") }
                    .trim().take(3).uppercase().ifBlank { "UNK" }
            }
        val lines = competitor.optJSONArray("linescores")
        var current: JSONObject? = null
        if (lines != null) {
            for (i in 0 until lines.length()) {
                val inning = lines.optJSONObject(i) ?: continue
                if (inning.optInt("isCurrent", 0) == 1) { current = inning; break }
            }
            if (current == null) {
                for (i in lines.length() - 1 downTo 0) {
                    val inning = lines.optJSONObject(i) ?: continue
                    if (inning.optInt("runs", -1) >= 0) { current = inning; break }
                }
            }
        }
        val runs = current?.optInt("runs", 0) ?: runCatching {
            competitor.optString("score").substringBefore("/").trim().toIntOrNull() ?: 0
        }.getOrDefault(0)
        return Innings(
            code,
            runs,
            current?.optInt("wickets", 0) ?: 0,
            (current?.optDouble("overs", 0.0) ?: 0.0).toInt(),
        )
    }

    /** Parse a league scoreboard down to the requested match. Pure for tests. */
    internal fun cricketFromScoreboard(
        json: String,
        eventId: String,
        headerName: String = "",
    ): Cricket? {
        val events = runCatching { JSONObject(json).getJSONArray("events") }.getOrNull()
            ?: return null
        val event = (0 until events.length()).mapNotNull { events.optJSONObject(it) }
            .firstOrNull { it.optString("id") == eventId } ?: return null
        val comp = runCatching {
            event.getJSONArray("competitions").getJSONObject(0)
        }.getOrNull() ?: return null
        val competitors = comp.optJSONArray("competitors") ?: return null
        if (competitors.length() < 2) return null
        val a = inningsOf(competitors.getJSONObject(0))
        val b = inningsOf(competitors.getJSONObject(1))
        val label = headerName.trim().ifBlank {
            event.optString("shortName").ifBlank { event.optString("name") }
        }
        return Cricket(a.team, b.team, a.runs, a.wickets, a.overs,
            b.runs, b.wickets, b.overs, 0, match = label)
    }

    /**
     * Current live score of any match involving an India side. Returns null
     * when no India match is in progress, so the cluster screen stays alone.
     */
    fun cricket(): Cricket? {
        val header = get(CRICKET_HEADER) ?: return null
        val candidates = cricketCandidatesDetailed(header)
        val matches = candidates.mapNotNull { candidate ->
            val board = get("$ESPN/apis/site/v2/sports/cricket/${candidate.leagueId}/scoreboard")
                ?: return@mapNotNull null
            runCatching {
                cricketFromScoreboard(
                    board, candidate.eventId,
                    headerName = candidate.shortName.ifBlank { candidate.name },
                )
            }.getOrNull()
        }
        return CricketSelection.pick(matches)
    }

    /** Yahoo Finance keyless chart endpoint for Nifty 50 and BSE Sensex. */
    fun market(): Market? {
        fun quote(symbol: String): Pair<Double, Double>? {
            val body = get(
                "https://query1.finance.yahoo.com/v8/finance/chart/$symbol?interval=1d&range=1d"
            ) ?: return null
            val meta = runCatching {
                JSONObject(body).getJSONArray("chart").getJSONObject(0).getJSONObject("meta")
            }.getOrNull() ?: return null
            val price = meta.optDouble("regularMarketPrice", Double.NaN)
            val prev = meta.optDouble("previousClose", Double.NaN)
            if (price.isNaN() || prev <= 0.0) return null
            return price to ((price - prev) / prev) * 100.0
        }
        val nifty = quote("%5ENSEI") ?: return null  // ^NSEI
        val sensex = quote("%5EBSESN") ?: return null // ^BSESN
        return Market(nifty.first, nifty.second, sensex.first, sensex.second)
    }

    /**
     * Stock-market-only headlines via Google News RSS search. Keyless, no API
     * key, India/English, last 24 hours. Covers Nifty, Sensex and Indian equities.
     */
    fun news(): News? {
        val query = "Nifty OR Sensex OR stock market India OR BSE when:1d"
        val xml = get(
            "https://news.google.com/rss/search?q=${java.net.URLEncoder.encode(query, "UTF-8")}" +
                "&hl=en-IN&gl=IN&ceid=IN:en"
        ) ?: return null
        val matcher = Regex("<item>.*?<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
            .find(xml) ?: return null
        val title = matcher.groupValues[1]
            .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&lt;", "<").replace("&gt;", ">")
            .trim()
        return if (title.isEmpty()) null else News(title)
    }

    /**
     * First bill due today/tomorrow (or overdue and unpaid this month) as a
     * cluster line, or null. Rows are (name, due_date yyyy-MM-dd,
     * last_paid_month yyyy-MM) ordered by due date; a bill counts as paid
     * for the month once last_paid_month reaches the current month —
     * mirroring Meridian's own due logic.
     */
    fun billDueLine(
        rows: List<Triple<String, String, String>>,
        today: LocalDate,
    ): String? {
        val currentMonth = "%04d-%02d".format(today.year, today.monthValue)
        val due = rows.firstOrNull { (_, dueDate, lastPaid) ->
            val d = runCatching { LocalDate.parse(dueDate) }.getOrNull()
                ?: return@firstOrNull false
            lastPaid < currentMonth && !d.isAfter(today.plusDays(1))
        } ?: return null
        return "BILL DUE ${due.first.uppercase().take(24)}"
    }
}
