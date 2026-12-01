package com.lightos.iv

import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import com.lightos.iv.data.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [finishedAt] is when the last timer ended, until the owner has seen it on Focus. */
data class FocusState(val endsAt: Long, val now: Long, val finishedAt: Long = 0L) {
    companion object {
        /** After this, a sound or message would seem to be about something happening now. */
        const val FRESH_MS = 60_000L
    }

    val running: Boolean get() = endsAt > now
    val remainingMs: Long get() = (endsAt - now).coerceAtLeast(0L)
    val remainingMinutes: Int get() = ((remainingMs + 59_999L) / 60_000L).toInt()
}

/**
 * The focus timer, owned by the application (not a screen) and keyed to a wall-clock end
 * time persisted in settings, so it survives leaving LightOS and process restarts.
 * The chime plays when the end time passes while LightOS is alive, and never late.
 */
class FocusController(private val context: Context, private val settings: SettingsRepository) {
    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(
        FocusState(settings.focusEndsAt.value, System.currentTimeMillis(), settings.focusFinishedAt),
    )
    val state: StateFlow<FocusState> = _state.asStateFlow()

    private val ticker = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val end = settings.focusEndsAt.value
            _state.value = FocusState(end, now, settings.focusFinishedAt)
            when {
                end == 0L -> Unit
                now >= end -> {
                    settings.setFocusFinishedAt(end)
                    settings.setFocusEndsAt(0L)
                    _state.value = FocusState(0L, now, end)
                    if (now - end <= FocusState.FRESH_MS) chime()
                }
                else -> main.postDelayed(this, (end - now).coerceAtMost(1_000L))
            }
        }
    }

    init {
        if (settings.focusEndsAt.value > 0L) main.post(ticker)
    }

    /** The owner has seen when it finished. No history is kept. */
    fun seen() {
        if (settings.focusFinishedAt == 0L) return
        settings.setFocusFinishedAt(0L)
        _state.value = _state.value.copy(finishedAt = 0L)
    }

    fun start(minutes: Int) {
        settings.setFocusFinishedAt(0L)
        settings.setFocusEndsAt(System.currentTimeMillis() + minutes * 60_000L)
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    fun stop() {
        settings.setFocusEndsAt(0L)
        main.removeCallbacks(ticker)
        _state.value = FocusState(0L, System.currentTimeMillis())
    }

    /** Re-reads the clock (e.g. when LightOS comes back to the foreground). */
    fun refresh() {
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    private fun chime() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(context, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                play()
            }
        }
        runCatching {
            val v = context.getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 40, 120, 40), -1))
        }
    }
}
