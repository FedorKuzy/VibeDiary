package ru.mesh.expressive.data.repository

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import ru.mesh.expressive.data.local.CdzCookieJar
import ru.mesh.expressive.data.local.CdzSessionBootstrap
import ru.mesh.expressive.data.local.CookieJarStore
import ru.mesh.expressive.data.local.SessionManager
import java.util.Base64
import java.util.concurrent.TimeUnit

data class CdzAttemptInfoView(
    val scoreText: String? = null,
    val durationText: String? = null,
    val completedAt: String? = null,
    val attemptNum: Int? = null,
    val amountCorrect: Int? = null,
    val amountPartiallyCorrect: Int? = null,
    val amountWrong: Int? = null,
    val amountMissed: Int? = null,
    val amountWaiting: Int? = null
)

data class CdzResultTaskView(
    val number: Int,
    val status: String? = null,
    val scoreText: String? = null,
    val awaitingReview: Boolean = false,
    val question: JSONArray = JSONArray(),
    val answer: JSONObject = JSONObject(),
    val userAnswer: JSONObject? = null,
    val feedback: JSONObject? = null,
    val feedbackText: String = ""
)

data class CdzResultData(
    val info: CdzAttemptInfoView? = null,
    val tasks: List<CdzResultTaskView> = emptyList()
)

class CdzResultException(message: String) : Exception(message)

/**
 * Read-only просмотр сохранённого результата ЦДЗ.
 *
 * Никаких `start-attempt`, отправки ответов или `complete_attempt` здесь нет:
 * только refresh сессии и GET готового результата.
 */
class CdzResultRepository(
    context: Context,
    private val sessionManager: SessionManager
) {

    private val appContext = context.applicationContext
    private val gson: Gson = GsonBuilder().setLenient().create()

    /**
     * Отдельный клиент без logging-интерсептора: URL результата содержит
     * длинные numeric id попытки, их нельзя писать в журнал.
     */
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val api by lazy {
        Retrofit.Builder()
            .baseUrl("$BASE/")
            .client(httpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(CdzReadApi::class.java)
    }

    suspend fun load(resultUrl: String): CdzResultData = withContext(Dispatchers.IO) {
        val ref = CdzResultUrl.parse(resultUrl)
            ?: throw CdzResultException("Ссылка не является результатом попытки ЦДЗ.")

        val jar = CookieJarStore.collect(appContext, sessionManager).toMutableMap()
        if (jar.isEmpty()) {
            seedJarFromAuthToken(jar)
        }
        if (jar.isEmpty()) {
            throw CdzResultException("Нет cookie-сессии МЭШ. Войдите заново через QR или cookie.")
        }

        var auth = establishSession(jar, resultUrl)
            ?: throw CdzResultException("Не удалось обновить сессию uchebnik.mos.ru.")

        var response = api.resultRaw(
            challenge = ref.challenge,
            attempt = ref.attempt,
            headers = headers(auth, resultUrl, jar)
        )

        var rawBody = if (response.isSuccessful) {
            response.body()?.string().orEmpty()
        } else {
            ""
        }

        if (response.code() == 401 || response.code() == 403 || (response.isSuccessful && isHtmlResponse(rawBody))) {
            if (!response.isSuccessful) {
                response.errorBody()?.close()
            }
            jar.remove("Session-Id-External")
            jar.remove("Session-Eom-Profile")
            auth = establishSession(jar, resultUrl)
                ?: throw CdzResultException("Сессия uchebnik.mos.ru истекла. Войдите заново.")
            response = api.resultRaw(
                challenge = ref.challenge,
                attempt = ref.attempt,
                headers = headers(auth, resultUrl, jar)
            )
            rawBody = if (response.isSuccessful) {
                response.body()?.string().orEmpty()
            } else {
                ""
            }
        }

        val shouldRetry = (!response.isSuccessful && isRetryableHttpCode(response.code())) ||
            (response.isSuccessful && rawBody.isBlank())
        if (shouldRetry) {
            if (!response.isSuccessful) {
                response.errorBody()?.close()
            }
            delay(RETRY_DELAY_MS)
            response = api.resultRaw(
                challenge = ref.challenge,
                attempt = ref.attempt,
                headers = headers(auth, resultUrl, jar)
            )
            rawBody = if (response.isSuccessful) {
                response.body()?.string().orEmpty()
            } else {
                ""
            }
        }

        persistCookies(jar)
        if (!response.isSuccessful) {
            val errSnippet = runCatching { response.errorBody()?.string().orEmpty() }.getOrDefault("")
            if (isHtmlResponse(errSnippet)) {
                throw CdzResultException(HTML_SESSION_EXPIRED_MESSAGE)
            }
            throw CdzResultException("Не удалось загрузить результат (HTTP ${response.code()}).")
        }
        if (rawBody.isBlank()) {
            throw CdzResultException("Сервер не вернул результат попытки.")
        }
        parseResultJson(rawBody)
    }

    private fun seedJarFromAuthToken(jar: MutableMap<String, String>) {
        val token = sessionManager.authToken
            ?.removePrefix("Bearer ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return
        val region = runCatching { sessionManager.getActiveRegion() }.getOrNull()
        CookieJarStore.mergeWebLoginCookies(
            cookies = jar,
            token = token,
            isCollege = region?.isCollege == true,
            studentPersonId = sessionManager.cachedProfile?.contingentGuid
        )
        jar.putIfAbsent("auth_token", token)
    }

    private data class SessionAuth(
        val token: String,
        val userId: String,
        val profileId: String,
        val profileJson: String
    )

    private data class RefreshResult(val token: String?, val profileId: String?)

    private suspend fun establishSession(
        jar: MutableMap<String, String>,
        referer: String
    ): SessionAuth? {
        var token: String? = null
        var profileIdOverride: String? = null

        if (CdzCookieJar.hasSessionCookies(jar)) {
            val refreshed = refreshOnce(jar, referer)
            token = refreshed?.token
            profileIdOverride = refreshed?.profileId
        }

        if (token.isNullOrBlank()) {
            jar.remove("Session-Id-External")
            jar.remove("Session-Eom-Profile")
            val region = ru.mesh.expressive.data.remote.RegionRegistry.currentRegion
            val boot = CdzSessionBootstrap.bootstrap(
                cookies = jar,
                client = httpClient,
                schoolBaseUrl = region.authBaseUrl.ifBlank { "https://school.mos.ru" }.trimEnd('/'),
                rgn = region.rgn.takeIf { it > 0 }?.toString() ?: "77"
            )
            if (boot != null) {
                jar.putAll(boot.cookies)
                token = boot.token
                // После SSO всё равно обновляем 15-минутный EOM-токен: так
                // появляется актуальный profileId, даже если callback уже дал JWT.
                val refreshed = refreshOnce(jar, referer)
                val refreshedToken = refreshed?.token
                if (!refreshedToken.isNullOrBlank()) token = refreshedToken
                val refreshedProfile = refreshed?.profileId
                if (!refreshedProfile.isNullOrBlank()) profileIdOverride = refreshedProfile
            }
        }

        if (token.isNullOrBlank()) {
            val refreshed = refreshOnce(jar, referer)
            token = refreshed?.token
            profileIdOverride = refreshed?.profileId
        }

        persistCookies(jar)
        val accessToken = token?.takeIf { it.isNotBlank() } ?: return null
        val claims = claimsOf(accessToken)
        val userId = claims.string("usr").ifBlank { claims.string("sub") }
        val profiles = profilesOf(claims)
        val preferredId = profileIdOverride?.takeIf { it.isNotBlank() }
        val profile = if (preferredId != null) {
            profiles.firstOrNull { it.string("id") == preferredId }
                ?: profiles.firstOrNull { it.string("type") == "student" }
                ?: profiles.firstOrNull()
        } else {
            profiles.firstOrNull { it.string("type") == "student" }
                ?: profiles.firstOrNull()
        }
        val profileId = preferredId ?: profile?.string("id").orEmpty()
        val profileJson = CdzSessionBootstrap.profileHeaderJson(profile, profileId)
        return SessionAuth(
            token = accessToken,
            userId = userId,
            profileId = profileId,
            profileJson = profileJson
        )
    }

    private suspend fun refreshOnce(
        jar: MutableMap<String, String>,
        referer: String
    ): RefreshResult? {
        val refreshHeaders = buildMap {
            put("User-Agent", UA)
            put("Accept", "application/json;charset=UTF-8")
            put("Content-Type", "application/json")
            put("X-Mes-Subsystem", "testw")
            put("Origin", BASE)
            put("Referer", referer)
            if (jar.isNotEmpty()) put("Cookie", CdzCookieJar.header(jar))
        }
        val response = api.refresh(
            headers = refreshHeaders,
            body = "null".toRequestBody("application/json".toMediaType())
        )
        CdzCookieJar.store(response.headers().values("Set-Cookie"), jar)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            return null
        }
        val raw = response.body()?.string().orEmpty()
        val payload = parseRefreshPayload(raw)
        val token = payload?.accessTokenEom?.takeIf { it.isNotBlank() }
        return RefreshResult(token, payload?.profileId)
    }

    private fun persistCookies(jar: Map<String, String>) {
        if (jar.isNotEmpty()) {
            sessionManager.authCookies = gson.toJson(jar)
        }
    }

    private fun headers(
        auth: SessionAuth,
        referer: String,
        jar: Map<String, String>
    ): Map<String, String> = buildMap {
        put("User-Agent", UA)
        put("Accept", "application/json;charset=UTF-8")
        put("Content-Type", "application/json")
        put("User-Id", auth.userId)
        put("Profile-Id", auth.profileId)
        put("Profile", auth.profileJson)
        put("Authorization", "Bearer ${auth.token}")
        put("X-Mes-Subsystem", "testw")
        put("Origin", BASE)
        put("Referer", referer)
        if (jar.isNotEmpty()) put("Cookie", CdzCookieJar.header(jar))
    }

    private fun parseRefreshPayload(raw: String): CdzRefreshPayload? {
        val text = raw.trim()
        if (text.isBlank()) return null
        if (looksLikeJwt(text)) return CdzRefreshPayload(accessTokenEom = text)
        return runCatching {
            val element = JsonParser.parseString(text)
            when {
                element.isJsonPrimitive && element.asJsonPrimitive.isString -> {
                    val value = element.asString.trim()
                    if (looksLikeJwt(value)) CdzRefreshPayload(accessTokenEom = value) else null
                }
                element.isJsonObject -> gson.fromJson(element, CdzRefreshPayload::class.java)
                else -> null
            }
        }.getOrNull()
    }

    private fun claimsOf(token: String): JsonObject {
        val part = token.substringAfter('.', "").substringBefore('.')
        if (part.isBlank()) return JsonObject()
        val padded = part + "=".repeat((4 - part.length % 4) % 4)
        return runCatching {
            val json = String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            JsonParser.parseString(json).asJsonObject
        }.getOrDefault(JsonObject())
    }

    private fun profilesOf(claims: JsonObject): List<JsonObject> {
        val profiles = runCatching { claims.getAsJsonArray("prf") }.getOrNull()
            ?: return emptyList()
        return profiles.mapNotNull { profile ->
            if (profile.isJsonObject) profile.asJsonObject else null
        }
    }

    private fun JsonObject.string(key: String): String {
        val value = get(key) ?: return ""
        return if (value.isJsonPrimitive && value.asJsonPrimitive.isString) {
            value.asString.trim()
        } else {
            ""
        }
    }

    private fun looksLikeJwt(value: String): Boolean =
        value.count { it == '.' } == 2 && value.length > 40

    companion object {
        private const val BASE = "https://uchebnik.mos.ru"
        private val UA: String
            get() = ru.mesh.expressive.data.remote.MeshAntiFraudGuard.browserUserAgent
        private const val RETRY_DELAY_MS = 700L
        internal const val HTML_SESSION_EXPIRED_MESSAGE =
            "Сессия МЭШ истекла или сервер вернул страницу входа. Попробуйте открыть в браузере."

        private val FEEDBACK_STATUSES = setOf(
            "CORRECT", "INCORRECT", "PARTIALLY_CORRECT", "AWAIT_FOR_REVIEW"
        )
        private val FEEDBACK_TEXT_KEYS = listOf(
            "comment", "teacher_comment", "feedback", "message", "description", "text"
        )

        fun isRetryableHttpCode(code: Int): Boolean =
            code == 202 || code == 404 || code == 429 || code in 500..599

        fun isHtmlResponse(raw: String): Boolean {
            val trimmed = raw.trimStart()
            return trimmed.startsWith("<")
        }

        fun parseResultJson(rawJson: String): CdzResultData {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) {
                throw CdzResultException("Сервер вернул пустой ответ при загрузке результата.")
            }
            if (isHtmlResponse(trimmed)) {
                throw CdzResultException(HTML_SESSION_EXPIRED_MESSAGE)
            }

            if (trimmed.startsWith("[")) {
                val rootArray = runCatching { JSONArray(trimmed) }.getOrElse {
                    throw CdzResultException("Некорректный формат ответа сервера при загрузке результата.")
                }
                val indexedTasks = extractTasksFromArray(rootArray)
                return CdzResultData(
                    info = null,
                    tasks = sortAndMapTasks(indexedTasks)
                )
            }

            val root = runCatching { JSONObject(trimmed) }.getOrElse {
                throw CdzResultException("Некорректный формат ответа сервера при загрузке результата.")
            }

            val infoObj = root.optJSONObject("attempt_info") ?: root.optJSONObject("attemptInfo")
            val info = infoObj?.let(::parseAttemptInfo)

            val indexedTasks = mutableListOf<IndexedTaskJson>()
            val resultsVal = root.opt("results")
            when (resultsVal) {
                is JSONArray -> indexedTasks += extractTasksFromArray(resultsVal)
                is JSONObject -> indexedTasks += extractTasksFromObject(resultsVal, groupIndex = 0)
            }

            if (indexedTasks.isEmpty()) {
                val topTasks = root.optJSONArray("tasks") ?: root.optJSONArray("challenge_tasks")
                if (topTasks != null) {
                    indexedTasks += extractTasksFromArray(topTasks)
                }
            }

            if (info == null && indexedTasks.isEmpty()) {
                val errMsg = root.safeString("message")
                    ?: root.safeString("error")
                    ?: root.safeString("detail")
                if (!errMsg.isNullOrBlank()) {
                    throw CdzResultException("Сервер вернул ошибку: $errMsg")
                }
            }

            return CdzResultData(
                info = info,
                tasks = sortAndMapTasks(indexedTasks)
            )
        }

        private data class IndexedTaskJson(
            val groupOrder: Int,
            val groupIndex: Int,
            val taskOrder: Int,
            val taskIndex: Int,
            val task: JSONObject
        )

        private fun extractTasksFromArray(array: JSONArray): List<IndexedTaskJson> {
            val out = mutableListOf<IndexedTaskJson>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                out += extractTasksFromObject(item, groupIndex = i)
            }
            return out
        }

        private fun extractTasksFromObject(obj: JSONObject, groupIndex: Int): List<IndexedTaskJson> {
            val nestedTasks = obj.optJSONArray("challenge_tasks") ?: obj.optJSONArray("tasks")
            if (nestedTasks != null) {
                val groupOrder = obj.safeInt("test_group_num")
                    ?: obj.safeInt("group_num")
                    ?: groupIndex
                val out = mutableListOf<IndexedTaskJson>()
                for (j in 0 until nestedTasks.length()) {
                    val taskObj = nestedTasks.optJSONObject(j) ?: continue
                    if (isValidTaskObject(taskObj)) {
                        out += IndexedTaskJson(
                            groupOrder = groupOrder,
                            groupIndex = groupIndex,
                            taskOrder = taskObj.safeInt("task_order") ?: j,
                            taskIndex = j,
                            task = taskObj
                        )
                    }
                }
                return out
            }
            if (isValidTaskObject(obj)) {
                return listOf(
                    IndexedTaskJson(
                        groupOrder = 0,
                        groupIndex = 0,
                        taskOrder = obj.safeInt("task_order") ?: groupIndex,
                        taskIndex = groupIndex,
                        task = obj
                    )
                )
            }
            return emptyList()
        }

        private fun isValidTaskObject(task: JSONObject): Boolean {
            val numericId = task.safeLong("id")
            if (numericId != null) {
                if (numericId > 0L) return true
                // Explicit non-positive id: only accept if it still carries real task payload
                return task.has("question_elements") || task.has("answer")
            }
            val stringId = task.safeString("id")
            if (!stringId.isNullOrBlank()) return true
            return task.has("question_elements") ||
                task.has("answer") ||
                task.has("user_answer") ||
                task.has("answer_feedback")
        }

        private fun sortAndMapTasks(indexed: List<IndexedTaskJson>): List<CdzResultTaskView> =
            indexed
                .sortedWith(
                    compareBy(
                        { it.groupOrder },
                        { it.groupIndex },
                        { it.taskOrder },
                        { it.taskIndex }
                    )
                )
                .mapIndexed { index, entry -> parseTaskView(index + 1, entry.task) }

        private fun parseAttemptInfo(info: JSONObject): CdzAttemptInfoView =
            CdzAttemptInfoView(
                scoreText = formatScore(info.safeDouble("got_score"), info.safeDouble("max_score")),
                durationText = formatDuration(info.safeLong("time_duration")),
                completedAt = info.safeString("complete_attempt")
                    ?.take(19)
                    ?.replace('T', ' ')
                    ?.takeIf { it.isNotBlank() },
                attemptNum = info.safeInt("attempt_num")?.takeIf { it > 0 },
                amountCorrect = info.safeInt("amount_correct_answer"),
                amountPartiallyCorrect = info.safeInt("amount_partially_correct_answer"),
                amountWrong = info.safeInt("amount_wrong_answer"),
                amountMissed = info.safeInt("amount_missed_answer"),
                amountWaiting = info.safeInt("amount_waiting_review_answer")
            )

        private fun parseTaskView(number: Int, task: JSONObject): CdzResultTaskView {
            val question = safeQuestionArray(task.opt("question_elements"))
            val answer = safeJsonObject(task.opt("answer")) ?: JSONObject()
            val userAnswer = safeUserAnswerObject(task.opt("user_answer"))
            val feedback = safeJsonObject(task.opt("answer_feedback"))
                ?: safeJsonObject(task.opt("feedback"))

            val feedbackStatus = feedback?.safeString("correctness")
            val rawTaskStatus = task.safeString("status")
            val status = feedbackStatus ?: rawTaskStatus
            val awaitingReview = status.equals("AWAIT_FOR_REVIEW", ignoreCase = true) ||
                rawTaskStatus.equals("AWAIT_FOR_REVIEW", ignoreCase = true)

            return CdzResultTaskView(
                number = number,
                status = status,
                scoreText = formatScore(task.safeDouble("score"), task.safeDouble("max_score")),
                awaitingReview = awaitingReview,
                question = question,
                answer = answer,
                userAnswer = userAnswer,
                feedback = feedback,
                feedbackText = extractFeedbackText(feedback)
            )
        }

        private fun safeQuestionArray(raw: Any?): JSONArray {
            if (raw == null || raw === JSONObject.NULL) return JSONArray()
            return when (raw) {
                is JSONArray -> raw
                is JSONObject -> JSONArray().put(raw)
                is String -> {
                    val trimmed = raw.trim()
                    when {
                        trimmed.isBlank() || trimmed.equals("null", ignoreCase = true) -> JSONArray()
                        trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrElse { JSONArray() }
                        trimmed.startsWith("{") -> runCatching { JSONArray().put(JSONObject(trimmed)) }.getOrElse { JSONArray() }
                        else -> JSONArray().put(JSONObject().put("text", trimmed))
                    }
                }
                else -> JSONArray()
            }
        }

        private fun safeJsonObject(raw: Any?): JSONObject? {
            if (raw == null || raw === JSONObject.NULL) return null
            return when (raw) {
                is JSONObject -> raw
                is String -> {
                    val trimmed = raw.trim()
                    when {
                        trimmed.isBlank() || trimmed.equals("null", ignoreCase = true) -> null
                        trimmed.startsWith("{") -> runCatching { JSONObject(trimmed) }.getOrNull()
                        else -> JSONObject().put("text", trimmed)
                    }
                }
                else -> null
            }
        }

        private fun safeUserAnswerObject(raw: Any?): JSONObject? {
            if (raw == null || raw === JSONObject.NULL) return null
            return when (raw) {
                is JSONObject -> raw
                is JSONArray -> JSONObject().put("values", raw)
                is String -> {
                    val trimmed = raw.trim()
                    when {
                        trimmed.isBlank() || trimmed.equals("null", ignoreCase = true) -> null
                        trimmed.startsWith("{") -> runCatching { JSONObject(trimmed) }.getOrNull()
                        trimmed.startsWith("[") -> runCatching { JSONObject().put("values", JSONArray(trimmed)) }.getOrNull()
                        else -> JSONObject().put("text", trimmed)
                    }
                }
                is Number, is Boolean -> JSONObject().put("value", raw.toString())
                else -> null
            }
        }

        private fun extractFeedbackText(feedback: JSONObject?): String {
            if (feedback == null) return ""
            return FEEDBACK_TEXT_KEYS
                .mapNotNull { key -> feedback.safeString(key) }
                .filterNot { it.uppercase() in FEEDBACK_STATUSES }
                .distinctBy { it.lowercase() }
                .joinToString("\n")
        }

        private fun JSONObject.safeString(key: String): String? {
            if (!has(key) || isNull(key)) return null
            val raw = opt(key) ?: return null
            if (raw === JSONObject.NULL || raw is JSONObject || raw is JSONArray) return null
            val text = raw.toString().trim()
            return text.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        }

        private fun JSONObject.safeDouble(key: String): Double? {
            if (!has(key) || isNull(key)) return null
            return when (val raw = opt(key)) {
                is Number -> raw.toDouble().takeIf { it.isFinite() }
                is String -> raw.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                else -> null
            }
        }

        private fun JSONObject.safeLong(key: String): Long? {
            if (!has(key) || isNull(key)) return null
            return when (val raw = opt(key)) {
                is Long -> raw
                is Int -> raw.toLong()
                is Number -> raw.toDouble().takeIf { it.isFinite() }?.toLong()
                is String -> {
                    val clean = raw.trim().replace(',', '.')
                    clean.toLongOrNull() ?: clean.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
                }
                else -> null
            }
        }

        private fun JSONObject.safeInt(key: String): Int? = safeLong(key)?.toInt()

        private fun formatScore(score: Double?, maxScore: Double?): String? {
            val got = score?.takeIf { it >= 0.0 } ?: return null
            val max = maxScore?.takeIf { it >= 0.0 }
            return if (max != null) {
                "${formatNumber(got)}/${formatNumber(max)}"
            } else {
                formatNumber(got)
            }
        }

        private fun formatNumber(value: Double): String =
            if (value % 1.0 == 0.0) value.toInt().toString()
            else String.format(java.util.Locale.US, "%.1f", value)

        private fun formatDuration(millis: Long?): String? {
            val totalSeconds = ((millis ?: return null) / 1000L).coerceAtLeast(0L)
            if (totalSeconds <= 0L) return null
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
            }
        }
    }
}
