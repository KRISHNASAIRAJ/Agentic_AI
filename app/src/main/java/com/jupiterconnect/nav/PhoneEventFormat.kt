package com.jupiterconnect.nav

/**
 * The cluster's text row holds only 17 ASCII bytes, so caller/message text has
 * to be compressed before it goes over BLE. These helpers are deliberately
 * pure so the exact on-screen strings can be unit tested.
 *
 * NOTE: this is a deliberate local deviation from TVS Connect 8.14.3, which
 * maps emoji to `@` and every other non-alphanumeric character to `X`. Folding
 * punctuation to a space keeps names readable ("Mom Hello" instead of
 * "MomXHello") but is not stock behaviour. Documented in docs/RE_TVS_CONNECT.md.
 */
internal object PhoneEventFormat {
    private const val MAX = 17

    /**
     * Caller for the cluster's own 0x43 incoming-call card. The dash renders
     * the "Incoming call" label itself, so only the saved name (or the number)
     * goes on the wire — no "CALL" prefix stealing row width.
     */
    fun call(name: String): String {
        val cleaned = clean(name).ifBlank { return "" }
        val who = if (cleaned.count { it.isDigit() } >= 7)
            cleaned.filter { it != ' ' } else cleaned
        return who.take(MAX)
    }

    /** "Sender: message" in full — the transport pages it across the hold window. */
    fun message(sender: String, body: String): String {
        val cleanedWho = clean(sender)
        // A sender that is just the app's own label ("WhatsApp") is not a
        // sender: showing it wastes the 17-char row ("WhatsApp <text>").
        // WhatsApp-ness still shows via the 0x9C social counters; the
        // message card itself has no app-icon field (fixed envelope).
        val who = if (cleanedWho.equals("WhatsApp", ignoreCase = true)) "" else cleanedWho
        val text = clean(body).ifBlank { return "" }
        return if (who.isBlank()) text else "$who $text"
    }

    /**
     * Split a long message into frames the 17-byte cluster text card can show.
     * No page cap: every character of the notification reaches the cluster.
     */
    fun pages(text: String): List<String> {
        if (text.length <= MAX) return listOf(text)
        return text.chunked(MAX)
    }

    /**
     * Android 15+ replaces the body of a notification it considers sensitive
     * with a localised placeholder before any third-party listener sees it.
     * Detect it so the dash shows a useful hint instead of that raw text.
     */
    fun isRedactedBody(body: String): Boolean {
        val b = body.trim().lowercase()
        if (b.isBlank()) return false
        return b.contains("sensitive notification content hidden") ||
            b.contains("sensitive content hidden") ||
            (b.contains("sensitive") && b.contains("hidden"))
    }

    /** Drop punctuation (the protocol sanitizer maps it to X) and collapse spaces. */
    private fun clean(value: String): String =
        value.map { if (it.isLetterOrDigit() || it == ' ') it else ' ' }
            .joinToString("")
            .replace(Regex(" +"), " ")
            .trim()
}
