package com.lightos.iv.data

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class SafeStoreTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val slots = listOf(HomeSlot.App("Notes", "md.obsidian"), HomeSlot.Tool(ToolId.Focus))

    @Test fun readsWhatWasSaved() {
        val read = json.decodeEach(HomeSlot.serializer(), json.encodeToString(ListSerializer(HomeSlot.serializer()), slots))
        assertEquals(slots, read.items)
        assertTrue(read.complete)
    }

    @Test fun wordsKeepTheirProfileAndOldOnesStillRead() {
        val word = HomeSlot.App("Mail", "gm", "Main", userSerial = 0)
        val saved = json.encodeToString(HomeSlot.serializer(), word)
        assertEquals(word, json.decodeFromString(HomeSlot.serializer(), saved))
        val old = """[{"type":"app","label":"Mail","packageName":"gm","className":"Main"}]"""
        assertEquals(listOf(word.copy(userSerial = null)), json.decodeEach(HomeSlot.serializer(), old).items)
    }

    @Test fun draftsKnowWhenTheyHoldSomethingUnsaved() {
        assertFalse(NoteDraft().changed)
        assertFalse(NoteDraft(" \n").changed)
        assertTrue(NoteDraft("Milk").changed)
        assertFalse(NoteDraft("Milk", 1, "Milk").changed)
        assertTrue(NoteDraft("Milk and eggs", 1, "Milk").changed)
        assertTrue(NoteDraft("", 1, "Milk").changed)
        val draft = NoteDraft("Milk and eggs", 1, "Milk")
        val saved = json.encodeToString(NoteDraft.serializer(), draft)
        assertEquals(draft, json.decodeFromString(NoteDraft.serializer(), saved))
    }

    @Test fun aRemovedToolLeavesTheOtherWords() {
        val saved = json.encodeToString(ListSerializer(HomeSlot.serializer()), slots).replace("\"Focus\"", "\"Gone\"")
        val read = json.decodeEach(HomeSlot.serializer(), saved)
        assertEquals(slots.take(1), read.items)
        assertFalse(read.complete)
    }

    @Test fun damagedListsAreNeverComplete() {
        listOf("", "{}", "[{\"id\":1,").forEach { raw ->
            val read = json.decodeEach(Note.serializer(), raw)
            assertTrue(read.items.isEmpty())
            assertFalse(read.complete)
        }
        assertTrue(json.decodeEach(Note.serializer(), "[]").complete)
    }

    @Test fun exportKeepsEveryNoteWhole() {
        val notes = listOf(Note(2, "Ideas", "One\n\nTwo", 0), Note(1, "Buy milk", "Buy milk and eggs", 0))
        assertEquals(
            "# Notes\n" +
                "\n## 1970-01-01 00:00\n\n**Ideas**\n\nOne\n\nTwo\n" +
                "\n## 1970-01-01 00:00\n\nBuy milk and eggs\n",
            NotesExport.markdown(notes, emptyList(), ZoneOffset.UTC),
        )
    }

    @Test fun exportIncludesWhatCouldNotBeRead() {
        val text = NotesExport.markdown(emptyList(), listOf("a ``` b"), ZoneOffset.UTC)
        assertTrue(text.endsWith("\n````\na ``` b\n````\n"))
    }
}
