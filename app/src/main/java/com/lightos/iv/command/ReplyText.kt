package com.lightos.iv.command

import com.lightos.iv.inbox.People
import com.lightos.iv.inbox.People.only
import com.lightos.iv.inbox.Waiting

/**
 * "tell chrissy yes, and oat milk?": a reply to someone who wrote and is waiting, worked out
 * on the phone as it's typed. Only a person the owner can answer from here counts, and only
 * when it's clear who.
 */
object ReplyText {
    private val VERB = Regex(
        "^(?:please\\s+)?(?:reply\\s+to|reply|respond\\s+to|answer|tell|text|message|write\\s+back\\s+to|write\\s+to|" +
            "dile\\s+a|responde\\s+a|contesta\\s+a|escr[ií]bele\\s+a)\\s+(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val LEAD = Regex("^(?:[:,\\-–]\\s*|that\\s+|que\\s+)", RegexOption.IGNORE_CASE)
    private const val MOST_WORDS = 4

    fun parse(raw: String, waiting: List<Waiting>): Suggestion.Reply? {
        val open = waiting.filter { it.fromPerson && it.canReply }
        if (open.isEmpty()) return null
        val rest = VERB.matchEntire(raw.trim())?.groupValues?.get(1) ?: return null
        val words = rest.split(Regex("\\s+"))
        val same = { a: Waiting, b: Waiting -> a.packageName == b.packageName && a.replyTo == b.replyTo }
        // The longest name first: "chrissy mi amor yes" is Chrissy Mi Amor, saying yes.
        for (n in minOf(MOST_WORDS, words.size - 1) downTo 1) {
            val name = words.take(n).joinToString(" ").trimEnd(',', ':')
            var found = People.pick(name, open, { it.replyTo }, same)
            if (found == People.Pick.None) found = People.pick(name, open, { it.person.orEmpty() }, same)
            if (found is People.Pick.Several) return null
            val w = found.only() ?: continue
            val text = words.drop(n).joinToString(" ").replace(LEAD, "").trim()
            if (text.isEmpty()) return null
            return Suggestion.Reply(w.key, w.replyTo, w.app, text)
        }
        return null
    }
}
