package com.jupiterconnect.voice

/**
 * Distinguish an explicit rider voice command from phone/Assistant status
 * announcements picked up by the background mic ("Automatically Do Not
 * Disturb is enabled", "Auto SMS reply is disabled" after a call or
 * notification). Those statements must never toggle a setting or post a
 * status card on the cluster.
 */
object VoiceCommandMatching {

    private val STATUS_STATEMENT = Regex(
        """\b(is|are|was|were|has been|have been)\s+(?:enabled|disabled|turned\s+on|turned\s+off|active|inactive)\b|""" +
            """\b(?:automatically|auto[- ]enabled|system|phone)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val DND_COMMAND = listOf(
        Regex("""\b(?:turn|switch|set|put)\s+(?:on|off|enable|disable)\s+(?:the\s+)?(?:do\s+not\s+disturb|dnd)\b""",
            RegexOption.IGNORE_CASE),
        Regex("""\b(?:enable|disable|activate|deactivate)\s+(?:the\s+)?(?:do\s+not\s+disturb|dnd)\b""",
            RegexOption.IGNORE_CASE),
        Regex("""\b(?:do\s+not\s+disturb|dnd)\s+(?:on|off)\b""", RegexOption.IGNORE_CASE),
    )

    private val AUTO_SMS_COMMAND = listOf(
        Regex("""\b(?:turn|switch|set|put)\s+(?:on|off|enable|disable)\s+(?:the\s+)?(?:auto\s*(?:sms|reply|text)|automatic\s+sms)\b""",
            RegexOption.IGNORE_CASE),
        Regex("""\b(?:enable|disable|activate|deactivate)\s+(?:the\s+)?(?:auto\s*(?:sms|reply|text)|automatic\s+sms)\b""",
            RegexOption.IGNORE_CASE),
        Regex("""\b(?:auto\s*(?:sms|reply)|automatic\s+sms\s+reply)\s+(?:on|off)\b""",
            RegexOption.IGNORE_CASE),
    )

    fun isDndCommand(spoken: String): Boolean =
        !STATUS_STATEMENT.containsMatchIn(spoken) && DND_COMMAND.any { it.containsMatchIn(spoken) }

    fun isAutoSmsCommand(spoken: String): Boolean =
        !STATUS_STATEMENT.containsMatchIn(spoken) && AUTO_SMS_COMMAND.any { it.containsMatchIn(spoken) }
}
