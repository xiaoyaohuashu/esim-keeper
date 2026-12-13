package im.angry.openeuicc.keeper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class KeeperDatesTest {
    private val zone = ZoneId.of("Asia/Kuala_Lumpur")
    private val today = LocalDate.of(2026, 12, 13)

    private fun at(hour: Int, minute: Int = 0): ZonedDateTime = today.atTime(hour, minute).atZone(zone)
    private fun minutes(daysLeft: Long, now: ZonedDateTime = at(13)) =
        planReminder(today.plusDays(daysLeft), now)?.minutes

    @Test
    fun `typed dates`() {
        val date = LocalDate.of(2027, 1, 5)
        for (text in listOf("20270105", "2027-01-05", "2027-1-5", "2027/1/5", "2027.1.5", " 2027年1月5日 "))
            assertEquals(text, date, parseTypedDate(text))
        for (text in listOf("", "2027", "202715", "20270230", "20271301", "270105", "2027-1", "202701055"))
            assertEquals(text, null, parseTypedDate(text))
    }

    @Test
    fun `reminder title names the expiry date`() {
        assertEquals("续费 eSIM 12月14日到期", reminderTitle("续费", LocalDate.of(2026, 12, 14)))
    }

    @Test
    fun `remaining days`() {
        for (days in listOf(8L, 7L, 1L, 0L, -1L))
            assertEquals(days, remainingDays(today.plusDays(days), today))
        assertEquals(19, remainingDays(LocalDate.of(2027, 1, 1), today))
        assertEquals(2, remainingDays(LocalDate.of(2028, 3, 1), LocalDate.of(2028, 2, 28)))
    }

    @Test
    fun `renewing extends from the expiry date, or from today if expired`() {
        assertEquals(today.plusDays(5 + 30), renewedExpiry(today.plusDays(5), 30, today))
        assertEquals(today.plusDays(30), renewedExpiry(today, 30, today))
        assertEquals(today.plusDays(30), renewedExpiry(today.minusDays(100), 30, today))
    }

    @Test
    fun `reminders are 7, 3 and 1 days before at noon`() {
        val plan = planReminder(today.plusDays(10), at(13))!!
        assertEquals(
            listOf(3L, 7L, 9L).map { today.plusDays(it).atTime(12, 0).atZone(zone) },
            plan.minutes.map { plan.start.minusMinutes(it.toLong()) }
        )
    }

    @Test
    fun `reminders in the past are left out`() {
        assertEquals(listOf(3 * 1440, 1440), minutes(5))
        assertEquals(listOf(1440), minutes(2))
        assertEquals(emptyList<Int>(), minutes(1))
        assertEquals(emptyList<Int>(), minutes(0))
        assertNull(minutes(-1))
    }

    @Test
    fun `a reminder due today depends on the time of day`() {
        assertEquals(listOf(1440), minutes(1, at(11, 59)))
        assertEquals(emptyList<Int>(), minutes(1, at(12)))
        assertEquals(listOf(7 * 1440, 3 * 1440, 1440), minutes(7, at(11, 59)))
        assertEquals(listOf(3 * 1440, 1440), minutes(7, at(12)))
    }
}
