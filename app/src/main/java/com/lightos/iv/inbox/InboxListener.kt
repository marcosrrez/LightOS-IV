package com.lightos.iv.inbox

import android.app.Notification
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/**
 * Android connects this once the owner allows LightOS to read notifications (Settings, Today).
 * It only reads: nothing is dismissed, snoozed, stored or sent anywhere.
 */
class InboxListener : NotificationListenerService() {

    override fun onListenerConnected() {
        val all = runCatching { activeNotifications.orEmpty() }.getOrDefault(emptyArray())
        Inbox.replaceAll(all.mapNotNull { sbn -> runCatching { read(this, sbn) to Inbox.handleFor(sbn.notification) }.getOrNull() })
    }

    override fun onListenerDisconnected() {
        Inbox.disconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        runCatching { Inbox.posted(read(this, sbn), Inbox.handleFor(sbn.notification)) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        Inbox.removed(sbn.key)
    }

    companion object {
        private val labels = HashMap<String, String>()
        /** Notification.EXTRA_PEOPLE, which Android 9 replaced. */
        private const val PEOPLE_BEFORE_28 = "android.people"

        /** What a notification says, as [InboxSort] reads it. */
        fun read(context: Context, sbn: StatusBarNotification): Seen {
            val n = sbn.notification
            val extras = n.extras
            val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
            val owner = style?.user
            val lines = style?.messages.orEmpty().map { m ->
                val person = m.person
                val fromOwner = person == null ||
                    (person.key != null && person.key == owner?.key) ||
                    (person.name != null && person.name?.toString() == owner?.name?.toString())
                Line(
                    sender = person?.name?.toString(),
                    text = (m.text ?: extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty(),
                    fromOwner = fromOwner,
                )
            }
            // Only whether a person is named, never who: reading the list isn't needed for that.
            val people = extras != null && (
                (Build.VERSION.SDK_INT >= 28 && extras.containsKey(Notification.EXTRA_PEOPLE_LIST)) ||
                    extras.containsKey(PEOPLE_BEFORE_28)
                )
            val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
                (n.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
            return Seen(
                key = sbn.key,
                packageName = sbn.packageName,
                app = appName(context, sbn.packageName),
                postedAt = sbn.postTime,
                category = n.category,
                ongoing = ongoing,
                groupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
                own = sbn.packageName == context.packageName,
                title = (extras?.getCharSequence(Notification.EXTRA_TITLE_BIG) ?: extras?.getCharSequence(Notification.EXTRA_TITLE))?.toString(),
                text = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString(),
                lines = lines,
                conversationTitle = style?.conversationTitle?.toString(),
                isGroup = style?.isGroupConversation == true,
                hasPeople = people,
                canReply = true,
            )
        }

        private fun appName(context: Context, packageName: String): String = synchronized(labels) {
            labels.getOrPut(packageName) {
                runCatching {
                    val pm = context.packageManager
                    pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
                }.getOrDefault(packageName)
            }
        }
    }
}
