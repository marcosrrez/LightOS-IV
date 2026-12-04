package com.lightos.iv.tools

import android.text.format.DateUtils
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.design.Expand
import com.lightos.iv.design.Field
import com.lightos.iv.design.LRow
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.Motion
import com.lightos.iv.design.PrimaryAction
import com.lightos.iv.design.SectionLabel
import com.lightos.iv.design.Space
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.rememberHaptics
import com.lightos.iv.inbox.InboxSort
import com.lightos.iv.inbox.Waiting
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.sign

/** As many as can be read at a glance. The rest are a tap away, in their apps. */
private const val MOST_SHOWN = 6

/** What others wrote, shortened only here: their app has all of it. */
private const val MOST_CHARS = 160

/**
 * Who's waiting on the owner, from the phone's notifications: people by name, with their
 * words, and the apps with something new named once, never counted. DESIGN.md §7.
 */
@Composable
internal fun WaitingSection(vm: LightOsViewModel, arrivals: Int) {
    val p = Light.palette
    val inbox by vm.inbox.collectAsState()
    // Access can change in Android's settings, so look again on every return.
    val allowed = remember(arrivals, inbox.listening) { vm.messagesAllowed() }
    SectionLabel("Waiting for you")
    if (!allowed) {
        LRow(
            "Show messages from people",
            detail = "LightOS reads this phone’s notifications to show who wrote and lets you answer here. " +
                "They stay on your phone unless you ask the assistant.",
            trailing = "Allow",
            trailingColor = p.ink,
            clickLabel = "open phone settings",
            onClick = vm::openMessagesAccess,
        )
        return
    }
    val people = inbox.people
    if (people.isEmpty()) {
        LText(
            "No messages from people.", Light.type.body, color = p.inkSoft,
            modifier = Modifier.padding(horizontal = Space.gutterTool, vertical = Space.s8),
        )
    }
    // Keyed, so a reply being written stays with its person when the list changes.
    people.take(MOST_SHOWN).forEach { w -> key(w.key) { WaitingRow(vm, w) } }

    val apps = inbox.apps
    val also = InboxSort.alsoFrom(apps.map { it.app }) ?: return
    var showApps by remember { mutableStateOf(false) }
    Spacer(Modifier.size(Space.s8))
    LRow(
        also,
        trailing = if (showApps) "Hide" else "Show",
        titleColor = p.inkSoft,
        onClick = { showApps = !showApps },
    )
    Expand(showApps) {
        apps.take(MOST_SHOWN).forEach { w ->
            LRow(
                w.title ?: w.app,
                detail = listOf(short(w.text), "${w.app} · ${whenPosted(w.postedAt)}").joinToString("\n"),
                titleColor = p.inkSoft,
                onClick = { vm.openWaiting(w) },
            )
        }
    }
}

/**
 * One person, and what they wrote. A tap opens the conversation; Reply answers it here.
 * Swiping it either way lets it go: Today stops showing it until they write again.
 */
@Composable
private fun WaitingRow(vm: LightOsViewModel, w: Waiting) {
    val p = Light.palette
    var replying by remember(w.key) { mutableStateOf(vm.replyDrafts.containsKey(w.key)) }
    var draft by remember(w.key) { mutableStateOf(vm.replyDrafts[w.key].orEmpty()) }
    val focus = remember { FocusRequester() }
    fun keep(text: String) {
        draft = text
        vm.replyDrafts[w.key] = text
    }
    fun stop() {
        replying = false
        draft = ""
        vm.replyDrafts.remove(w.key)
    }
    fun send() {
        if (draft.isBlank()) return
        if (vm.replyInPlace(w, draft)) stop()
    }

    SwipeAway(enabled = !replying, label = "Dismiss", onGone = { vm.dismissWaiting(w) }) {
        LRow(
            w.from,
            detail = listOf("“${short(w.text)}”", "${w.app} · ${whenPosted(w.postedAt)}").joinToString("\n"),
            trailing = if (w.canReply && !replying) "Reply" else null,
            trailingColor = p.ink,
            onTrailing = if (w.canReply && !replying) {
                {
                    replying = true
                    vm.replyDrafts[w.key] = draft
                }
            } else null,
            clickLabel = "open in ${w.app}",
            onClick = { vm.openWaiting(w) },
        )
    }
    Expand(replying) {
        LaunchedEffect(Unit) {
            // Once it has opened far enough to be focused.
            delay(50)
            runCatching { focus.requestFocus() }
        }
        Column(Modifier.padding(horizontal = Space.gutterTool), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            Field(
                draft, ::keep, "Reply to ${w.replyTo}",
                label = "In ${w.app}",
                imeAction = ImeAction.Send,
                singleLine = false,
                onSubmit = ::send,
                focusRequester = focus,
            )
            Row(Modifier.fillMaxWidth().padding(top = Space.s8), horizontalArrangement = Arrangement.End) {
                TextAction("Cancel", color = p.inkSoft) { stop() }
                Spacer(Modifier.size(Space.s8))
                PrimaryAction("Send") { send() }
            }
        }
    }
}

/**
 * Follows the finger sideways and fades as it goes. Past 40% of the width, or flicked, it
 * leaves and [onGone] runs; otherwise it springs back. To a screen reader, an action.
 */
@Composable
private fun SwipeAway(enabled: Boolean, label: String, onGone: () -> Unit, content: @Composable () -> Unit) {
    val reduced = Light.reduceMotion
    val haptics = rememberHaptics()
    val flick = with(LocalDensity.current) { Motion.FLICK_DP_PER_S.dp.toPx() }
    var dx by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    Box(
        Modifier
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .semantics {
                if (enabled) customActions = listOf(CustomAccessibilityAction(label) { onGone(); true })
            }
            .draggable(
                state = rememberDraggableState { dx += it },
                orientation = Orientation.Horizontal,
                enabled = enabled,
                onDragStopped = { v ->
                    val far = abs(dx) > width * 0.4f
                    val flicked = abs(v) > flick && (dx == 0f || sign(v) == sign(dx))
                    if (far || flicked) {
                        haptics.commit()
                        val way = if (dx != 0f) sign(dx) else sign(v)
                        animate(dx, way * width, animationSpec = Motion.fadeBase()) { x, _ -> dx = x }
                        onGone()
                    } else {
                        animate(dx, 0f, animationSpec = Motion.snap(reduced)) { x, _ -> dx = x }
                    }
                },
            )
            .graphicsLayer {
                translationX = dx
                alpha = 1f - (abs(dx) / width).coerceIn(0f, 1f)
            },
    ) { content() }
}

private fun short(text: String): String =
    if (text.length <= MOST_CHARS) text else text.take(MOST_CHARS - 1).trimEnd() + "…"

/** The time today, or the day and time before. */
@Composable
private fun whenPosted(ms: Long): String {
    val context = LocalContext.current
    val day = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val flags = if (day == LocalDate.now()) DateUtils.FORMAT_SHOW_TIME
    else DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
    return DateUtils.formatDateTime(context, ms, flags)
}
