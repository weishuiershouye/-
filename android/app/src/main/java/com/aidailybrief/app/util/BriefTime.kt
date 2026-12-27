package com.aidailybrief.app.util

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** 所有“今天”的判断都按北京时间，不依赖手机时区。 */
object BeijingDate {
    val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    fun today(clock: Clock = Clock.system(ZONE)): String =
        LocalDate.now(clock.withZone(ZONE)).toString()

    fun todayLocalDate(clock: Clock = Clock.system(ZONE)): LocalDate =
        LocalDate.now(clock.withZone(ZONE))
}

object DisplayFormat {
    private val WEEKDAYS = arrayOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")

    /** 输入 YYYY-MM-DD，输出“2026-12-27 星期日”；异常输入原样返回。 */
    fun dateWithWeekday(date: String): String {
        val parsed = runCatching { LocalDate.parse(date) }.getOrNull() ?: return date
        return "$date ${WEEKDAYS[parsed.dayOfWeek.value - 1]}"
    }

    /** 发布时间统一显示为北京时间 MM-dd HH:mm；空值或无法解析时明确显示“时间未知”。 */
    fun publishedAt(raw: String?): String {
        if (raw.isNullOrBlank()) return "时间未知"
        return try {
            val time = OffsetDateTime.parse(raw).atZoneSameInstant(BeijingDate.ZONE)
            time.format(DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA))
        } catch (_: DateTimeParseException) {
            raw.take(16)
        }
    }

    fun epochMillisToBeijingText(epochMillis: Long): String {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(BeijingDate.ZONE)
        return zdt.format(DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA))
    }

    fun generatedAtText(iso: String): String =
        runCatching {
            OffsetDateTime.parse(iso).atZoneSameInstant(BeijingDate.ZONE)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA))
        }.getOrDefault(iso)
}

/** 提醒时间计算，纯 Java 时间 API，便于 JVM 单元测试。 */
object ReminderTime {
    fun nextTriggerMillis(
        hour: Int,
        minute: Int,
        now: ZonedDateTime = ZonedDateTime.now(),
        zone: ZoneId = BeijingDate.ZONE,
    ): Long {
        val localNow = now.withZoneSameInstant(zone)
        var candidate = localNow.toLocalDate()
            .atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            .atZone(zone)
            .withSecond(0)
            .withNano(0)
        if (!candidate.isAfter(localNow)) {
            candidate = candidate.plusDays(1)
        }
        return candidate.toInstant().toEpochMilli()
    }
}
