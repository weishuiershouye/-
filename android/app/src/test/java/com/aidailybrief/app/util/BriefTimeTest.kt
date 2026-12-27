package com.aidailybrief.app.util

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BriefTimeTest {

    private val beijing = ZoneId.of("Asia/Shanghai")

    @Test
    fun reminderLaterTodayUsesToday() {
        val now = ZonedDateTime.of(2026, 12, 27, 6, 59, 30, 0, beijing)
        val trigger = ReminderTime.nextTriggerMillis(7, 0, now, beijing)
        val expected = ZonedDateTime.of(2026, 12, 27, 7, 0, 0, 0, beijing).toInstant().toEpochMilli()
        assertEquals(expected, trigger)
    }

    @Test
    fun reminderAtExactMinuteRollsToTomorrow() {
        val now = ZonedDateTime.of(2026, 12, 27, 7, 0, 0, 0, beijing)
        val trigger = ReminderTime.nextTriggerMillis(7, 0, now, beijing)
        val expected = ZonedDateTime.of(2026, 12, 28, 7, 0, 0, 0, beijing).toInstant().toEpochMilli()
        assertEquals(expected, trigger)
    }

    @Test
    fun reminderAfterTimeRollsToTomorrow() {
        val now = ZonedDateTime.of(2026, 12, 27, 8, 0, 1, 0, beijing)
        val trigger = ReminderTime.nextTriggerMillis(7, 0, now, beijing)
        val expected = ZonedDateTime.of(2026, 12, 28, 7, 0, 0, 0, beijing).toInstant().toEpochMilli()
        assertEquals(expected, trigger)
    }

    @Test
    fun reminderUsesBeijingZoneEvenWhenNowIsUtc() {
        // 22:30 UTC 已是北京时间次日 06:30，因此下一次 07:00 是北京时间 2026-12-28 07:00。
        val now = ZonedDateTime.of(2026, 12, 27, 22, 30, 0, 0, ZoneOffset.UTC)
        val trigger = ReminderTime.nextTriggerMillis(7, 0, now, beijing)
        val expected = ZonedDateTime.of(2026, 12, 28, 7, 0, 0, 0, beijing).toInstant().toEpochMilli()
        assertEquals(expected, trigger)
    }

    @Test
    fun reminderCrossesMonthAndYearBoundary() {
        val now = ZonedDateTime.of(2026, 12, 31, 23, 0, 0, 0, beijing)
        val trigger = ReminderTime.nextTriggerMillis(7, 0, now, beijing)
        val expected = ZonedDateTime.of(2027, 1, 1, 7, 0, 0, 0, beijing).toInstant().toEpochMilli()
        assertEquals(expected, trigger)
    }

    @Test
    fun reminderTimeAlwaysInFuture() {
        val now = ZonedDateTime.now(beijing)
        val trigger = ReminderTime.nextTriggerMillis(now.hour, now.minute, now, beijing)
        assertTrue(trigger > now.toInstant().toEpochMilli())
    }

    @Test
    fun todayUsesBeijingDateNotUtc() {
        // 2026-12-27T16:30:00Z 在 UTC 仍是 27 日，但北京时间已经是 28 日 00:30。
        val clock = Clock.fixed(Instant.parse("2026-12-27T16:30:00Z"), ZoneOffset.UTC)
        assertEquals("2026-12-28", BeijingDate.today(clock))
    }

    @Test
    fun dateWithWeekdayFormatsChineseWeekday() {
        assertEquals("2026-12-27 星期日", DisplayFormat.dateWithWeekday("2026-12-27"))
        assertEquals("2027-01-01 星期五", DisplayFormat.dateWithWeekday("2027-01-01"))
        assertEquals("无效日期", DisplayFormat.dateWithWeekday("无效日期"))
    }

    @Test
    fun publishedAtConvertsUtcToBeijing() {
        assertEquals("12-27 08:30", DisplayFormat.publishedAt("2026-12-27T00:30:00Z"))
        assertEquals("12-28 00:30", DisplayFormat.publishedAt("2026-12-27T16:30:00+00:00"))
    }

    @Test
    fun publishedAtHandlesMissingOrMalformedValues() {
        assertEquals("时间未知", DisplayFormat.publishedAt(null))
        assertEquals("时间未知", DisplayFormat.publishedAt(""))
        assertEquals("2026-12-27 00:30", DisplayFormat.publishedAt("2026-12-27 00:30:00"))
    }

    @Test
    fun generatedAtTextConvertsToBeijing() {
        assertEquals("2026-12-27 08:30", DisplayFormat.generatedAtText("2026-12-27T00:30:00Z"))
        assertEquals("原始值", DisplayFormat.generatedAtText("原始值"))
    }

    @Test
    fun epochMillisFormatsInBeijing() {
        val millis = Instant.parse("2026-12-28T23:05:00Z").toEpochMilli()
        assertEquals("12-29 07:05", DisplayFormat.epochMillisToBeijingText(millis))
    }
}
