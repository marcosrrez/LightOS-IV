package com.lightos.iv.command

import java.text.Normalizer

/** What the command line shows faintly after the owner's own text. Pure, so it's testable. */
object Completion {

    /** The rest of the best match's name, or a sum's result. Empty when there's nothing to add. */
    fun of(input: String, best: Suggestion?): String = when (best) {
        is Suggestion.OpenApp, is Suggestion.OpenTool, is Suggestion.OpenPage -> rest(input, best.title)
        is Suggestion.Calculate -> if (input.endsWith(' ')) best.title else " ${best.title}"
        else -> ""
    }

    /**
     * Whether tapping the word in the field opens [best]: only when the whole name is there
     * to see, typed or completed. Otherwise a tap moves the cursor as usual.
     */
    fun opens(input: String, best: Suggestion?): Boolean = when (best) {
        is Suggestion.OpenApp, is Suggestion.OpenTool, is Suggestion.OpenPage ->
            input.isNotBlank() && (rest(input, best.title).isNotEmpty() || plain(input.trim()) == plain(best.title))
        else -> false
    }

    private fun rest(input: String, name: String): String =
        if (input.isNotBlank() && input.length < name.length && plain(name.take(input.length)) == plain(input)) {
            name.drop(input.length)
        } else ""

    /** Case and accents don't matter, as in [AppSearch]; spaces and punctuation do. */
    private fun plain(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

    /** At most [limit] rows, always keeping the last one: ask, or search the web. */
    fun <T> rows(all: List<T>, limit: Int): List<T> =
        if (all.size <= limit) all else all.take(limit - 1) + all.last()

    private val MARKS = Regex("\\p{Mn}+")
}
