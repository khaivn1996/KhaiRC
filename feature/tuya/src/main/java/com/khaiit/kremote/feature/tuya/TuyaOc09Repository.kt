package com.khaiit.kremote.feature.tuya

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

interface TuyaOc09Repository {
    suspend fun readStatus(credentials: TuyaCredentials): Map<String, Boolean>
    suspend fun setPower(credentials: TuyaCredentials, code: String, enabled: Boolean)
    /** One POST carrying six independent OC09 switch commands; not a Tuya master DP. */
    suspend fun setAllPower(credentials: TuyaCredentials, enabled: Boolean)
    fun clearSession()
}

interface TuyaTimerRepository {
    suspend fun listTimers(credentials: TuyaCredentials): List<TuyaTimer>
    suspend fun addTimer(credentials: TuyaCredentials, draft: TuyaTimerDraft): String
    suspend fun deleteTimer(credentials: TuyaCredentials, id: String)
}

/** Cloud-only, Singapore region, no private API bridge. */
class TuyaCloudOc09Repository : TuyaOc09Repository, TuyaTimerRepository {
    private val auth = TuyaAuthManager()

    override fun clearSession() = auth.invalidate()

    override suspend fun readStatus(credentials: TuyaCredentials): Map<String, Boolean> {
        val config = credentials.validated()
        val path = "/v1.0/iot-03/devices/${config.deviceId}/status"
        val result = authenticated(config, retryReadOnly = true) { token ->
            perform(config, "GET", path, null, token)
        }.getJSONArray("result")
        val states = mutableMapOf<String, Boolean>()
        for (i in 0 until result.length()) {
            val entry = result.getJSONObject(i)
            val code = entry.optString("code")
            if (code in TuyaChannel.CODES) {
                val raw = entry.get("value")
                check(raw is Boolean) { "Tuya trả trạng thái không phải Boolean cho $code" }
                states[code] = raw
            }
        }
        check(TuyaChannel.CODES.all(states::containsKey)) { "Tuya chưa trả đủ trạng thái 6 kênh OC09" }
        return states
    }

    override suspend fun setPower(credentials: TuyaCredentials, code: String, enabled: Boolean) {
        require(code in TuyaChannel.CODES) { "Mã công tắc OC09 không được hỗ trợ" }
        sendPowerCommands(credentials, listOf(code), enabled)
    }

    override suspend fun setAllPower(credentials: TuyaCredentials, enabled: Boolean) {
        // Six-switch batch was verified on the physical OC09 via Tuya API Explorer.
        sendPowerCommands(credentials, TuyaChannel.ALL.map { it.code }, enabled)
    }

    private suspend fun sendPowerCommands(
        credentials: TuyaCredentials,
        codes: List<String>,
        enabled: Boolean
    ) {
        require(codes.isNotEmpty() && codes.distinct().size == codes.size && codes.all { it in TuyaChannel.CODES })
        val config = credentials.validated()
        val path = "/v1.0/iot-03/devices/${config.deviceId}/commands"
        val commands = JSONArray()
        codes.forEach { code -> commands.put(JSONObject().put("code", code).put("value", enabled)) }
        val body = JSONObject().put("commands", commands).toString().toByteArray(Charsets.UTF_8)
        val result = authenticated(config, retryReadOnly = false) { token ->
            perform(config, "POST", path, body, token)
        }
        check(result.optBoolean("result", false)) { "Tuya không xác nhận tiếp nhận lệnh" }
    }

    override suspend fun listTimers(credentials: TuyaCredentials): List<TuyaTimer> {
        val config = credentials.validated()
        val path = "/v2.0/cloud/timer/device/${config.deviceId}"
        val result = authenticated(config, retryReadOnly = true) { token ->
            perform(config, "GET", path, null, token)
        }.getJSONArray("result")
        return List(result.length()) { index ->
            val item = result.getJSONObject(index)
            TuyaTimer(
                id = checkedTimerId(item.get("timer_id")),
                draft = parseTimerDraft(item),
                enabled = item.getBoolean("enable"),
                ownedByApp = item.opt("alias_name") == TIMER_ALIAS,
                zone = runCatching { ZoneId.of(item.getString("timezone_id")) }.getOrNull()
            )
        }
    }

    override suspend fun addTimer(credentials: TuyaCredentials, draft: TuyaTimerDraft): String {
        val config = credentials.validated()
        val path = "/v2.0/cloud/timer/device/${config.deviceId}"
        val functions = JSONArray()
        draft.action.codes.forEach { code ->
            functions.put(JSONObject().put("code", code).put("value", draft.action.on))
        }
        val body = JSONObject().put("alias_name", TIMER_ALIAS)
            .put("time", draft.timeString())
            .put("timezone_id", TUYA_TIMER_ZONE.id)
            .put("functions", functions)
        val date = draft.dateString()
        if (date != null) body.put("date", date) else body.put("loops", draft.loopsString())
        val result = authenticated(config, retryReadOnly = false) { token ->
            perform(config, "POST", path, body.toString().toByteArray(Charsets.UTF_8), token)
        }.getJSONObject("result")
        return checkedTimerId(result.get("timer_id"))
    }

    override suspend fun deleteTimer(credentials: TuyaCredentials, id: String) {
        val config = credentials.validated()
        val path = "/v2.0/cloud/timer/device/${config.deviceId}/batch?timer_ids=${checkedTimerId(id)}"
        val result = authenticated(config, retryReadOnly = false) { token ->
            perform(config, "DELETE", path, null, token)
        }
        check(result.opt("result") == true) { "Tuya không xác nhận tiếp nhận yêu cầu xóa lịch" }
    }

    private fun parseTimerDraft(item: JSONObject): TuyaTimerDraft? = runCatching {
        val time = LocalTime.parse(item.getString("time"))
        val loops = item.getString("loops")
        require(loops.length == 7 && loops.all { it == '0' || it == '1' })
        val days = loops.indices.filter { loops[it] == '1' }
            .map { DayOfWeek.of(if (it == 0) 7 else it) }.toSet()
        val date = if (days.isEmpty()) {
            LocalDate.parse(item.getString("date"), DateTimeFormatter.BASIC_ISO_DATE)
        } else null
        val functions = item.getJSONArray("functions")
        val commands = List(functions.length()) { index -> functions.getJSONObject(index) }
        val on = commands.first().get("value") as Boolean
        require(commands.all { it.get("value") == on })
        val action = TuyaTimerAction(commands.map { it.getString("code") }, on)
        TuyaTimerDraft(time.hour, time.minute, days, date, action)
    }.getOrNull()

    private fun checkedTimerId(value: Any): String {
        check(value is String && TIMER_ID.matches(value)) { "Tuya trả mã lịch không hợp lệ" }
        return value
    }

    private suspend fun <T> authenticated(
        config: TuyaCredentials,
        retryReadOnly: Boolean,
        request: suspend (String) -> T
    ): T = TuyaTokenRecovery.call(
        retryReadOnly = retryReadOnly,
        getToken = { auth.token(config) { path -> perform(config, "GET", path, null, null) } },
        clearToken = auth::invalidate,
        request = request
    )

    private suspend fun perform(
        config: TuyaCredentials,
        method: String,
        pathAndQuery: String,
        body: ByteArray?,
        token: String?
    ): JSONObject = withContext(Dispatchers.IO) {
        val payload = body ?: byteArrayOf()
        val timestamp = System.currentTimeMillis().toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val signature = TuyaRequestSigner.sign(
            clientId = config.clientId,
            clientSecret = config.clientSecret,
            method = method,
            pathAndQuery = pathAndQuery,
            body = payload,
            timestamp = timestamp,
            nonce = nonce,
            accessToken = token
        )
        val connection = (URL(BASE_URL + pathAndQuery).openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = method
            connection.connectTimeout = 12_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("client_id", config.clientId)
            connection.setRequestProperty("sign", signature)
            connection.setRequestProperty("sign_method", "HMAC-SHA256")
            connection.setRequestProperty("t", timestamp)
            connection.setRequestProperty("nonce", nonce)
            connection.setRequestProperty("Accept", "application/json")
            token?.let { connection.setRequestProperty("access_token", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(payload) }
            }
            val status = connection.responseCode
            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val json = runCatching { JSONObject(response) }.getOrElse {
                throw IOException("Tuya HTTP $status: phản hồi không hợp lệ")
            }
            if (status !in 200..299 || !json.optBoolean("success", false)) {
                val code = json.opt("code")?.toString() ?: status.toString()
                val message = json.optString("msg", "Tuya API không thành công").take(140)
                if (token != null && TuyaTokenRecovery.isTokenErrorCode(code)) {
                    throw TuyaTokenRejectedException(code, message)
                }
                throw IOException("Tuya $code: $message")
            }
            json
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMER_ALIAS = "KhaiRC"
        val TIMER_ID = Regex("[A-Za-z0-9_-]{1,64}")
        const val BASE_URL = "https://openapi-sg.iotbing.com"
    }
}
