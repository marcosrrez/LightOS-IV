package com.lightos.iv.inbox

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

/** What's playing, as the owner would say it. [playing] is false when it's paused. */
data class Playing(val title: String?, val artist: String?, val app: String, val playing: Boolean)

/** What can be asked of whatever is playing. */
enum class MediaAction { Play, Pause, Next, Previous }

/**
 * Music and other media playing in any app. Android only shares this with an app that can
 * read notifications, so it works once the owner has allowed that.
 */
object Media {
    /** Replaced in tests, which have nothing playing. */
    internal var sessions: (Context) -> List<MediaController>? = ::activeSessions

    private fun activeSessions(context: Context): List<MediaController>? = try {
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return null
        manager.getActiveSessions(ComponentName(context, InboxListener::class.java))
    } catch (_: SecurityException) {
        null
    }

    /** The session to act on: the one playing, or else the most recent. */
    private fun current(context: Context): MediaController? {
        val all = sessions(context) ?: return null
        return all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull()
    }

    /** Null when nothing can be seen: access isn't allowed. */
    fun allowedToSee(context: Context): Boolean = sessions(context) != null

    fun nowPlaying(context: Context): Playing? {
        val c = current(context) ?: return null
        val meta = c.metadata
        val label = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrDefault(c.packageName)
        return Playing(
            title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
            artist = (meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST))
                ?.takeIf { it.isNotBlank() },
            app = label,
            playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
        )
    }

    /** False when there's nothing to act on. */
    fun control(context: Context, action: MediaAction): Boolean {
        val c = current(context) ?: return false
        val t = c.transportControls
        when (action) {
            MediaAction.Play -> t.play()
            MediaAction.Pause -> t.pause()
            MediaAction.Next -> t.skipToNext()
            MediaAction.Previous -> t.skipToPrevious()
        }
        return true
    }
}
