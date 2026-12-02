package com.khaiit.kremote.feature.tuya

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TuyaTimerTest {
    @Test fun confirmsTimerOnlyWhenTheReportedTimezoneMatches() {
        val draft = TuyaTimerDraft(
            hour = 18,
            minute = 0,
            days = emptySet(),
            oneShotDate = LocalDate.of(2026, 12, 2),
            action = TuyaTimerAction(listOf("switch_6"), on = false)
        )
        val timer = TuyaTimer("test_timer", draft, enabled = true, ownedByApp = true, zone = TUYA_TIMER_ZONE)

        assertTrue(draft.matches(timer))
        assertFalse(draft.matches(timer.copy(zone = ZoneId.of("Asia/Singapore"))))
        assertFalse(draft.matches(timer.copy(zone = null)))
    }
}
