package com.lightos.iv.inbox

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [listening] once Android has connected LightOS to the phone's notifications. */
data class InboxState(val listening: Boolean = false, val waiting: List<Waiting> = emptyList()) {
    val people: List<Waiting> get() = waiting.filter { it.fromPerson }
    val apps: List<Waiting> get() = waiting.filter { !it.fromPerson }
}

/** How one notification is answered or opened, from the app's own notification. */
class Handle(
    val reply: ((Context, String) -> Boolean)? = null,
    val open: ((Context) -> Boolean)? = null,
)

/**
 * What's waiting in the phone's notifications, kept only in memory and never written down.
 * It leaves the phone only when the owner asks the assistant something that reads it.
 * Filled by [InboxListener]; read by Today, search and the assistant.
 */
object Inbox {
    private val _state = MutableStateFlow(InboxState())
    val state: StateFlow<InboxState> = _state.asStateFlow()

    private val shown = LinkedHashMap<String, Waiting>()
    private val handles = HashMap<String, Handle>()
    /**
     * What the owner swiped away in Today, as it was then. Only LightOS stops showing it: the
     * phone's notification stays. Anything new in that conversation shows it again.
     */
    private val dismissed = HashMap<String, Pair<Waiting, Handle>>()

    /** Whether the owner has let LightOS read notifications, even before Android connects it. */
    fun allowed(context: Context): Boolean =
        _state.value.listening || context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    /** Android's page for allowing it, on LightOS's own row when the phone has one. */
    fun settingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= 30) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(context, InboxListener::class.java).flattenToString(),
            )
        } else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    /** Everything Android has, at once: on connecting, and in tests. */
    @Synchronized
    fun replaceAll(all: List<Pair<Seen, Handle>>, listening: Boolean = true) {
        shown.clear()
        handles.clear()
        all.forEach { (seen, handle) -> keep(seen, handle) }
        publish(listening)
    }

    @Synchronized
    internal fun posted(seen: Seen, handle: Handle) {
        val before = shown.remove(seen.key)
        handles.remove(seen.key)
        keep(seen, handle)
        // A download's progress or a song changing posts often, and is never shown.
        if (before != shown[seen.key]) publish()
    }

    @Synchronized
    internal fun removed(key: String) {
        dismissed.remove(key)
        val had = shown.remove(key) != null
        handles.remove(key)
        if (had) publish()
    }

    @Synchronized
    internal fun disconnected() {
        shown.clear()
        handles.clear()
        publish(listening = false)
    }

    private fun keep(seen: Seen, handle: Handle) {
        val waiting = InboxSort.sort(seen.copy(canReply = seen.canReply && handle.reply != null)) ?: return
        val gone = dismissed[seen.key]?.first
        if (gone != null && gone.text == waiting.text && gone.postedAt == waiting.postedAt) {
            // Still the same words: kept with its newest handle, in case it's brought back.
            dismissed[seen.key] = gone to handle
            return
        }
        dismissed.remove(seen.key)
        shown[seen.key] = waiting
        handles[seen.key] = handle
    }

    private fun publish(listening: Boolean = _state.value.listening) {
        _state.value = InboxState(listening, InboxSort.order(shown.values))
    }

    /**
     * Stops showing [key] until something new arrives in it. The phone's own notification is
     * left as it is. False when it was no longer there.
     */
    @Synchronized
    fun dismiss(key: String): Boolean {
        val w = shown.remove(key) ?: return false
        dismissed[key] = w to (handles.remove(key) ?: Handle())
        publish()
        return true
    }

    /** Stops showing every app's notification, as [dismiss] does. Their keys, for [restore]. */
    @Synchronized
    fun dismissApps(): List<String> {
        val keys = shown.values.filter { !it.fromPerson }.map { it.key }
        keys.forEach { key -> dismissed[key] = shown.remove(key)!! to (handles.remove(key) ?: Handle()) }
        if (keys.isNotEmpty()) publish()
        return keys
    }

    /** Shows again what [dismiss] hid, if the phone still has it. Undo. */
    @Synchronized
    fun restore(keys: Collection<String>) {
        var any = false
        keys.forEach { key ->
            val (w, handle) = dismissed.remove(key) ?: return@forEach
            shown[key] = w
            handles[key] = handle
            any = true
        }
        if (any) publish()
    }

    /** The one waiting with this [key], if it's still there. */
    fun find(key: String): Waiting? = synchronized(this) { shown[key] }

    /**
     * Sends [text] as a reply through the app's own notification, as Android's inline reply
     * does. False when it can't. Once sent, it's no longer shown as waiting.
     */
    fun reply(context: Context, key: String, text: String): Boolean {
        val send = synchronized(this) { handles[key]?.reply } ?: return false
        val sent = runCatching { send(context, text) }.getOrDefault(false)
        if (sent) synchronized(this) {
            shown.remove(key)
            handles.remove(key)
            publish()
        }
        return sent
    }

    /** The app's own conversation or screen for this notification. False when it can't be opened. */
    fun open(context: Context, key: String): Boolean {
        val open = synchronized(this) { handles[key]?.open } ?: return false
        return runCatching { open(context) }.getOrDefault(false)
    }

    /** A handle for Android's own notification [n]. */
    fun handleFor(n: Notification): Handle {
        val action = replyAction(n)
        val content = n.contentIntent
        return Handle(
            reply = action?.let { a -> { context, text -> sendThrough(context, a, text) } },
            open = content?.let { i -> { context -> openThrough(context, i) } },
        )
    }

    /** The action that takes a typed reply, preferring the one the app marked as Reply. */
    private fun replyAction(n: Notification): Notification.Action? {
        val typed = n.actions.orEmpty().filter { a -> a.remoteInputs.orEmpty().any { it.allowFreeFormInput } }
        if (Build.VERSION.SDK_INT >= 28) {
            typed.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }?.let { return it }
        }
        return typed.firstOrNull()
    }

    private fun sendThrough(context: Context, action: Notification.Action, text: String): Boolean {
        val input = action.remoteInputs?.firstOrNull { it.allowFreeFormInput } ?: return false
        val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(arrayOf(input), intent, Bundle().apply { putCharSequence(input.resultKey, text) })
        if (Build.VERSION.SDK_INT >= 28) RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        action.actionIntent.send(context, 0, intent)
        return true
    }

    private fun openThrough(context: Context, intent: PendingIntent): Boolean {
        // LightOS is on screen, and lets the app it opens come forward.
        val options = if (Build.VERSION.SDK_INT >= 34) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else null
        intent.send(context, 0, null, null, null, null, options)
        return true
    }
}
