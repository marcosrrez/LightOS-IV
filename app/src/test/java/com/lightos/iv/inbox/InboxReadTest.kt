package com.lightos.iv.inbox

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Real notifications, as an app would post them. Everyone in them is made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InboxReadTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val me = Person.Builder().setName("Me").setKey("me").build()
    private val ana = Person.Builder().setName("Ana").setKey("ana").build()

    private fun replyAction(): NotificationCompat.Action {
        val intent = PendingIntent.getBroadcast(context, 0, Intent("test.REPLY"), PendingIntent.FLAG_MUTABLE)
        return NotificationCompat.Action.Builder(0, "Reply", intent)
            .addRemoteInput(RemoteInput.Builder("reply_text").setLabel("Reply").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .build()
    }

    private fun posted(n: Notification, pkg: String = "test.messages", id: Int = 1) =
        StatusBarNotification(pkg, pkg, id, null, 1000, 1000, 0, n, Process.myUserHandle(), 5_000L)

    private fun conversation(vararg lines: Pair<Person, String>, group: String? = null): Notification {
        val style = NotificationCompat.MessagingStyle(me)
        lines.forEachIndexed { i, (who, text) -> style.addMessage(text, 1_000L + i, who) }
        if (group != null) style.setConversationTitle(group).setGroupConversation(true)
        return NotificationCompat.Builder(context, "chat")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .addAction(replyAction())
            .build()
    }

    @Test fun aConversationIsReadAsWhoWroteAndWhat() {
        val n = conversation(ana to "Are you up?", ana to "Can you grab milk?")
        val w = InboxSort.sort(InboxListener.read(context, posted(n)))
        assertNotNull(w)
        assertEquals("Ana", w!!.person)
        assertEquals("Can you grab milk?", w.text)
        assertNotNull("Its Reply action is found", Inbox.handleFor(n).reply)
    }

    @Test fun answeredByTheOwnerIsNotWaiting() {
        val n = conversation(ana to "Milk?", me to "Yes")
        assertNull(InboxSort.sort(InboxListener.read(context, posted(n))))
    }

    @Test fun aGroupKeepsItsName() {
        val n = conversation(ana to "Dinner at 7?", group = "Family")
        val w = InboxSort.sort(InboxListener.read(context, posted(n)))!!
        assertEquals("Ana in Family", w.from)
        assertEquals("Family", w.replyTo)
    }

    @Test fun musicIsNotWaiting() {
        val n = NotificationCompat.Builder(context, "media")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setContentTitle("A song")
            .setContentText("An artist")
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOngoing(true)
            .build()
        assertNull(InboxSort.sort(InboxListener.read(context, posted(n, "test.music"))))
    }

    @Test fun anAppsNotificationIsNamedByItsTitle() {
        val n = NotificationCompat.Builder(context, "bank")
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setContentTitle("Payment received")
            .setContentText("From Acme")
            .build()
        val w = InboxSort.sort(InboxListener.read(context, posted(n, "test.bank")))!!
        assertFalse(w.fromPerson)
        assertEquals("Payment received", w.title)
        assertNull("Nothing to answer", Inbox.handleFor(n).reply)
    }

    @Test fun aReplyGoesThroughTheAppsOwnAction() {
        val n = conversation(ana to "Milk?")
        val sbn = posted(n)
        Inbox.replaceAll(listOf(InboxListener.read(context, sbn) to Inbox.handleFor(n)))
        assertTrue(Inbox.state.value.people.single().canReply)

        assertTrue(Inbox.reply(context, sbn.key, "On my way"))
        val sent = shadowOf(context as android.app.Application).broadcastIntents.last { it.action == "test.REPLY" }
        assertEquals("On my way", android.app.RemoteInput.getResultsFromIntent(sent)?.getCharSequence("reply_text")?.toString())
        assertTrue("Answered, so no longer waiting", Inbox.state.value.waiting.isEmpty())
        assertFalse("It can't be sent twice", Inbox.reply(context, sbn.key, "Again"))
        Inbox.replaceAll(emptyList(), listening = false)
    }
}
