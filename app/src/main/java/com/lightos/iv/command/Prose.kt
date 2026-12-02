package com.lightos.iv.command

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * The assistant's words as plain prose. Models sometimes write Markdown anyway: list marks
 * become "•", headings lose their #, and **bold** shows as bold without its asterisks.
 */
object Prose {
    private val BULLET = Regex("""^\s*[-*+]\s+""")
    private val NUMBERED = Regex("""^\s*(\d+)[.)]\s+""")
    private val HEADING = Regex("""^\s{0,3}#{1,6}\s+""")
    private val STRONG = Regex("""\*\*(.+?)\*\*|__(.+?)__""")

    fun of(text: String, bold: FontWeight = FontWeight.SemiBold): AnnotatedString = buildAnnotatedString {
        text.trim().lines().forEachIndexed { i, raw ->
            if (i > 0) append('\n')
            val line = when {
                HEADING.containsMatchIn(raw) -> raw.replace(HEADING, "")
                BULLET.containsMatchIn(raw) -> raw.replace(BULLET, "• ")
                NUMBERED.containsMatchIn(raw) -> raw.replace(NUMBERED) { "${it.groupValues[1]}. " }
                else -> raw
            }
            var at = 0
            STRONG.findAll(line).forEach { m ->
                append(line.substring(at, m.range.first))
                withStyle(SpanStyle(fontWeight = bold)) { append(m.groupValues[1].ifEmpty { m.groupValues[2] }) }
                at = m.range.last + 1
            }
            append(line.substring(at))
        }
    }
}
