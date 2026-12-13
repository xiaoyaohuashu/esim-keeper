package im.angry.openeuicc.keeper

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

private val REMINDER_TIME: LocalTime = LocalTime.of(12, 0)
private val REMINDER_DAYS = listOf(7, 3, 1)

fun remainingDays(expiry: LocalDate, today: LocalDate): Long =
    ChronoUnit.DAYS.between(today, expiry)

/** An eSIM is still valid on its expiry date. Once expired, the new cycle starts from [today]. */
fun renewedExpiry(expiry: LocalDate, cycleDays: Int, today: LocalDate): LocalDate =
    (if (expiry < today) today else expiry).plusDays(cycleDays.toLong())

/** The date is spelled out because the calendar's notification may only show the time of day. */
fun reminderTitle(name: String, expiry: LocalDate): String =
    "$name eSIM ${expiry.monthValue}月${expiry.dayOfMonth}日到期"

/** A calendar event at [start], with reminders [minutes] before it. */
data class ReminderPlan(val start: ZonedDateTime, val minutes: List<Int>)

/** Returns null if already expired. Reminders whose time has passed are left out. */
fun planReminder(expiry: LocalDate, now: ZonedDateTime): ReminderPlan? {
    if (expiry < now.toLocalDate()) return null
    val start = expiry.atTime(REMINDER_TIME).atZone(now.zone)
    val minutes = REMINDER_DAYS.map { it * 24 * 60 }
        .filter { start.minusMinutes(it.toLong()) > now }
    return ReminderPlan(start, minutes)
}

private val DATE_PATTERNS = listOf(
    Regex("^(\\d{4})(\\d{2})(\\d{2})$"),
    Regex("^(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?$")
)

/** Accepts `20261231` as well as `2026-12-31`, `2026/1/5` and the like. Null if it isn't a real date. */
fun parseTypedDate(text: String): LocalDate? {
    val compact = text.filterNot { it.isWhitespace() }
    val (year, month, day) = DATE_PATTERNS.firstNotNullOfOrNull { it.find(compact) }?.destructured ?: return null
    return try {
        LocalDate.of(year.toInt(), month.toInt(), day.toInt())
    } catch (_: DateTimeException) {
        null
    }
}
