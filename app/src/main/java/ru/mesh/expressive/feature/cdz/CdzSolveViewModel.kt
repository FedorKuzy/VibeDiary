package ru.mesh.expressive.feature.cdz

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import android.webkit.CookieManager
import ru.mesh.expressive.data.local.CdzSessionBootstrap
import ru.mesh.expressive.data.local.CookieJarStore
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.remote.RegionRegistry
import ru.mesh.expressive.data.repository.CdzArchiveRecord
import ru.mesh.expressive.data.repository.CdzEomAuthRequiredException
import ru.mesh.expressive.data.repository.CdzFizikonClient
import ru.mesh.expressive.data.repository.CdzHistoryStore
import ru.mesh.expressive.data.repository.CdzInvalidLaunchLinkException
import ru.mesh.expressive.data.repository.CdzSolveClient
import ru.mesh.expressive.data.repository.CdzSolveException
import ru.mesh.expressive.service.CdzAutoFinishService
import ru.mesh.expressive.service.CdzRestAutoFinishService
import ru.mesh.expressive.util.DownloadResult
import ru.mesh.expressive.util.MeshFileDownloader

enum class CdzPhase { Loading, Choice, Game }

data class CdzSolveResult(val score: Int, val max: Int)

/** Завершённая попытка для списка истории. */
data class CdzHistoryEntry(
    val attemptId: Long,
    val number: Int,
    val startedAt: String,
    val completedAt: String,
    val score: Double,
    val maxScore: Double,
)

/**
 * Состояние нативного прохождения ЦДЗ (порт MESHFOSS `CdzNativeViewModel`).
 *
 * Сеть, черновики и навигация по заданиям живут здесь; Compose-экран только
 * рисует состояние и вызывает команды. Попытка создаётся только явным
 * действием пользователя («Начать»/«Продолжить»), автостарта нет.
 */
class CdzSolveViewModel(
    private val app: Application,
    private val sessionManager: SessionManager,
    private val startUrl: String,
    private val refreshLaunchUrl: (suspend () -> String?)? = null,
    private val materialUuid: String? = null,
    private val homeworkEntryId: Long? = null,
) : ViewModel() {

    var phase by mutableStateOf(CdzPhase.Loading)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var requiresEomAuth by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    val eomAuthEntryUrl: String
        get() {
            val region = RegionRegistry.currentRegion
            val rgn = region.rgn.takeIf { it > 0 }?.toString() ?: "77"
            val isCollege = region.isCollege || sessionManager.oauthClientScopeIsCollege
            val role = if (isCollege) "2:${sessionManager.collegeRoleId}" else "2:1"
            return CdzSessionBootstrap.libraryOAuthEntryUrl(rgn = rgn, role = role)
        }

    var attemptCount by mutableIntStateOf(0)
        private set
    var allowedTries by mutableIntStateOf(0)
        private set
    var lastAttemptId by mutableStateOf<String?>(null)
        private set
    var attemptError by mutableStateOf<String?>(null)
        private set

    var historyVisible by mutableStateOf(false)
        private set
    var historyLoading by mutableStateOf(false)
        private set
    var historyAttempts by mutableStateOf<List<CdzHistoryEntry>>(emptyList())
        private set
    var historyError by mutableStateOf<String?>(null)
        private set

    var tasks by mutableStateOf<List<CdzTask>>(emptyList())
        private set
    var attemptId by mutableLongStateOf(0L)
        private set
    var current by mutableIntStateOf(0)
        private set

    var saved by mutableStateOf<Set<Long>>(emptySet())
        private set
    var draft by mutableStateOf<Map<Long, JSONObject>>(emptyMap())
        private set

    var result by mutableStateOf<CdzSolveResult?>(null)
        private set

    private var activeUrl: String = startUrl

    var testTitle by mutableStateOf("ЦДЗ")
        private set

    var aiConfidenceByTaskId by mutableStateOf<Map<Long, String>>(emptyMap())
        private set

    val archiveStore: CdzHistoryStore by lazy {
        CdzHistoryStore(app.applicationContext ?: app, scopeKey = scopeKey())
    }

    private var client: CdzSolveClient? = null
    private var fizikonClient: CdzFizikonClient? = null
    private var challenge = ""
    private var attemptStartedAt = ""
    private val prefs = app.getSharedPreferences("cdz_drafts", Context.MODE_PRIVATE)
    private val maxPrefillAttempts = 10

    val total: Int get() = tasks.size
    val challengeCode: String get() = challenge
    val currentTask: CdzTask? get() = tasks.getOrNull(current)
    val currentAnswer: JSONObject get() = currentTask?.let { answerOf(it.id) } ?: JSONObject()
    val solvedCount: Int get() = tasks.count { isDone(it.id) }
    val hasUnsaved: Boolean get() = tasks.any { isAnswered(it.id) && it.id !in saved }
    val isFizikonSession: Boolean get() = fizikonClient != null
    val studentClassName: String get() = sessionManager.cachedProfile?.className.orEmpty().trim()
    val studentGradeNumber: Int? get() = CdzHumanTimingHelper.extractGradeNumber(studentClassName)
    fun sessionCookieHeader(): String? = client?.cookieHeader()?.takeIf { it.isNotBlank() }

    var delayedSendStatus by mutableStateOf<String?>(null)
        private set
    var autoFinishRemainingSec by mutableLongStateOf(0L)
        private set
    var autoFinishActive by mutableStateOf(false)
        private set
    var aiRecommendedBaseSec by mutableIntStateOf(0)
        private set
    var aiRecommendedSeconds by mutableIntStateOf(0)
        private set
    var aiRecommendedMinutes by mutableIntStateOf(0)
        private set
    var aiTimingIsExplicit by mutableStateOf(false)
        private set
    val hasAiRecommendedTime: Boolean get() = aiRecommendedSeconds > 0
    private var autoFinishJob: Job? = null
    private var restTimerObserverJob: Job? = null

    init {
        startRestTimerObserver()
        openChallenge()
    }

    fun answerOf(taskId: Long): JSONObject = draft[taskId] ?: JSONObject()
    fun isAnswered(taskId: Long): Boolean = hasAnswer(answerOf(taskId))
    fun isSaved(taskId: Long): Boolean = taskId in saved
    fun isDone(taskId: Long): Boolean = isSaved(taskId) && isAnswered(taskId)

    fun seedEomWebViewCookies() {
        val region = RegionRegistry.currentRegion
        val isCollege = region.isCollege || sessionManager.oauthClientScopeIsCollege
        val manager = CookieManager.getInstance()
        manager.setAcceptCookie(true)
        manager.setCookie(
            CdzSolveClient.BASE,
            "Session-Id-External=; Max-Age=0; Path=/; Secure"
        )
        manager.setCookie(
            CdzSolveClient.BASE,
            "Session-Eom-Profile=; Max-Age=0; Path=/; Secure"
        )
        val loginCookies = CookieJarStore.webLoginCookies(
            token = sessionManager.authToken,
            isCollege = isCollege,
            studentPersonId = sessionManager.cachedProfile?.contingentGuid
                ?.takeIf { it.isNotBlank() }
                ?: sessionManager.personId.takeIf { it > 0L }?.toString(),
        )
        val savedCookies = CookieJarStore.parseAuthCookies(sessionManager.authCookies)
        val domains = linkedSetOf(
            CdzSolveClient.BASE,
            "https://school.mos.ru",
            region.authBaseUrl.trimEnd('/'),
            region.apiBaseUrl.trimEnd('/'),
        ).filter { it.startsWith("https://") }
        for (url in domains) {
            savedCookies.forEach { (k, v) ->
                if (v.isNotBlank() &&
                    !k.equals("Session-Id-External", ignoreCase = true) &&
                    !k.equals("Session-Eom-Profile", ignoreCase = true)
                ) {
                    manager.setCookie(url, "$k=$v; Path=/; Secure")
                }
            }
            loginCookies.forEach { (k, v) ->
                if (v.isNotBlank()) manager.setCookie(url, "$k=$v; Path=/; Secure")
            }
        }
        manager.flush()
    }

    fun onEomAuthCompleted(capturedCookies: Map<String, String> = emptyMap()) {
        if (capturedCookies.isNotEmpty()) {
            val merged = LinkedHashMap<String, String>()
            merged.putAll(CookieJarStore.parseAuthCookies(sessionManager.authCookies))
            capturedCookies.forEach { (key, value) ->
                if (key.isNotBlank() && value.isNotBlank()) {
                    merged[key] = value
                }
            }
            if (merged.isNotEmpty()) {
                sessionManager.authCookies = com.google.gson.Gson().toJson(merged)
            }
        }
        requiresEomAuth = false
        error = null
        attemptError = null
        message = null
        if (phase != CdzPhase.Game) {
            openChallenge()
        }
    }

    fun updateTestTitle(title: String) {
        val clean = title.trim()
        if (clean.isNotBlank()) testTitle = clean
    }

    fun openChallengeUrl(url: String, title: String? = null) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return
        // Не отменяем фоновый REST-таймер — сбрасываем только локальный (Fizikon) job и пересинхронизируемся.
        autoFinishJob?.cancel()
        autoFinishJob = null
        activeUrl = trimmed
        if (!title.isNullOrBlank()) testTitle = title.trim()
        client = null
        fizikonClient = null
        challenge = ""
        attemptId = 0L
        attemptStartedAt = ""
        tasks = emptyList()
        current = 0
        saved = emptySet()
        draft = emptyMap()
        result = null
        aiConfidenceByTaskId = emptyMap()
        clearAiRecommendedTiming()
        syncAutoFinishStateNow()
        openChallenge()
    }

    fun openChallenge() {
        val shouldRefreshLink = error != null && refreshLaunchUrl != null
        phase = CdzPhase.Loading
        error = null
        attemptError = null
        allowedTries = 0
        requiresEomAuth = false
        syncAutoFinishStateNow()
        viewModelScope.launch {
            busy = true
            try {
                if (shouldRefreshLink) {
                    val refreshed = runCatching { refreshLaunchUrl?.invoke() }.getOrNull()
                    if (!refreshed.isNullOrBlank()) {
                        activeUrl = refreshed
                    }
                }
                val currentStartUrl = activeUrl
                val derivedPage = CdzSolveClient.derivePageUrl(currentStartUrl)
                val derivedChallenge = CdzSolveClient.challengeOf(currentStartUrl)
                    ?: derivedPage?.let { CdzSolveClient.challengeOf(it) }
                val fizikonTarget = derivedPage ?: currentStartUrl
                if (derivedChallenge == null && CdzFizikonClient.isFizikonUrl(fizikonTarget)) {
                    val fiz = CdzFizikonClient.open(app, sessionManager, fizikonTarget)
                    fizikonClient = fiz
                    client = null
                    challenge = "fizikon_${fiz.sessionId}"
                    attemptId = fiz.sessionId
                    tasks = fiz.tasks
                    current = 0
                    restoreDraft()
                    phase = CdzPhase.Game
                    syncAutoFinishStateNow()
                    return@launch
                }
                val created = CdzSolveClient.create(app, sessionManager, currentStartUrl)
                val id = CdzSolveClient.challengeOf(created.pageUrl)
                    ?: throw CdzSolveException("В ссылке запуска нет задания ЦДЗ.")
                fizikonClient = null
                challenge = id
                client = created
                syncAutoFinishStateNow()
                created.ensureSession()
                loadAttempts()
                syncAutoFinishStateNow()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (authError: CdzEomAuthRequiredException) {
                requiresEomAuth = true
                error = authError.message ?: "Требуется авторизация в Библиотеке МЭШ."
            } catch (failure: Exception) {
                error = failure.message ?: "Не удалось открыть ЦДЗ нативно."
            } finally {
                busy = false
            }
        }
    }

    /**
     * Скачивает видео из условия ЦДЗ.
     *
     * Плеера в expressive нет, поэтому видео не открывается, а сохраняется
     * в «Загрузки». Если в блоке только `atomic_id`, сначала берём прямой
     * `custom_meta.file_url` из read-only метаданных CMS.
     */
    fun downloadTaskMedia(block: JSONObject) {
        viewModelScope.launch {
            message = null
            try {
                val direct = cdzDirectVideoUrl(block)
                val resolved = direct.ifBlank {
                    val api = client
                    cdzMediaIdCandidates(block).firstNotNullOfOrNull { id ->
                        api?.materialMetadata(id)
                            ?.let { JSONObject(it.toString()) }
                            ?.let(::cdzVideoUrlFromMetadata)
                    }.orEmpty()
                }
                if (resolved.isBlank()) {
                    message = "Не удалось получить ссылку на видео."
                    return@launch
                }
                message = when (
                    val result = MeshFileDownloader.downloadFile(
                        context = app,
                        url = resolved,
                        suggestedFileName = cdzVideoDownloadName(block, resolved),
                        sessionManager = sessionManager,
                    )
                ) {
                    is DownloadResult.Success -> "Видео сохранено: ${result.fileName}"
                    is DownloadResult.Error -> "Не удалось скачать видео: ${result.message}"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = "Не удалось скачать видео: ${failure.message ?: "ошибка сети"}"
            }
        }
    }

    private suspend fun loadAttempts() {
        val api = client ?: return
        // Сетевой слой — Gson; модель ЦДЗ исторически на org.json, поэтому
        // на границе явно переводим ответ в JSONObject.
        val info = JSONObject(api.challengeInfo(challenge).toString())
        attemptCount = maxOf(info.optInt("number_of_attempt", 0), readLocalAttempts().size)
        allowedTries = info.optInt("allowed_tries", 0).coerceAtLeast(0)
        lastAttemptId = info.optString("last_attempt_id")
            .takeIf { it.isNotBlank() && it != "null" }
        phase = CdzPhase.Choice
    }

    /** Старт и продолжение — один серверный вызов, только по кнопке. */
    fun beginAttempt() {
        if (busy) return
        val api = client ?: return
        error = null
        attemptError = null
        viewModelScope.launch {
            busy = true
            try {
                val rawAttempt = if (refreshLaunchUrl != null) {
                    try {
                        api.startAttempt(challenge, allowEmptyFallback = false)
                    } catch (linkErr: CdzInvalidLaunchLinkException) {
                        val freshUrl = runCatching { refreshLaunchUrl.invoke() }.getOrNull()
                        val freshClient = freshUrl
                            ?.takeIf { it.isNotBlank() }
                            ?.let { url ->
                                runCatching {
                                    CdzSolveClient.create(app, sessionManager, url).also {
                                        it.ensureSession()
                                    }
                                }.getOrNull()
                            }
                        if (freshClient != null) {
                            val freshId = CdzSolveClient.challengeOf(freshClient.pageUrl) ?: challenge
                            activeUrl = freshUrl
                            client = freshClient
                            challenge = freshId
                            freshClient.startAttempt(freshId, allowEmptyFallback = true)
                        } else {
                            api.startAttempt(challenge, allowEmptyFallback = true)
                        }
                    }
                } else {
                    api.startAttempt(challenge, allowEmptyFallback = true)
                }
                val attempt = JSONObject(rawAttempt.toString())
                attemptId = attempt.optLong("challenge_attempt_id")
                attemptStartedAt = attempt.optString("challenge_attempt_started_at")
                val parsed = parseTasks(attempt)
                if (parsed.isEmpty()) throw CdzSolveException("В попытке нет заданий.")
                tasks = parsed
                current = 0
                restoreDraft()
                phase = CdzPhase.Game
                syncAutoFinishStateNow()
                val startedAttemptId = attemptId
                viewModelScope.launch { prefillFromPreviousAttempts(parsed, startedAttemptId) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (authError: CdzEomAuthRequiredException) {
                requiresEomAuth = true
                val errText = authError.message ?: "Требуется авторизация в Библиотеке МЭШ."
                attemptError = errText
                message = errText
            } catch (failure: Exception) {
                ru.mesh.expressive.util.RegionDiagnosticsLog.log(
                    "CDZ_SOLVE",
                    "beginAttempt failed ($challenge): ${failure.javaClass.simpleName}: ${failure.message?.take(220)}"
                )
                val errText = failure.message ?: "Не удалось начать попытку."
                attemptError = errText
                message = errText
            } finally {
                busy = false
            }
        }
    }

    fun selectTask(index: Int) {
        if (index in tasks.indices) current = index
    }

    /**
     * Черновик хранится только в приложении: на сервер уходит лишь
     * [saveCurrent]. Пустой ответ удаляет задание из черновика.
     */
    fun updateAnswer(taskId: Long, answer: JSONObject) {
        draft = if (!hasAnswer(answer)) {
            draft - taskId
        } else {
            draft + (taskId to answer)
        }
        if (taskId in saved) saved = saved - taskId
        if (taskId in aiConfidenceByTaskId) aiConfidenceByTaskId = aiConfidenceByTaskId - taskId
        persistDraft()
    }

    internal fun recordAiPreviewConfidences(items: List<CdzAiPreviewItem>) {
        val next = items.mapNotNull { item ->
            if (item.answerJson != null) item.taskId to item.confidence.label else null
        }.toMap()
        if (next.isNotEmpty()) {
            aiConfidenceByTaskId = aiConfidenceByTaskId + next
        }
    }

    fun saveCurrent() {
        val task = currentTask ?: return
        if (!isAnswered(task.id)) {
            val materializedOrder = when (task.type) {
                "answer/order" -> {
                    val ids = orderIds(answerOf(task.id), parseOptions(task.answer))
                    if (ids.isEmpty()) null else JSONObject()
                        .put("@answer_type", task.type)
                        .put("ids_order", org.json.JSONArray(ids))
                }
                "answer/order/multiple" -> {
                    val groups = parseOrderMultiple(task.answer)
                    if (groups.isEmpty()) null else orderMultipleAnswer(orderMultipleSelections(answerOf(task.id), groups))
                }
                else -> null
            }
            if (materializedOrder != null && hasAnswer(materializedOrder)) {
                updateAnswer(task.id, materializedOrder)
            } else {
                message = "Выберите ответ или введите текст"
                return
            }
        }
        if (busy) return
        val api = client
        val fiz = fizikonClient
        if (api == null && fiz == null) return
        val answer = answerOf(task.id)
        viewModelScope.launch {
            busy = true
            try {
                if (fiz != null) {
                    fiz.sendAnswer(task.id, answer)
                } else {
                    api!!.sendAnswer(
                        task.id,
                        attemptId,
                        JsonParser.parseString(answer.toString()).asJsonObject
                    )
                }
                saved = saved + task.id
                persistDraft()
                message = "Ответ сохранён на сервере"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = failure.message ?: "Не удалось сохранить ответ."
            } finally {
                busy = false
            }
        }
    }

    /**
     * Авторешение только сохраняет ответы на сервере.
     *
     * Попытку здесь и вообще в фоновых/AI-потоках завершать нельзя: это
     * отдельное явное действие пользователя в диалоге подтверждения.
     */
    suspend fun applyAndSaveAiScriptAnswers(
        rawScript: String,
        targetTasks: List<CdzTask> = tasks,
        delayPerTaskSec: Int = 0,
    ): CdzAiBatchSaveReport {
        val api = client
        val fiz = fizikonClient
        if (api == null && fiz == null) {
            return CdzAiBatchSaveReport(
                savedCount = 0,
                totalAttempted = 0,
                warnings = emptyList(),
                fatalError = "Клиент ЦДЗ ещё не инициализирован.",
            )
        }
        if (phase != CdzPhase.Game || attemptId <= 0L || tasks.isEmpty()) {
            return CdzAiBatchSaveReport(
                savedCount = 0,
                totalAttempted = 0,
                warnings = emptyList(),
                fatalError = "Сначала начните или откройте попытку.",
            )
        }
        if (busy) {
            return CdzAiBatchSaveReport(
                savedCount = 0,
                totalAttempted = 0,
                warnings = emptyList(),
                fatalError = "Дождитесь завершения текущего запроса.",
            )
        }

        val parsed = parseAiScriptResponse(rawScript, targetTasks)
        if (parsed.aiHumanSeconds != null) {
            updateAiRecommendedTimingFromScript(rawScript, targetTasks.size)
        }
        if (parsed.error != null) {
            return CdzAiBatchSaveReport(
                savedCount = 0,
                totalAttempted = parsed.totalInScript,
                warnings = parsed.warnings,
                fatalError = parsed.error,
            )
        }

        val warnings = parsed.warnings.toMutableList()
        val updatedDraft = draft.toMutableMap()
        val updatedSaved = saved.toMutableSet()
        var savedCount = 0
        val taskNumberById = tasks.mapIndexed { idx, task -> task.id to (idx + 1) }.toMap()

        busy = true
        try {
            val entries = parsed.answersByTaskId.entries.toList()
            val totalToSend = entries.size
            entries.forEachIndexed { idx, (taskId, answerJson) ->
                if (delayPerTaskSec > 0) {
                    val baseSec = if (idx == 0) (delayPerTaskSec / 2).coerceIn(4, 10) else delayPerTaskSec
                    val jitter = (baseSec * 0.25).toInt().coerceAtLeast(1)
                    val waitSec = (baseSec + Random.nextInt(-jitter, jitter + 1)).coerceAtLeast(3)
                    for (rem in waitSec downTo 1) {
                        delayedSendStatus = "Задание ${idx + 1} из $totalToSend · отправка через ${rem}с"
                        delay(1000L)
                    }
                    delayedSendStatus = "Сохранение ${idx + 1} из $totalToSend..."
                }
                updatedDraft[taskId] = answerJson
                try {
                    if (fiz != null) {
                        fiz.sendAnswer(taskId, answerJson)
                    } else {
                        api!!.sendAnswer(
                            taskId,
                            attemptId,
                            JsonParser.parseString(answerJson.toString()).asJsonObject,
                        )
                    }
                    updatedSaved += taskId
                    savedCount++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    updatedSaved -= taskId
                    val num = taskNumberById[taskId] ?: taskId
                    warnings += "Задание $num: не удалось сохранить (${failure.message ?: "ошибка сети"})"
                }
            }
            draft = updatedDraft
            saved = updatedSaved
            persistDraft()
        } finally {
            delayedSendStatus = null
            busy = false
        }

        return CdzAiBatchSaveReport(
            savedCount = savedCount,
            totalAttempted = parsed.answersByTaskId.size,
            warnings = warnings,
        )
    }

    fun parseScriptAnswersWithAccuracy(
        rawScript: String,
        minAccuracyPct: Int,
        maxAccuracyPct: Int,
        targetTasks: List<CdzTask> = tasks,
    ): Pair<CdzAiParseResult, AccuracyInjectionResult?> {
        val parsed = parseAiScriptResponse(rawScript, targetTasks)
        if (parsed.error != null || parsed.answersByTaskId.isEmpty()) {
            return parsed to null
        }
        val injection = CdzAccuracyErrorInjector.applyControlledAccuracy(
            answers = parsed.answersByTaskId,
            tasks = targetTasks,
            minPct = minAccuracyPct,
            maxPct = maxAccuracyPct,
        )
        return parsed to injection
    }

    /**
     * Сохраняет на сервере только выбранные пользователем ответы из предпросмотра ИИ.
     * Попытка никогда не завершается автоматически.
     */
    suspend fun applyAndSaveAiPreviewAnswers(
        selectedAnswers: Map<Long, JSONObject>,
        delayPerTaskSec: Int = 0,
        confidenceByTaskId: Map<Long, String> = emptyMap(),
    ): CdzAiBatchSaveReport {
        val api = client
        val fiz = fizikonClient
        if (api == null && fiz == null) {
            return CdzAiBatchSaveReport(
                savedCount = 0,
                totalAttempted = 0,
                warnings = emptyList(),
                fatalError = "Клиент ЦДЗ ещё не инициализирован.",
            )
        }
        if (phase != CdzPhase.Game || attemptId <= 0L || tasks.isEmpty()) {
            return CdzAiBatchSaveReport(
                savedCount = 0,
                totalAttempted = 0,
                warnings = emptyList(),
                fatalError = "Сначала начните или откройте попытку.",
            )
        }
        if (selectedAnswers.isEmpty()) {
            return CdzAiBatchSaveReport(
                savedCount = 0,
                totalAttempted = 0,
                warnings = emptyList(),
                fatalError = "Не выбрано ни одного ответа для применения.",
            )
        }
        if (busy) {
            return CdzAiBatchSaveReport(
                savedCount = 0,
                totalAttempted = 0,
                warnings = emptyList(),
                fatalError = "Дождитесь завершения текущего запроса.",
            )
        }

        val warnings = mutableListOf<String>()
        val updatedDraft = draft.toMutableMap()
        val updatedSaved = saved.toMutableSet()
        var savedCount = 0
        val taskNumberById = tasks.mapIndexed { idx, task -> task.id to (idx + 1) }.toMap()

        busy = true
        try {
            val entries = selectedAnswers.entries.toList()
            val totalToSend = entries.size
            entries.forEachIndexed { idx, (taskId, answerJson) ->
                if (delayPerTaskSec > 0) {
                    val baseSec = if (idx == 0) (delayPerTaskSec / 2).coerceIn(3, 10) else delayPerTaskSec
                    val jitter = (baseSec * 0.25).toInt().coerceAtLeast(1)
                    val waitSec = (baseSec + Random.nextInt(-jitter, jitter + 1)).coerceAtLeast(2)
                    for (rem in waitSec downTo 1) {
                        delayedSendStatus = "Задание ${idx + 1} из $totalToSend · отправка через ${rem}с"
                        delay(1000L)
                    }
                    delayedSendStatus = "Сохранение ${idx + 1} из $totalToSend..."
                }
                updatedDraft[taskId] = answerJson
                try {
                    if (fiz != null) {
                        fiz.sendAnswer(taskId, answerJson)
                    } else {
                        api!!.sendAnswer(
                            taskId,
                            attemptId,
                            JsonParser.parseString(answerJson.toString()).asJsonObject,
                        )
                    }
                    updatedSaved += taskId
                    savedCount++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    updatedSaved -= taskId
                    val num = taskNumberById[taskId] ?: taskId
                    warnings += "Задание $num: не удалось сохранить (${failure.message ?: "ошибка сети"})"
                }
            }
            draft = updatedDraft
            saved = updatedSaved
            if (confidenceByTaskId.isNotEmpty()) {
                aiConfidenceByTaskId = aiConfidenceByTaskId + confidenceByTaskId
            }
            persistDraft()
        } finally {
            delayedSendStatus = null
            busy = false
        }

        return CdzAiBatchSaveReport(
            savedCount = savedCount,
            totalAttempted = selectedAnswers.size,
            warnings = warnings,
        )
    }

    fun clearAiRecommendedTiming() {
        aiRecommendedBaseSec = 0
        aiRecommendedSeconds = 0
        aiRecommendedMinutes = 0
        aiTimingIsExplicit = false
    }

    private fun humanTimingSeed(salt: Long): Long {
        return (challenge.hashCode().toLong() * 31L) xor
            (attemptId * 17L) xor
            (activeUrl.hashCode().toLong() * 13L) xor
            salt
    }

    fun computeSuggestedHumanTiming(
        rawScript: String,
        taskCount: Int = total,
    ): HumanTimingEstimate {
        val parsedSec = CdzHumanTimingHelper.parseSingleHumanSeconds(rawScript)
        val count = taskCount.coerceAtLeast(1)
        val seed = humanTimingSeed((parsedSec ?: count).toLong())
        return CdzHumanTimingHelper.resolveTimingEstimate(
            aiSeconds = parsedSec,
            taskCount = count,
            gradeNumber = studentGradeNumber,
            seed = seed,
        )
    }

    fun updateAiRecommendedTimingFromScript(
        rawScript: String,
        taskCount: Int = total,
    ): HumanTimingEstimate? {
        val parsedSec = CdzHumanTimingHelper.parseSingleHumanSeconds(rawScript)
        if (parsedSec == null) {
            clearAiRecommendedTiming()
            return null
        }
        val count = taskCount.coerceAtLeast(1)
        val seed = humanTimingSeed(parsedSec.toLong())
        val estimate = CdzHumanTimingHelper.resolveTimingEstimate(
            aiSeconds = parsedSec,
            taskCount = count,
            gradeNumber = studentGradeNumber,
            seed = seed,
        )
        aiRecommendedBaseSec = estimate.baseSeconds
        aiRecommendedSeconds = estimate.jitteredSeconds
        aiRecommendedMinutes = estimate.baseMinutes
        aiTimingIsExplicit = true
        return estimate
    }

    fun setAiRecommendedMinutes(
        minutes: Int,
        isExplicit: Boolean = true,
    ): Int {
        if (minutes <= 0) {
            clearAiRecommendedTiming()
            return 0
        }
        val clampedMin = minutes.coerceIn(
            CdzHumanTimingHelper.MIN_HUMAN_MINUTES,
            CdzHumanTimingHelper.MAX_HUMAN_MINUTES,
        )
        val baseSec = clampedMin * 60
        val jittered = CdzHumanTimingHelper.applyHumanJitter(
            baseSeconds = baseSec,
            seed = humanTimingSeed(baseSec.toLong()),
        )
        aiRecommendedBaseSec = baseSec
        aiRecommendedSeconds = jittered
        aiRecommendedMinutes = clampedMin
        aiTimingIsExplicit = isExplicit
        return jittered
    }

    fun startAutoFinishHumanSeconds(
        totalSeconds: Long,
        testTitle: String = "",
        onStarted: (() -> Unit)? = null,
    ) {
        val clamped = totalSeconds.coerceIn(
            CdzHumanTimingHelper.MIN_JITTERED_SECONDS.toLong(),
            6L * 3600L,
        )
        launchAutoFinishCountdown(clamped, testTitle, onStarted)
    }

    fun startAutoFinishIn(
        hours: Int,
        minutes: Int,
        seconds: Int,
        testTitle: String = "",
        onStarted: (() -> Unit)? = null,
    ) {
        val totalSec = (hours.coerceAtLeast(0) * 3600L) +
            (minutes.coerceAtLeast(0) * 60L) +
            seconds.coerceAtLeast(0).toLong()
        if (totalSec <= 0L) {
            message = "Укажите время больше 0 секунд"
            return
        }
        launchAutoFinishCountdown(totalSec, testTitle, onStarted)
    }

    fun startAutoFinishPerTask(
        perTaskSeconds: Int,
        taskCount: Int = total,
        testTitle: String = "",
        onStarted: (() -> Unit)? = null,
    ) {
        val safePerTask = perTaskSeconds.coerceAtLeast(1)
        val safeCount = taskCount.coerceAtLeast(1)
        val totalSec = ru.mesh.expressive.util.cdzPerTaskTotalSeconds(safePerTask, safeCount)
        launchAutoFinishCountdown(totalSec, testTitle, onStarted)
    }

    fun startAutoFinishAtTime(
        hourOfDay: Int,
        minute: Int,
        second: Int,
        testTitle: String = "",
        onStarted: (() -> Unit)? = null,
    ) {
        val now = java.util.Calendar.getInstance()
        val target = (now.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, hourOfDay.coerceIn(0, 23))
            set(java.util.Calendar.MINUTE, minute.coerceIn(0, 59))
            set(java.util.Calendar.SECOND, second.coerceIn(0, 59))
            set(java.util.Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis) {
                add(java.util.Calendar.DAY_OF_MONTH, 1)
            }
        }
        val diffSec = ((target.timeInMillis - now.timeInMillis) / 1000L).coerceAtLeast(1L)
        launchAutoFinishCountdown(diffSec, testTitle, onStarted)
    }

    fun extendAutoFinish(extraSeconds: Long = 300L) {
        val safeExtra = extraSeconds.coerceAtLeast(1L)
        if (matchesActiveRestTimer()) {
            runCatching { CdzRestAutoFinishService.addSeconds(app, safeExtra) }
            syncAutoFinishStateNow()
        } else if (autoFinishActive) {
            val nextTotal = (autoFinishRemainingSec + safeExtra).coerceAtLeast(1L)
            launchAutoFinishCountdown(nextTotal, testTitle)
        }
    }

    private fun normalizeTimerUrl(raw: String?): String =
        raw.orEmpty().trim().trimEnd('/')

    private fun matchesActiveRestTimer(): Boolean {
        val serviceChallenge = CdzRestAutoFinishService.activeChallenge.value?.trim().orEmpty()
        val serviceAttemptId = CdzRestAutoFinishService.activeAttemptId.value
        val serviceUrl = normalizeTimerUrl(CdzRestAutoFinishService.activePageUrl.value)

        val localChallenge = challenge.trim().ifBlank {
            CdzSolveClient.challengeOf(activeUrl).orEmpty().trim()
        }
        if (localChallenge.isNotBlank() && serviceChallenge.isNotBlank() && localChallenge == serviceChallenge) {
            return true
        }
        if (attemptId > 0L && serviceAttemptId > 0L && attemptId == serviceAttemptId) {
            return true
        }
        if (serviceUrl.isNotBlank()) {
            val candidates = listOfNotNull(
                activeUrl,
                client?.pageUrl,
                CdzSolveClient.derivePageUrl(activeUrl),
            ).map(::normalizeTimerUrl).filter { it.isNotBlank() }
            if (serviceUrl in candidates) return true
            val serviceChallengeFromUrl = CdzSolveClient.challengeOf(serviceUrl).orEmpty().trim()
            if (localChallenge.isNotBlank() && serviceChallengeFromUrl.isNotBlank() && localChallenge == serviceChallengeFromUrl) {
                return true
            }
        }
        return false
    }

    private fun syncAutoFinishStateNow() {
        val matches = matchesActiveRestTimer()
        val rem = CdzRestAutoFinishService.remainingSeconds.value
        val finishing = CdzRestAutoFinishService.isFinishing.value
        if (matches && (rem != null || finishing)) {
            autoFinishRemainingSec = rem ?: 0L
            autoFinishActive = true
        } else if (autoFinishJob?.isActive != true) {
            autoFinishRemainingSec = 0L
            autoFinishActive = false
        }
    }

    private fun startRestTimerObserver() {
        restTimerObserverJob?.cancel()
        restTimerObserverJob = viewModelScope.launch {
            combine(
                CdzRestAutoFinishService.remainingSeconds,
                CdzRestAutoFinishService.isFinishing,
                CdzRestAutoFinishService.activeChallenge,
                CdzRestAutoFinishService.activePageUrl,
            ) { rem, finishing, _, _ ->
                rem to finishing
            }.collect { (rem, finishing) ->
                val matches = matchesActiveRestTimer()
                if (matches && (rem != null || finishing)) {
                    autoFinishRemainingSec = rem ?: 0L
                    autoFinishActive = true
                } else if (autoFinishJob?.isActive != true) {
                    autoFinishRemainingSec = 0L
                    autoFinishActive = false
                }
            }
        }
    }

    /**
     * Сохраняет на сервер все текущие несохранённые ответы перед стартом таймера автосдачи
     * (таймер работает именно на сдаче уже сохранённых ответов, а не на подстановке).
     */
    private suspend fun flushUnsavedAnswersToServer(
        restClient: CdzSolveClient?,
        fiz: CdzFizikonClient?,
    ): Pair<Int, Int> {
        if (phase != CdzPhase.Game || tasks.isEmpty()) return 0 to 0
        val unsavedTasks = tasks.filter { isAnswered(it.id) && it.id !in saved }
        if (unsavedTasks.isEmpty()) return 0 to 0
        if (fiz == null && (restClient == null || attemptId <= 0L)) return 0 to unsavedTasks.size

        val updatedSaved = saved.toMutableSet()
        var savedNow = 0
        var failedNow = 0
        busy = true
        try {
            for (task in unsavedTasks) {
                val ans = answerOf(task.id)
                if (!hasAnswer(ans)) continue
                try {
                    if (fiz != null) {
                        fiz.sendAnswer(task.id, ans)
                    } else {
                        restClient!!.sendAnswer(
                            task.id,
                            attemptId,
                            JsonParser.parseString(ans.toString()).asJsonObject,
                        )
                    }
                    updatedSaved += task.id
                    savedNow++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failedNow++
                }
            }
            saved = updatedSaved
            persistDraft()
        } finally {
            busy = false
        }
        return savedNow to failedNow
    }

    private fun startRestAutoFinishServiceNow(
        pageUrl: String,
        challengeCode: String,
        targetAttemptId: Long,
        totalSec: Long,
        effectiveTitle: String,
        onStarted: (() -> Unit)?,
    ) {
        autoFinishJob?.cancel()
        autoFinishJob = null
        val started = runCatching {
            CdzRestAutoFinishService.start(
                context = app,
                pageUrl = pageUrl,
                challenge = challengeCode,
                attemptId = targetAttemptId,
                totalSeconds = totalSec,
                testTitle = effectiveTitle,
            )
            true
        }.getOrDefault(false)
        if (started) {
            autoFinishRemainingSec = totalSec
            autoFinishActive = true
            message = "Фоновый REST-таймер запущен — можно свернуть экран"
            onStarted?.invoke()
        } else {
            // Fallback: если Android ограничил запуск FGS, держим локальный таймер в ViewModel.
            startLocalAutoFinishCountdown(totalSec, fiz = null)
            message = "Таймер запущен (не закрывайте экран до сдачи)"
        }
    }

    private fun startLocalAutoFinishCountdown(totalSec: Long, fiz: CdzFizikonClient?) {
        autoFinishJob?.cancel()
        autoFinishRemainingSec = totalSec
        autoFinishActive = true
        autoFinishJob = viewModelScope.launch {
            if (hasUnsaved && !busy) {
                flushUnsavedAnswersToServer(restClient = if (fiz == null) client else null, fiz = fiz)
            }
            var rem = totalSec
            while (rem > 0L) {
                autoFinishRemainingSec = rem
                delay(1000L)
                rem--
            }
            autoFinishRemainingSec = 0L
            autoFinishActive = false
            var waitTicks = 0
            while (busy && waitTicks < 25) {
                delay(200L)
                waitTicks++
            }
            if (phase == CdzPhase.Game && !busy) {
                finishAttempt()
            }
        }
    }

    private fun launchAutoFinishCountdown(
        totalSec: Long,
        testTitle: String = "",
        onStarted: (() -> Unit)? = null,
    ) {
        val restClient = client
        val fiz = fizikonClient
        val effectiveTitle = testTitle.trim().ifBlank { this.testTitle.ifBlank { "ЦДЗ" } }
        val effectiveChallenge = challenge.trim().ifBlank {
            CdzSolveClient.challengeOf(activeUrl).orEmpty().trim()
        }
        val effectiveAttemptId = attemptId.takeIf { it > 0L }
            ?: lastAttemptId?.toLongOrNull()?.takeIf { it > 0L }
            ?: CdzRestAutoFinishService.activeAttemptId.value.takeIf { it > 0L && matchesActiveRestTimer() }
            ?: 0L

        if (fiz == null && restClient != null && effectiveChallenge.isNotBlank()) {
            val unsavedCount = if (phase == CdzPhase.Game) {
                tasks.count { isAnswered(it.id) && it.id !in saved }
            } else {
                0
            }
            if (unsavedCount == 0) {
                startRestAutoFinishServiceNow(
                    pageUrl = restClient.pageUrl.ifBlank { activeUrl },
                    challengeCode = effectiveChallenge,
                    targetAttemptId = effectiveAttemptId,
                    totalSec = totalSec,
                    effectiveTitle = effectiveTitle,
                    onStarted = onStarted,
                )
                return
            }
            if (busy) {
                message = "Дождитесь завершения текущего запроса"
                return
            }
            autoFinishJob?.cancel()
            autoFinishJob = viewModelScope.launch {
                message = "Сохраняем несохранённые ответы ($unsavedCount) перед запуском таймера…"
                val (savedNow, failedNow) = flushUnsavedAnswersToServer(restClient = restClient, fiz = null)
                if (failedNow > 0 && savedNow == 0) {
                    message = "Не удалось сохранить ответы перед таймером ($failedNow). Проверьте сеть."
                    return@launch
                }
                startRestAutoFinishServiceNow(
                    pageUrl = restClient.pageUrl.ifBlank { activeUrl },
                    challengeCode = effectiveChallenge,
                    targetAttemptId = effectiveAttemptId,
                    totalSec = totalSec,
                    effectiveTitle = effectiveTitle,
                    onStarted = onStarted,
                )
            }
            return
        }

        startLocalAutoFinishCountdown(totalSec, fiz)
    }

    fun cancelAutoFinish() {
        autoFinishJob?.cancel()
        autoFinishJob = null
        autoFinishRemainingSec = 0L
        autoFinishActive = false
        if (matchesActiveRestTimer()) {
            runCatching { CdzRestAutoFinishService.cancel(app) }
        }
        runCatching { CdzAutoFinishService.cancel(app) }
    }

    override fun onCleared() {
        autoFinishJob?.cancel()
        restTimerObserverJob?.cancel()
        super.onCleared()
    }

    fun showHistory() {
        historyVisible = true
        if (historyLoading) return
        val api = client ?: return
        historyLoading = true
        historyError = null
        historyAttempts = historyEntriesFor(readLocalAttempts())
        viewModelScope.launch {
            try {
                val history = JSONObject(api.attemptHistory(challenge).toString())
                val apiAttempts = history.optJSONArray("attempts")
                val remote = mutableListOf<JSONObject>()
                if (apiAttempts != null) {
                    for (i in 0 until apiAttempts.length()) {
                        apiAttempts.optJSONObject(i)?.let { remote += it }
                    }
                }
                val merged = mergeAttempts(remote)
                writeLocalAttempts(merged)
                val entries = historyEntriesFor(merged)
                historyAttempts = entries
                syncArchiveScoresFromHistory(entries)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val local = readLocalAttempts()
                if (local.isEmpty()) {
                    historyError = failure.message ?: "Не удалось загрузить историю."
                } else {
                    historyAttempts = historyEntriesFor(local)
                }
            } finally {
                historyLoading = false
            }
        }
    }

    fun dismissHistory() {
        historyVisible = false
    }

    fun finishAttempt() {
        if (busy) return
        val api = client
        val fiz = fizikonClient
        if (api == null && fiz == null) return
        viewModelScope.launch {
            busy = true
            try {
                if (fiz != null) {
                    val summary = fiz.completeAttempt()
                    cancelAutoFinish()
                    val score = summary.optInt("raw", -1)
                    val max = summary.optInt("max", -1)
                    result = CdzSolveResult(
                        score = score,
                        max = max,
                    )
                    ru.mesh.expressive.data.local.CdzLocalResultCache.record(
                        context = app,
                        sessionManager = sessionManager,
                        materialUuid = materialUuid,
                        homeworkEntryId = homeworkEntryId,
                        challengeId = challenge.takeIf { it.isNotBlank() }
                            ?: CdzSolveClient.challengeOf(activeUrl),
                        attemptId = attemptId,
                        score = score,
                        maxScore = max,
                    )
                    recordArchiveAttempt(
                        gotScore = score.takeIf { it >= 0 },
                        maxScore = max.takeIf { it > 0 },
                        resultUrl = null,
                    )
                    return@launch
                }
                api!!.completeAttempt(challenge)
                cancelAutoFinish()
                // Локальная история не должна терять только что завершённую
                // попытку: серверный список обновляется с задержкой.
                storeLocalAttempt(
                    JSONObject()
                        .put("attempt_id", attemptId)
                        .put("attempt_num", readLocalAttempts().size + 1)
                        .put("start_attempt", attemptStartedAt)
                        .put("complete_attempt", "")
                        .put("got_score", -1)
                        .put("max_score", -1)
                )
                attemptCount = maxOf(attemptCount, readLocalAttempts().size)
                lastAttemptId = null
                loadResult(api)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = failure.message ?: "Не удалось завершить попытку."
            } finally {
                busy = false
            }
        }
    }

    private suspend fun loadResult(api: CdzSolveClient) {
        val raw = try {
            JSONObject(api.attemptResult(challenge, attemptId).toString())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            JSONObject()
        }
        val info = raw.optJSONObject("attempt_info")
        if (info != null) storeLocalAttempt(info)
        val rawScore = info?.optDouble("got_score", -1.0)?.takeIf { !it.isNaN() } ?: -1.0
        val rawMax = info?.optDouble("max_score", -1.0)?.takeIf { !it.isNaN() } ?: -1.0
        val score = if (rawScore >= 0.0) rawScore.roundToInt() else -1
        val max = if (rawMax >= 0.0) rawMax.roundToInt() else -1
        ru.mesh.expressive.data.local.CdzLocalResultCache.record(
            context = app,
            sessionManager = sessionManager,
            materialUuid = materialUuid,
            homeworkEntryId = homeworkEntryId,
            challengeId = challenge.takeIf { it.isNotBlank() }
                ?: CdzSolveClient.challengeOf(activeUrl),
            attemptId = attemptId,
            score = score,
            maxScore = max,
        )
        result = CdzSolveResult(score = score, max = max)
        val resUrl = if (challenge.isNotBlank() && attemptId > 0L) {
            "${CdzSolveClient.BASE}/exam/challenge/$challenge/attempt/$attemptId"
        } else {
            null
        }
        recordArchiveAttempt(
            gotScore = score.takeIf { it >= 0 },
            maxScore = max.takeIf { it > 0 },
            resultUrl = resUrl,
        )
    }

    private fun recordArchiveAttempt(
        gotScore: Int?,
        maxScore: Int?,
        resultUrl: String?,
    ) {
        val effectiveTitle = testTitle.takeIf { it.isNotBlank() && it != "ЦДЗ" }
            ?: fizikonClient?.title?.takeIf { it.isNotBlank() }
            ?: testTitle.ifBlank { "ЦДЗ" }
        val pct = if (gotScore != null && maxScore != null && maxScore > 0) {
            ((gotScore.toDouble() / maxScore.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            null
        }
        val recordId = "${challenge.ifBlank { activeUrl.hashCode().toString() }}_${attemptId.takeIf { it > 0L } ?: System.currentTimeMillis()}"
        archiveStore.recordEntry(
            CdzArchiveRecord(
                id = recordId,
                title = effectiveTitle,
                url = activeUrl,
                challengeCode = challenge,
                timestampMs = System.currentTimeMillis(),
                tasksCount = tasks.size,
                answeredCount = tasks.count { isAnswered(it.id) || isDone(it.id) },
                gotScore = gotScore,
                maxScore = maxScore,
                percentage = pct,
                tasksSummary = buildTasksSummary(),
                resultUrl = resultUrl,
            )
        )
        runCatching {
            val qaItems = tasks.mapNotNull { task ->
                val qText = extractQuestionText(task).trim()
                val ansObj = draft[task.id] ?: task.serverAnswer
                if (qText.isBlank() || ansObj == null || !hasAnswer(ansObj)) return@mapNotNull null
                val aText = formatPreviewAnswer(task, ansObj).trim()
                if (aText.isBlank()) return@mapNotNull null
                ru.mesh.expressive.data.local.CdzBankQaInput(
                    questionText = qText,
                    answerText = aText,
                )
            }
            if (qaItems.isNotEmpty()) {
                ru.mesh.expressive.data.local.CdzAnswersBankStore.recordSolvedTest(
                    context = app.applicationContext ?: app,
                    testTitle = effectiveTitle,
                    items = qaItems,
                    scorePercent = pct,
                )
            }
        }
    }

    private fun syncArchiveScoresFromHistory(entries: List<CdzHistoryEntry>) {
        if (challenge.isBlank() || entries.isEmpty()) return
        val existing = archiveStore.listRecords()
        entries.forEach { entry ->
            if (entry.score < 0.0 || entry.maxScore <= 0.0) return@forEach
            val recId = "${challenge}_${entry.attemptId}"
            val currentRecord = existing.firstOrNull { it.id == recId } ?: return@forEach
            if (currentRecord.gotScore == null) {
                val got = entry.score.roundToInt()
                val max = entry.maxScore.roundToInt()
                val pct = ((entry.score / entry.maxScore) * 100.0).roundToInt().coerceIn(0, 100)
                archiveStore.recordEntry(
                    currentRecord.copy(
                        gotScore = got,
                        maxScore = max,
                        percentage = pct,
                    )
                )
            }
        }
    }

    private fun buildTasksSummary(): String = buildString {
        tasks.forEachIndexed { idx, task ->
            val num = idx + 1
            val qText = extractQuestionText(task)
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(140)
            val ansObj = draft[task.id] ?: task.serverAnswer
            val ansText = if (ansObj != null && hasAnswer(ansObj)) {
                formatPreviewAnswer(task, ansObj).take(120)
            } else {
                "— (нет ответа)"
            }
            if (isNotEmpty()) append('\n')
            append("№$num: ")
            append(qText.ifBlank { "Задание $num" })
            append("\nОтвет: ")
            append(ansText)
        }
    }.trim()

    fun dismissResult() {
        result = null
    }

    fun consumeMessage() {
        message = null
    }

    /**
     * Ищет верные ответы в завершённых попытках, подставляет их только в пустые
     * черновики и сразу сохраняет на сервере: это не локальный черновик.
     */
    private suspend fun prefillFromPreviousAttempts(parsed: List<CdzTask>, targetAttemptId: Long) {
        val api = client ?: return
        if (attemptId != targetAttemptId) return
        if (lastAttemptId == targetAttemptId.toString()) return
        if (attemptCount <= 0 && readLocalAttempts().isEmpty()) return

        val ids = linkedSetOf<Long>()
        readLocalAttempts().asReversed().forEach { item ->
            attemptIdOf(item).takeIf { it > 0L }?.let(ids::add)
        }
        lastAttemptId?.toLongOrNull()?.takeIf { it > 0L }?.let(ids::add)
        val history = try {
            JSONObject(api.attemptHistory(challenge).toString())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        history?.optJSONArray("attempts")?.let { attempts ->
            for (index in 0 until attempts.length()) {
                attempts.optJSONObject(index)?.let { item ->
                    attemptIdOf(item).takeIf { it > 0L }?.let(ids::add)
                }
            }
        }
        ids.remove(targetAttemptId)
        if (ids.isEmpty()) return

        val previous = mutableListOf<CdzResultTask>()
        for (id in ids.sortedDescending().take(maxPrefillAttempts)) {
            val raw = try {
                api.attemptResult(challenge, id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            previous += parseResultTasks(JSONObject(raw.toString()))
            val pending = parsed.count { task ->
                task.serverAnswer == null && task.id !in saved &&
                    !hasAnswer(draft[task.id] ?: JSONObject())
            }
            if (pending == 0) break
            if (prefillAnswers(parsed, previous, draft, saved).size >= pending) break
        }

        val prefills = prefillAnswers(parsed, previous, draft, saved)
        if (prefills.isEmpty()) return
        if (attemptId != targetAttemptId) return

        var applied = 0
        var failed = 0
        busy = true
        try {
            prefills.forEach { (taskId, answer) ->
                if (attemptId != targetAttemptId) return@forEach
                if (taskId in saved || hasAnswer(draft[taskId] ?: JSONObject())) {
                    return@forEach
                }
                try {
                    api.sendAnswer(
                        taskId,
                        targetAttemptId,
                        JsonParser.parseString(answer.toString()).asJsonObject,
                    )
                    // Пока шёл запрос, пользователь мог начать вводить свой
                    // ответ. Не затираем его и не считаем задание сохранённым:
                    // его нужно отправить отдельно.
                    if (!hasAnswer(draft[taskId] ?: JSONObject())) {
                        draft = draft + (taskId to answer)
                        saved = saved + taskId
                        applied++
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed++
                }
            }
        } finally {
            persistDraft()
            busy = false
        }

        message = when {
            applied > 0 && failed > 0 ->
                "Ответы из прошлой попытки сохранены на сервере: $applied. Не удалось: $failed."
            applied > 0 ->
                "Ответы из прошлой попытки сохранены на сервере: $applied."
            failed > 0 ->
                "Не удалось сохранить ответы из прошлой попытки: $failed."
            else -> null
        }
    }

    private fun scopeKey(): String = sessionManager.personId.toString()

    private fun historyKey(): String = "cdz_history_${scopeKey()}_$challenge"

    private fun attemptIdOf(item: JSONObject): Long = item.optLong("attempt_id", 0L)

    private fun readLocalAttempts(): List<JSONObject> {
        val raw = prefs.getString(historyKey(), null).orEmpty()
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private fun writeLocalAttempts(attempts: List<JSONObject>) {
        val array = JSONArray()
        attempts.forEach { array.put(it) }
        prefs.edit().putString(historyKey(), array.toString()).apply()
    }

    private fun storeLocalAttempt(info: JSONObject) {
        val id = attemptIdOf(info)
        if (id <= 0L) return
        val attempts = readLocalAttempts().toMutableList()
        val index = attempts.indexOfFirst { attemptIdOf(it) == id }
        if (index >= 0) attempts[index] = info else attempts += info
        writeLocalAttempts(attempts)
    }

    private fun mergeAttempts(remote: List<JSONObject>): List<JSONObject> {
        val merged = mutableListOf<JSONObject>()
        val seen = mutableSetOf<Long>()
        remote.forEach { item ->
            val id = attemptIdOf(item)
            if (id == 0L || seen.add(id)) merged += item
        }
        readLocalAttempts().forEach { item ->
            val id = attemptIdOf(item)
            if (id == 0L || seen.add(id)) merged += item
        }
        return merged
    }

    private fun historyEntriesFor(attempts: List<JSONObject>): List<CdzHistoryEntry> =
        attempts.mapNotNull { item ->
            val id = attemptIdOf(item)
            if (id <= 0L) return@mapNotNull null
            CdzHistoryEntry(
                attemptId = id,
                number = item.optInt("attempt_num", 0),
                startedAt = item.optString("start_attempt"),
                completedAt = item.optString("complete_attempt"),
                score = item.optDouble("got_score", -1.0),
                maxScore = item.optDouble("max_score", -1.0),
            )
        }

    private fun draftKey(): String =
        "cdz_draft_${scopeKey()}_${challenge}_$attemptId"

    private fun restoreDraft() {
        val raw = prefs.getString(draftKey(), null)
        val local = runCatching { JSONObject(raw.orEmpty()) }.getOrDefault(JSONObject())
        val localSaved = prefs.getString("${draftKey()}_saved", null)
            .orEmpty()
            .split(',')
            .mapNotNull { it.toLongOrNull() }
            .toSet()

        val answers = LinkedHashMap<Long, JSONObject>()
        val savedIds = linkedSetOf<Long>()
        tasks.forEach { task ->
            val localAnswer = local.optJSONObject(task.id.toString())
            when {
                localAnswer != null -> {
                    answers[task.id] = localAnswer
                    if (task.id in localSaved) savedIds += task.id
                }
                task.serverAnswer != null -> {
                    answers[task.id] = task.serverAnswer
                    savedIds += task.id
                }
            }
        }
        draft = answers
        saved = savedIds
    }

    private fun persistDraft() {
        val json = JSONObject()
        draft.forEach { (taskId, answer) -> json.put(taskId.toString(), answer) }
        prefs.edit()
            .putString(draftKey(), json.toString())
            .putString("${draftKey()}_saved", saved.joinToString(","))
            .apply()
    }

    class Factory(
        private val app: Application,
        private val sessionManager: SessionManager,
        private val url: String,
        private val refreshLaunchUrl: (suspend () -> String?)? = null,
        private val materialUuid: String? = null,
        private val homeworkEntryId: Long? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(CdzSolveViewModel::class.java))
            return CdzSolveViewModel(
                app = app,
                sessionManager = sessionManager,
                startUrl = url,
                refreshLaunchUrl = refreshLaunchUrl,
                materialUuid = materialUuid,
                homeworkEntryId = homeworkEntryId,
            ) as T
        }
    }
}

data class CdzAiBatchSaveReport(
    val savedCount: Int,
    val totalAttempted: Int,
    val warnings: List<String>,
    val fatalError: String? = null,
)