package com.khaiit.kremote.feature.tuya

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZonedDateTime

class TuyaVoiceParserTest {
    private val now = ZonedDateTime.of(2026, 12, 2, 10, 0, 0, 0, TUYA_TIMER_ZONE)

    @Test fun rejectsHoursThatContradictTheSpokenPeriod() {
        val phrases = listOf("18 giờ sáng", "20 giờ trưa", "23 giờ chiều", "7 giờ đêm", "12 giờ tối")
        phrases.forEach { time ->
            val command = "tắt USB lúc " + time + " mỗi ngày"
            assertEquals(command, TuyaVoiceIntent.Unrecognized, TuyaVoiceParser.parse(command, emptyMap(), now))
        }
    }

    @Test fun acceptsEquivalentEveningTimes() {
        val spoken = TuyaVoiceParser.parse("tắt USB lúc 7 giờ tối mỗi ngày", emptyMap(), now)
        val compact = TuyaVoiceParser.parse("tắt USB lúc 19:00 tối mỗi ngày", emptyMap(), now)
        assertEquals(19, (spoken as TuyaVoiceIntent.Schedule).draft.hour)
        assertEquals(spoken, compact)
    }
}
