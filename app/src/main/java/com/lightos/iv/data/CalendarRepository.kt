package com.lightos.iv.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.ZoneId

/** Reads today's calendar instances from the system Calendar provider, tidied by [Schedule]. */
class CalendarRepository(context: Context) {
    private val cr = context.contentResolver
    private val context = context

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun today(): CalendarDay = try {
        if (hasPermission()) CalendarDay.Events(read()) else CalendarDay.NotAllowed
    } catch (_: SecurityException) {
        CalendarDay.NotAllowed
    } catch (_: Exception) {
        CalendarDay.Unreadable
    }

    private fun read(): List<CalEvent> {
        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone)
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, start)
            ContentUris.appendId(it, end)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.END,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.EVENT_ID,
        )

        val events = mutableListOf<CalEvent>()
        val rows = cr.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")
        // No answer at all isn't the same as no events.
        checkNotNull(rows).use { c ->
            while (c.moveToNext()) {
                events += CalEvent(
                    title = c.getString(0).orEmpty(),
                    startMs = c.getLong(1),
                    endMs = c.getLong(4),
                    location = c.getString(2)?.takeIf { it.isNotBlank() },
                    allDay = c.getInt(3) == 1,
                    canceled = !c.isNull(5) && c.getInt(5) == CalendarContract.Instances.STATUS_CANCELED,
                    id = if (c.isNull(6)) null else c.getLong(6),
                )
            }
        }
        return Schedule.of(events, day, zone)
    }
}
