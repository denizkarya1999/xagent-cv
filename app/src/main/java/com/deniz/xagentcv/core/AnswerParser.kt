package com.deniz.xagentcv.core

/**
 * Finds the action in a VLM answer: the FIRST defined action name that appears as a whole word,
 * ignoring case. "TURN_LEFT." and "turn_left" match TURN_LEFT; "STOPPED" does not match STOP, and
 * "MOVE_FORWARD_FAST" does not match MOVE_FORWARD.
 *
 * Small models sometimes write a space or a hyphen instead of the underscore ("turn left"), so each
 * underscore in a name also accepts one space or hyphen.
 *
 * When the answer is empty or names no allowed action there is no action: the caller reports the
 * standard error ([ActionRules.ERROR]).
 */
object AnswerParser {
    enum class Outcome { MATCHED, EMPTY_ANSWER, NO_ACTION_FOUND }

    /** [action] is null unless [outcome] is [Outcome.MATCHED]. */
    data class Parsed(val action: String?, val outcome: Outcome) {
        val failed: Boolean get() = outcome != Outcome.MATCHED
    }

    fun parse(answer: String, actionNames: List<String>): Parsed {
        if (answer.isBlank()) return Parsed(null, Outcome.EMPTY_ANSWER)
        var bestName: String? = null
        var bestStart = Int.MAX_VALUE
        for (name in actionNames) {
            if (name.isEmpty()) continue
            val start = firstWholeWord(answer, name)
            // Earlier position wins. On a tie the longer name wins.
            if (start >= 0 && (start < bestStart || (start == bestStart && name.length > (bestName?.length ?: 0)))) {
                bestStart = start
                bestName = name
            }
        }
        return if (bestName != null) Parsed(bestName, Outcome.MATCHED) else Parsed(null, Outcome.NO_ACTION_FOUND)
    }

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    private fun matchesAt(text: String, start: Int, name: String): Boolean {
        if (start + name.length > text.length) return false
        for (i in name.indices) {
            val expected = name[i]
            val actual = text[start + i]
            val same = if (expected == '_') {
                actual == '_' || actual == ' ' || actual == '-'
            } else {
                expected.equals(actual, ignoreCase = true)
            }
            if (!same) return false
        }
        return true
    }

    /** Index of the first whole-word occurrence of [name] in [text], or -1. */
    fun firstWholeWord(text: String, name: String): Int {
        var i = 0
        while (i + name.length <= text.length) {
            if (matchesAt(text, i, name)) {
                val before = if (i > 0) text[i - 1] else ' '
                val afterIndex = i + name.length
                val after = if (afterIndex < text.length) text[afterIndex] else ' '
                if (!isWordChar(before) && !isWordChar(after)) return i
            }
            i++
        }
        return -1
    }
}
