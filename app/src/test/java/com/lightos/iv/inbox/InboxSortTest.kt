package com.lightos.iv.inbox

import com.lightos.iv.command.ReplyText
import com.lightos.iv.command.Resolver
import com.lightos.iv.command.Suggestion
import com.lightos.iv.data.Contact
import com.lightos.iv.data.ContactsRepository
import com.lightos.iv.inbox.People.only
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everything here is made up: never put anyone's real messages in a test. */
class InboxSortTest {
    private fun seen(
        key: String = "k",
        app: String = "Messages",
        title: String? = null,
        text: String? = null,
        lines: List<Line> = emptyList(),
        category: String? = null,
        isGroup: Boolean = false,
        conversation: String? = null,
        at: Long = 1_000,
        ongoing: Boolean = false,
        summary: Boolean = false,
        own: Boolean = false,
        people: Boolean = false,
    ) = Seen(
        key, "pkg.${app.lowercase()}", app, at, category = category, ongoing = ongoing, groupSummary = summary, own = own,
        title = title, text = text, lines = lines, conversationTitle = conversation, isGroup = isGroup, hasPeople = people, canReply = true,
    )

    @Test fun dismissedStaysAwayUntilSomethingNewArrives() {
        val first = seen(key = "d", lines = listOf(Line("Ana", "Are you up?", false)), at = 1_000)
        Inbox.replaceAll(listOf(first to Handle()))
        assertTrue(Inbox.dismiss("d"))
        assertTrue("Swiped away", Inbox.state.value.people.isEmpty())
        Inbox.posted(first, Handle())
        assertTrue("The same message, posted again, stays away", Inbox.state.value.people.isEmpty())
        Inbox.replaceAll(listOf(first to Handle()))
        assertTrue("Reconnecting doesn't bring it back", Inbox.state.value.people.isEmpty())
        val next = seen(key = "d", lines = listOf(Line("Ana", "Are you up?", false), Line("Ana", "Call me", false)), at = 2_000)
        Inbox.posted(next, Handle())
        assertEquals("Call me", Inbox.state.value.people.single().text)
        Inbox.removed("d")
        Inbox.replaceAll(emptyList(), listening = false)
    }

    @Test fun undoBringsBackWhatWasCleared() {
        val ana = seen(key = "p", lines = listOf(Line("Ana", "Are you up?", false)))
        val battery = seen(key = "a1", app = "System UI", title = "20% battery left", text = "Turn on Battery Saver")
        val clock = seen(key = "a2", app = "Clock", title = "Bedtime", text = "Your bedtime starts at 11:30 PM")
        Inbox.replaceAll(listOf(ana to Handle(), battery to Handle(), clock to Handle()))
        assertEquals(2, Inbox.state.value.apps.size)
        val keys = Inbox.dismissApps()
        assertEquals(setOf("a1", "a2"), keys.toSet())
        assertTrue("Apps cleared", Inbox.state.value.apps.isEmpty())
        assertEquals("People stay", 1, Inbox.state.value.people.size)
        Inbox.restore(keys)
        assertEquals(2, Inbox.state.value.apps.size)
        assertTrue(Inbox.dismiss("p"))
        Inbox.removed("p")
        Inbox.restore(listOf("p"))
        assertTrue("Gone from the phone: undo can't bring it back", Inbox.state.value.people.isEmpty())
        Inbox.replaceAll(emptyList(), listening = false)
    }

    @Test fun aConversationIsFromThePersonWhoWroteLast() {
        val w = InboxSort.sort(
            seen(lines = listOf(Line("Ana", "Are you up?", false), Line("Ana", "Can you grab milk on the way home?", false)))
        )!!
        assertEquals("Ana", w.person)
        assertEquals("Can you grab milk on the way home?", w.text)
        assertTrue(w.fromPerson)
        assertEquals("Ana", w.replyTo)
    }

    @Test fun answeredIsNotWaiting() {
        assertNull(InboxSort.sort(seen(lines = listOf(Line("Ana", "Milk?", false), Line(null, "Yes", true)))))
    }

    @Test fun aGroupIsAnsweredAsTheGroup() {
        val w = InboxSort.sort(
            seen(app = "WhatsApp", lines = listOf(Line("Leo", "Dinner at 7?", false)), isGroup = true, conversation = "Family")
        )!!
        assertEquals("Leo in Family", w.from)
        assertEquals("Family", w.replyTo)
    }

    @Test fun aMessageWithoutAConversationIsStillFromSomeone() {
        val w = InboxSort.sort(seen(title = "Sam", text = "Running late", category = "msg"))!!
        assertEquals("Sam", w.person)
        assertEquals("Running late", w.text)
    }

    @Test fun anAppIsNamedNotTreatedAsAPerson() {
        val w = InboxSort.sort(seen(app = "Bank", title = "Payment received", text = "From Acme, $120.00"))!!
        assertNull(w.person)
        assertEquals("Payment received", w.title)
        assertEquals("Bank", w.from)
    }

    @Test fun whatIsGoingOnIsNotWaiting() {
        listOf(
            seen(title = "Now playing", text = "Song", category = "transport"),
            seen(title = "Uploading", text = "3 photos", category = "progress"),
            seen(title = "Call", text = "On a call", category = "call"),
            seen(title = "Timer", text = "4:59", ongoing = true),
            seen(title = "3 new", text = "Messages", summary = true),
            seen(title = "LightOS", text = "Itself", own = true),
            seen(title = " ", text = ""),
        ).forEach { assertNull(it.toString(), InboxSort.sort(it)) }
    }

    @Test fun peopleComeFirstThenNewest() {
        val all = listOf(
            Waiting("a", "p", "Bank", null, null, "Paid", "x", 30, false),
            Waiting("b", "p", "Messages", "Ana", null, null, "hi", 10, true),
            Waiting("c", "p", "Messages", "Leo", null, null, "yo", 20, true),
        )
        assertEquals(listOf("c", "b", "a"), InboxSort.order(all).map { it.key })
    }

    @Test fun appsAreNamedNeverCounted() {
        assertNull(InboxSort.alsoFrom(emptyList()))
        assertEquals("Also from Bank", InboxSort.alsoFrom(listOf("Bank", "Bank")))
        assertEquals("Also from Bank and Uber", InboxSort.alsoFrom(listOf("Bank", "Uber")))
        assertEquals("Also from Bank, Uber and Gmail", InboxSort.alsoFrom(listOf("Bank", "Uber", "Gmail")))
        assertEquals("Also from Bank, Uber, Gmail and others", InboxSort.alsoFrom(listOf("Bank", "Uber", "Gmail", "News", "Shop")))
    }

    @Test fun homeNamesWhoWroteNeverHowMany() {
        fun w(name: String) = Waiting(name, "p", "Messages", name, null, null, "hi", 1, true)
        assertNull(InboxSort.wroteLine(emptyList()))
        assertEquals("Ana wrote", InboxSort.wroteLine(listOf(w("Ana"), w("Ana"))))
        assertEquals("Ana and Leo wrote", InboxSort.wroteLine(listOf(w("Ana"), w("Leo"))))
        assertEquals("Ana, Leo and others wrote", InboxSort.wroteLine(listOf(w("Ana"), w("Leo"), w("Sam"), w("Bo"))))
    }

    @Test fun textIsOneTidyLine() {
        assertEquals("Two lines", InboxSort.tidy("Two\n  lines "))
        assertNull(InboxSort.tidy("   "))
        assertEquals(400, InboxSort.tidy("x".repeat(900))!!.length)
    }

    @Test fun aFewWordsFindThePerson() {
        assertEquals(0, People.score("ana lopez", "Ana López"))
        assertEquals(1, People.score("chrissy", "Chrissy Mi Amor ❤️"))
        assertEquals(2, People.score("mom", "Mommy"))
        assertNull("Too short to mean anyone", People.score("mo", "Mommy"))
        assertNull(People.score("dad", "Mommy"))
        val names = listOf("Ana López", "Anabel", "Leo")
        assertEquals("Ana López", People.pick("ana", names, { it }).only())
        assertTrue(People.pick("an", names, { it }) is People.Pick.None)
        assertTrue(People.pick("anab", listOf("Anabel", "Anabella"), { it }) is People.Pick.Several)
    }

    @Test fun favoritesComeFirstAmongEqualMatches() {
        val ranked = ContactsRepository.rank(
            "mom",
            listOf(Contact("Momo Sushi", emptyList(), false), Contact("Mommy", emptyList(), true), Contact("Mom", emptyList(), false)),
        )
        assertEquals(listOf("Mom", "Mommy", "Momo Sushi"), ranked.map { it.name })
    }

    private val chrissy = Waiting("k1", "pkg.messages", "Messages", "Chrissy Mi Amor ❤️", null, null, "Milk?", 20, true)
    private val family = Waiting("k2", "pkg.whatsapp", "WhatsApp", "Leo", "Family", null, "Dinner?", 10, true)
    private val bank = Waiting("k3", "pkg.bank", "Bank", null, null, "Paid", "x", 5, false)

    @Test fun aReplyIsWorkedOutAsItsTyped() {
        val all = listOf(chrissy, family, bank)
        assertEquals(
            Suggestion.Reply("k1", "Chrissy Mi Amor ❤️", "Messages", "yes, and oat milk?"),
            ReplyText.parse("tell chrissy yes, and oat milk?", all),
        )
        assertEquals("The whole name first", "yes", ReplyText.parse("reply to chrissy mi amor yes", all)?.text)
        assertEquals("on my way", ReplyText.parse("text Chrissy: on my way", all)?.text)
        assertEquals("ya voy", ReplyText.parse("dile a chrissy que ya voy", all)?.text)
        assertEquals("k2", ReplyText.parse("reply to family see you there", all)?.key)
        assertEquals("A group is answered as the group", "Family", ReplyText.parse("tell leo see you there", all)?.to)
        assertNull("Nothing to say", ReplyText.parse("tell chrissy", all))
        assertNull("No one by that name is waiting", ReplyText.parse("tell sam hi", all))
        assertNull("Apps aren't people", ReplyText.parse("tell bank hi", all))
        assertNull("Not a reply", ReplyText.parse("tell me a joke", all))
        assertNull("Can't be answered from here", ReplyText.parse("tell chrissy hi", listOf(chrissy.copy(canReply = false))))
    }

    @Test fun aReplyComesFirstInSearch() {
        val first = Resolver.resolve("tell chrissy on my way", emptyList(), true, waiting = listOf(chrissy)).first()
        assertEquals(Suggestion.Reply("k1", "Chrissy Mi Amor ❤️", "Messages", "on my way"), first)
        assertTrue("Without anyone waiting, it's for the assistant", Resolver.resolve("tell chrissy on my way", emptyList(), true).none { it is Suggestion.Reply })
    }
}
