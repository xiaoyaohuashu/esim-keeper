package im.angry.openeuicc.keeper

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import androidx.core.content.ContextCompat
import java.time.ZonedDateTime

/**
 * Keeps one event per record in a local calendar owned by this app. Being local, it is not synced to any
 * account; being our own, rewriting it never affects other events. Phone numbers and ICCIDs are not written.
 */
class KeeperCalendar(private val context: Context) {
    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

        private const val ACCOUNT_NAME = "esim-keeper"
        private const val DISPLAY_NAME = "eSIM 到期提醒"
        private const val COLOR = 0xFF00696D.toInt()
        private const val EVENT_MINUTES = 30L
    }

    private val resolver
        get() = context.contentResolver

    fun hasPermission(): Boolean = PERMISSIONS.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun rewriteAll(records: List<KeeperRecord>, now: ZonedDateTime = ZonedDateTime.now()) {
        val events = records.mapNotNull { record ->
            record.expiry?.let { planReminder(it, now) }?.let { record.name to it }
        }
        val calendarId = findCalendar() ?: if (events.isEmpty()) return else createCalendar()
        resolver.applyBatch(CalendarContract.AUTHORITY, buildOperations(calendarId, events))
    }

    fun deleteCalendar() {
        val id = findCalendar() ?: return
        resolver.delete(ContentUris.withAppendedId(calendarsAsSyncAdapter(), id), null, null)
    }

    internal fun buildOperations(
        calendarId: Long,
        events: List<Pair<String, ReminderPlan>>
    ): ArrayList<ContentProviderOperation> {
        val operations = arrayListOf(
            ContentProviderOperation.newDelete(Events.CONTENT_URI)
                .withSelection("${Events.CALENDAR_ID}=?", arrayOf(calendarId.toString()))
                .build()
        )
        for ((name, plan) in events) {
            val eventIndex = operations.size
            operations += ContentProviderOperation.newInsert(Events.CONTENT_URI)
                .withValue(Events.CALENDAR_ID, calendarId)
                .withValue(Events.TITLE, reminderTitle(name, plan.start.toLocalDate()))
                .withValue(Events.DTSTART, plan.start.toInstant().toEpochMilli())
                .withValue(Events.DTEND, plan.start.plusMinutes(EVENT_MINUTES).toInstant().toEpochMilli())
                .withValue(Events.EVENT_TIMEZONE, plan.start.zone.id)
                .withValue(Events.HAS_ALARM, if (plan.minutes.isEmpty()) 0 else 1)
                .build()
            for (minutes in plan.minutes) {
                operations += ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
                    .withValueBackReference(Reminders.EVENT_ID, eventIndex)
                    .withValue(Reminders.MINUTES, minutes)
                    .withValue(Reminders.METHOD, Reminders.METHOD_ALERT)
                    .build()
            }
        }
        return operations
    }

    private fun findCalendar(): Long? {
        val cursor = resolver.query(
            Calendars.CONTENT_URI,
            arrayOf(Calendars._ID),
            "${Calendars.ACCOUNT_NAME}=? AND ${Calendars.ACCOUNT_TYPE}=?",
            arrayOf(ACCOUNT_NAME, CalendarContract.ACCOUNT_TYPE_LOCAL),
            null
        )
        // Not the same as "no calendar", which would make us create another one
        checkNotNull(cursor) { "Calendar provider unavailable" }
        return cursor.use { if (it.moveToFirst()) it.getLong(0) else null }
    }

    private fun createCalendar(): Long {
        val values = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, ACCOUNT_NAME)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, ACCOUNT_NAME)
            put(Calendars.CALENDAR_DISPLAY_NAME, DISPLAY_NAME)
            put(Calendars.CALENDAR_COLOR, COLOR)
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, ACCOUNT_NAME)
            put(Calendars.CALENDAR_TIME_ZONE, ZonedDateTime.now().zone.id)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
        }
        val uri = checkNotNull(resolver.insert(calendarsAsSyncAdapter(), values)) { "Cannot create calendar" }
        return ContentUris.parseId(uri)
    }

    // Only sync adapters may create or delete calendars, local ones included
    private fun calendarsAsSyncAdapter(): Uri = Calendars.CONTENT_URI.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, ACCOUNT_NAME)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()
}
