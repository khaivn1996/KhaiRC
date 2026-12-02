package com.khaiit.kremote.feature.tuya

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val TUYA_TIMER_ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
private val TIMER_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT)

data class TuyaTimerAction(val codes: List<String>, val on: Boolean) {
    init {
        require(codes.isNotEmpty() && codes.distinct().size == codes.size && codes.all { it in TuyaChannel.CODES })
    }
}

data class TuyaTimerDraft(
    val hour: Int,
    val minute: Int,
    val days: Set<DayOfWeek>,
    val oneShotDate: LocalDate?,
    val action: TuyaTimerAction
) {
    init {
        require(hour in 0..23 && minute in 0..59)
        require(days.isEmpty() == (oneShotDate != null))
    }

    fun loopsString(): String = (0..6).joinToString("") {
        if (DayOfWeek.of(if (it == 0) 7 else it) in days) "1" else "0"
    }

    fun timeString(): String = LocalTime.of(hour, minute).format(TIMER_TIME_FORMAT)
    fun dateString(): String? = oneShotDate?.format(DateTimeFormatter.BASIC_ISO_DATE)
}

data class TuyaTimer(
    val id: String,
    val draft: TuyaTimerDraft?,
    val enabled: Boolean,
    val ownedByApp: Boolean,
    val zone: ZoneId?
)

fun TuyaTimerDraft.matches(t: TuyaTimer): Boolean {
    val actual = t.draft ?: return false
    return t.enabled && t.zone == TUYA_TIMER_ZONE && hour == actual.hour && minute == actual.minute &&
        days == actual.days && oneShotDate == actual.oneShotDate &&
        action.on == actual.action.on && action.codes.toSet() == actual.action.codes.toSet()
}
