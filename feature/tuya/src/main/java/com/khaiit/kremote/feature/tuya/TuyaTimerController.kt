package com.khaiit.kremote.feature.tuya

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.khaiit.kremote.core.ui.text.UiText
import com.khaiit.kremote.core.ui.text.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.ZonedDateTime

data class TuyaTimerState(
    val timers: List<TuyaTimer>? = null,
    val busy: Boolean = false,
    val needsRefresh: Boolean = false,
    val message: UiText? = null
)

class TuyaTimerController(
    private val configStore: TuyaConfigStore,
    private val repository: TuyaTimerRepository,
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now(TUYA_TIMER_ZONE) }
) {
    private val mutex = Mutex()
    var state by mutableStateOf(TuyaTimerState())
        private set

    internal fun now(): ZonedDateTime = clock().withZoneSameInstant(TUYA_TIMER_ZONE)

    suspend fun refresh() = runOperation {
        val timers = repository.listTimers(it)
        state = state.copy(timers = timers, needsRefresh = false)
    }

    suspend fun add(draft: TuyaTimerDraft) = changeTimer(R.string.tuya_timer_added) { credentials ->
        val date = draft.oneShotDate
        if (date != null && !date.atTime(draft.hour, draft.minute).atZone(TUYA_TIMER_ZONE).isAfter(now())) {
            state = state.copy(message = uiText(R.string.tuya_timer_in_past))
            return@changeTimer null
        }
        val id = repository.addTimer(credentials, draft)
        val added: (List<TuyaTimer>) -> Boolean = { timers -> timers.any { it.id == id && draft.matches(it) } }
        added
    }

    suspend fun delete(id: String) = changeTimer(R.string.tuya_timer_deleted) { credentials ->
        repository.deleteTimer(credentials, id)
        val removed: (List<TuyaTimer>) -> Boolean = { timers -> timers.none { it.id == id } }
        removed
    }

    private suspend fun changeTimer(
        successMessage: Int,
        send: suspend (TuyaCredentials) -> ((List<TuyaTimer>) -> Boolean)?
    ) {
        if (state.needsRefresh && !state.busy) {
            state = state.copy(message = uiText(R.string.tuya_timer_refresh_first))
            return
        }
        runOperation { credentials ->
            try {
                val confirmed = send(credentials) ?: return@runOperation
                repeat(4) { attempt ->
                    val timers = repository.listTimers(credentials)
                    if (confirmed(timers)) {
                        state = state.copy(timers = timers, message = uiText(successMessage))
                        return@runOperation
                    }
                    if (attempt < 3) delay(500L * (attempt + 1))
                }
                markUnconfirmed()
            } catch (e: CancellationException) {
                markUnconfirmed()
                throw e
            } catch (_: Exception) {
                markUnconfirmed()
            }
        }
    }

    private suspend fun runOperation(operation: suspend (TuyaCredentials) -> Unit) {
        if (!mutex.tryLock()) {
            state = state.copy(message = uiText(R.string.tuya_timer_busy))
            return
        }
        state = state.copy(busy = true, message = null)
        try {
            val credentials = withContext(Dispatchers.IO) { configStore.load() }
            if (credentials == null) {
                state = state.copy(timers = null, message = uiText(R.string.tuya_not_configured))
                return
            }
            operation(credentials)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state = state.copy(timers = null, message = uiText(R.string.tuya_timer_read_failed))
        } finally {
            state = state.copy(busy = false)
            mutex.unlock()
        }
    }

    private fun markUnconfirmed() {
        state = state.copy(timers = null, needsRefresh = true, message = uiText(R.string.tuya_timer_unconfirmed))
    }
}

internal fun nextTimerDate(now: ZonedDateTime, hour: Int, minute: Int) =
    if (LocalTime.of(hour, minute).isAfter(now.toLocalTime())) now.toLocalDate() else now.toLocalDate().plusDays(1)
