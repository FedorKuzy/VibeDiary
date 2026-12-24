package ru.mesh.expressive.data.repository

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HeaderMap
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import java.net.URI

data class CdzAttemptRef(
    val challenge: String,
    val attempt: Long
)

/**
 * Проверяет, что ссылка ведёт на сохранённый результат попытки ЦДЗ, а не на
 * запуск нового теста или произвольную страницу uchebnik.
 *
 * Формат: `https://uchebnik.mos.ru/exam/challenge/{challenge}/attempt/{attempt}`.
 */
object CdzResultUrl {

    private val PATH = Regex("^/exam/challenge/([0-9]+)/attempt/([0-9]+)/?$")

    fun parse(url: String?): CdzAttemptRef? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.host.equals("uchebnik.mos.ru", ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val match = PATH.find(uri.path.orEmpty()) ?: return null
        val challenge = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        val attempt = match.groupValues.getOrNull(2)?.toLongOrNull()?.takeIf { it > 0L } ?: return null
        return CdzAttemptRef(challenge = challenge, attempt = attempt)
    }

    fun isResultUrl(url: String?): Boolean = parse(url) != null
}

data class CdzRefreshPayload(
    @SerializedName("accessTokenEom") val accessTokenEom: String? = null,
    @SerializedName("profileId") val profileId: String? = null,
    @SerializedName("error_code") val errorCode: String? = null
)

data class CdzAttemptInfoDto(
    @SerializedName("got_score") val gotScore: Double? = null,
    @SerializedName("max_score") val maxScore: Double? = null,
    @SerializedName("time_duration") val timeDuration: Long? = null,
    @SerializedName("complete_attempt") val completeAttempt: String? = null,
    @SerializedName("attempt_num") val attemptNum: Int? = null,
    @SerializedName("amount_correct_answer") val amountCorrect: Int? = null,
    @SerializedName("amount_partially_correct_answer") val amountPartiallyCorrect: Int? = null,
    @SerializedName("amount_wrong_answer") val amountWrong: Int? = null,
    @SerializedName("amount_missed_answer") val amountMissed: Int? = null,
    @SerializedName("amount_waiting_review_answer") val amountWaiting: Int? = null
)

data class CdzResultGroupDto(
    @SerializedName("test_group_num") val groupNum: Int? = null,
    @SerializedName("challenge_tasks") val tasks: List<CdzResultTaskDto>? = null
)

data class CdzResultTaskDto(
    @SerializedName("id") val id: Long? = null,
    @SerializedName("task_order") val taskOrder: Int? = null,
    @SerializedName("question_elements") val questionElements: JsonElement? = null,
    // Gson бросает JsonSyntaxException на null для поля типа JsonObject, поэтому храним JsonElement.
    @SerializedName("answer") val answer: JsonElement? = null,
    @SerializedName("user_answer") val userAnswer: JsonElement? = null,
    @SerializedName("answer_feedback") val feedback: JsonElement? = null,
    @SerializedName("score") val score: Double? = null,
    @SerializedName("max_score") val maxScore: Double? = null,
    @SerializedName("status") val status: String? = null
)

data class CdzAttemptResultResponse(
    @SerializedName("attempt_info") val attemptInfo: CdzAttemptInfoDto? = null,
    @SerializedName("results") val results: List<CdzResultGroupDto>? = null,
    @SerializedName("groups_context_info") val groupsContextInfo: JsonElement? = null
)

/**
 * Контур REST API ЦДЗ (`uchebnik.mos.ru`).
 *
 * `refresh` — единственный не-JSON-ответ (может быть raw JWT), поэтому тело
 * читается как [ResponseBody]. Сам результат попытки — обычный Gson-DTO.
 */
internal interface CdzReadApi {

    @POST("acl/api/session/v2/refresh")
    suspend fun refresh(
        @HeaderMap headers: Map<String, String>,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @GET("webtests/exam/rest/secure/challenge/{challenge}/attempt/{attempt}/result")
    suspend fun result(
        @Path("challenge") challenge: String,
        @Path("attempt") attempt: Long,
        @HeaderMap headers: Map<String, String>
    ): Response<CdzAttemptResultResponse>

    @GET("webtests/exam/rest/secure/challenge/{challenge}/attempt/{attempt}/result")
    suspend fun resultRaw(
        @Path("challenge") challenge: String,
        @Path("attempt") attempt: Long,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>

    @GET("cms/api/v5/materials/{id}")
    suspend fun material(
        @Path("id") id: String,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>

    @GET("webtests/exam/rest/secure/challenge/{challenge}/info")
    suspend fun challengeInfo(
        @Path("challenge") challenge: String,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>

    @GET("webtests/exam/rest/secure/challenge/{challenge}/assignments/my")
    suspend fun assignmentsMy(
        @Path("challenge") challenge: String,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>

    @GET("webtests/exam/rest/secure/challenge/assignment/context/{contextId}/result")
    suspend fun assignmentContextResult(
        @Path("contextId") contextId: Long,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>

    @POST("webtests/exam/rest/secure/challenge/{challenge}/start-attempt")
    suspend fun startAttempt(
        @Path("challenge") challenge: String,
        @HeaderMap headers: Map<String, String>,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @Multipart
    @POST("webtests/exam/rest/secure/challenge/task/answer")
    suspend fun sendAnswer(
        @HeaderMap headers: Map<String, String>,
        @Part request: MultipartBody.Part
    ): Response<ResponseBody>

    @POST("webtests/exam/rest/secure/challenge/{challenge}/complete_attempt")
    suspend fun completeAttempt(
        @Path("challenge") challenge: String,
        @HeaderMap headers: Map<String, String>,
        @Body body: RequestBody
    ): Response<ResponseBody>
}
