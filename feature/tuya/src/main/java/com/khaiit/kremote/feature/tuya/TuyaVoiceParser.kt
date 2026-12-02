package com.khaiit.kremote.feature.tuya

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.ZonedDateTime

sealed interface TuyaVoiceIntent {
    data class Immediate(val action: TuyaTimerAction) : TuyaVoiceIntent
    data class Schedule(val draft: TuyaTimerDraft) : TuyaVoiceIntent
    data object Unrecognized : TuyaVoiceIntent
}

object TuyaVoiceParser {
    private val marks = Regex("\\p{Mn}+")
    private val whitespace = Regex("\\s+")
    private val compactTime = Regex("(\\d{1,2})(?:[:h](\\d{1,2}))?")
    private val outletNames = listOf("mot", "hai", "ba", "bon", "nam")
    private val week = DayOfWeek.entries
    private val dayNames = listOf("hai", "ba", "tu", "nam", "sau", "bay")

    fun parse(text: String, labels: Map<String, String>, now: ZonedDateTime): TuyaVoiceIntent {
        val tokens = tokenize(text)
        val on = when (tokens.firstOrNull()) {
            "bat", "mo" -> true
            "tat", "ngat" -> false
            else -> return TuyaVoiceIntent.Unrecognized
        }
        val targetAndSchedule = tokens.drop(1)
        val targets = mutableMapOf<List<String>, Set<List<String>>>()
        fun target(words: List<String>, codes: List<String>) {
            targets[words] = targets[words].orEmpty() + setOf(codes)
        }
        val all = TuyaChannel.ALL.map { it.code }
        listOf("tat ca", "toan bo", "het").forEach { target(tokenize(it), all) }
        target(listOf("usb"), listOf(all.last()))
        outletNames.forEachIndexed { index, name ->
            listOf((index + 1).toString(), name).forEach { number ->
                target(listOf("o", number), listOf(all[index]))
                target(listOf("o", "cam", number), listOf(all[index]))
            }
        }
        labels.forEach { (code, label) ->
            val words = tokenize(label)
            if (code in TuyaChannel.CODES && words.isNotEmpty()) target(words, listOf(code))
        }
        // Reject a label that also reads as another target followed by a schedule.
        val phrase = targets.keys.filter { words ->
            targetAndSchedule.take(words.size) == words &&
                targetAndSchedule.getOrNull(words.size) in setOf(null, "luc", "sau")
        }.singleOrNull() ?: return TuyaVoiceIntent.Unrecognized
        val codes = targets.getValue(phrase).singleOrNull() ?: return TuyaVoiceIntent.Unrecognized
        val action = TuyaTimerAction(codes, on)
        val rest = targetAndSchedule.drop(phrase.size)
        val vietnamNow = now.withZoneSameInstant(TUYA_TIMER_ZONE)
        return when (rest.firstOrNull()) {
            null -> TuyaVoiceIntent.Immediate(action)
            "luc" -> absolute(rest.drop(1), vietnamNow, action)
            "sau" -> relative(rest, vietnamNow, action)
            else -> TuyaVoiceIntent.Unrecognized
        }
    }

    private fun relative(tokens: List<String>, now: ZonedDateTime, action: TuyaTimerAction): TuyaVoiceIntent {
        if (tokens.size != 3) return TuyaVoiceIntent.Unrecognized
        val value = tokens[1].toIntOrNull()?.takeIf { it in 1..1440 } ?: return TuyaVoiceIntent.Unrecognized
        val minutes = when (tokens[2]) {
            "phut" -> value
            "tieng", "gio" -> value * 60
            else -> return TuyaVoiceIntent.Unrecognized
        }
        if (minutes > 1440) return TuyaVoiceIntent.Unrecognized
        val target = now.plusMinutes(minutes.toLong())
        val rounded = if (target.second != 0 || target.nano != 0) target.plusMinutes(1) else target
        return TuyaVoiceIntent.Schedule(TuyaTimerDraft(
            rounded.hour, rounded.minute, emptySet(), rounded.toLocalDate(), action
        ))
    }

    private fun absolute(tokens: List<String>, now: ZonedDateTime, action: TuyaTimerAction): TuyaVoiceIntent {
        val time = compactTime.matchEntire(tokens.firstOrNull().orEmpty()) ?: return TuyaVoiceIntent.Unrecognized
        var hour = time.groupValues[1].toInt()
        var minute = time.groupValues[2].toIntOrNull() ?: 0
        var rest = tokens.drop(1)
        if (time.groupValues[2].isEmpty()) {
            if (rest.firstOrNull() != "gio") return TuyaVoiceIntent.Unrecognized
            rest = rest.drop(1)
            val spokenMinute = rest.firstOrNull()
            if (spokenMinute == "ruoi" || spokenMinute?.toIntOrNull() != null) {
                minute = if (spokenMinute == "ruoi") 30 else spokenMinute!!.toInt()
                rest = rest.drop(1)
            }
        }
        if (hour !in 0..23 || minute !in 0..59) return TuyaVoiceIntent.Unrecognized
        val period = rest.firstOrNull()
        val afternoonHour = if (hour in 1..11) hour + 12 else hour
        hour = when (period) {
            "sang" -> if (hour == 12) 0 else hour.takeIf { it in 0..11 }
            "trua" -> if (hour in 1..2) hour + 12 else hour.takeIf { it in 11..14 }
            "chieu" -> afternoonHour.takeIf { it in 12..19 }
            "toi" -> afternoonHour.takeIf { it in 17..23 }
            "dem" -> when (hour) {
                12 -> 0
                in 9..11 -> hour + 12
                in 0..5, in 21..23 -> hour
                else -> null
            }
            else -> hour
        } ?: return TuyaVoiceIntent.Unrecognized
        if (period in setOf("sang", "trua", "chieu", "toi", "dem")) rest = rest.drop(1)
        val days = when (rest.joinToString(" ")) {
            "" -> emptySet()
            "moi ngay", "hang ngay" -> week.toSet()
            "ngay thuong" -> week.take(5).toSet()
            "cuoi tuan" -> week.takeLast(2).toSet()
            "chu nhat" -> setOf(DayOfWeek.SUNDAY)
            else -> {
                val day = dayNames.indexOf(rest.getOrNull(1))
                if (rest.size != 2 || rest[0] != "thu" || day < 0) return TuyaVoiceIntent.Unrecognized
                setOf(week[day])
            }
        }
        val date = if (days.isEmpty()) nextTimerDate(now, hour, minute) else null
        return TuyaVoiceIntent.Schedule(TuyaTimerDraft(hour, minute, days, date, action))
    }

    private fun tokenize(text: String): List<String> =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(marks, "").replace('đ', 'd').trim().split(whitespace).filter(String::isNotEmpty)
}
