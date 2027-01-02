package com.jupiterconnect.nav

/**
 * Splits long navigation text into non-empty, word-aware cluster pages.
 *
 * The cluster's text frame holds 17 ASCII characters. Unlike the old marquee,
 * pages are complete words where possible and are swapped directly; the dash
 * already accepts one non-empty instruction replacing another (roundabout
 * exit/name alternation proves this).
 */
object TextPager {
    const val DEFAULT_WIDTH = 17

    fun pages(text: String, width: Int = DEFAULT_WIDTH): List<String> {
        val maxWidth = width.coerceAtLeast(8)
        val normalized = text.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return emptyList()

        val result = ArrayList<String>()
        var line = StringBuilder()

        fun flush() {
            if (line.isNotEmpty()) {
                result += line.toString()
                line = StringBuilder()
            }
        }

        for (rawWord in normalized.split(' ')) {
            if (rawWord.isEmpty()) continue
            val word = rawWord.trim()
            if (word.isEmpty()) continue

            if (word.length > maxWidth) {
                // A very long street/place name must be hard-split, but only
                // after flushing the words already packed on this page.
                flush()
                var index = 0
                while (index < word.length) {
                    val end = minOf(index + maxWidth, word.length)
                    result += word.substring(index, end)
                    index = end
                }
                continue
            }

            if (line.isEmpty()) {
                line.append(word)
            } else if (line.length + 1 + word.length <= maxWidth) {
                line.append(' ').append(word)
            } else {
                flush()
                line.append(word)
            }
        }
        flush()
        return result.filter { it.isNotBlank() }
    }

    /** Page to show at [elapsedMs], flipping every [pageDurationMs]. */
    fun pageAt(pages: List<String>, elapsedMs: Long, pageDurationMs: Long = 2_500L): String? {
        if (pages.isEmpty()) return null
        val duration = pageDurationMs.coerceAtLeast(500L)
        val index = ((elapsedMs.coerceAtLeast(0L) / duration) % pages.size).toInt()
        return pages[index]
    }
}
