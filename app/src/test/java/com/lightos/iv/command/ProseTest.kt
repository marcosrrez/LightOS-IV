package com.lightos.iv.command

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class ProseTest {
    @Test fun markdownBecomesPlainWords() {
        val shown = Prose.of(
            "Here’s what I can do:\n\n- **Apps:** open any app.\n* **Focus:** start a timer.\n## Later\n1) Plan ahead",
        )
        assertEquals("Here’s what I can do:\n\n• Apps: open any app.\n• Focus: start a timer.\nLater\n1. Plan ahead", shown.text)
        val bold = shown.spanStyles.filter { it.item.fontWeight == FontWeight.SemiBold }
            .map { shown.text.substring(it.start, it.end) }
        assertEquals(listOf("Apps:", "Focus:"), bold)
    }

    @Test fun plainWordsStayAsTheyAre() {
        assertEquals("Hello! What can I do for you?", Prose.of("Hello! What can I do for you?").text)
        assertEquals("2 * 3 is 6", Prose.of("2 * 3 is 6").text)
        assertEquals("A - B", Prose.of("A - B").text)
    }
}
