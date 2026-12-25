package ru.mesh.expressive.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.repository.CdzFizikonClient
import ru.mesh.expressive.data.repository.CdzSolveClient
import ru.mesh.expressive.data.repository.MeshRepository
import ru.mesh.expressive.feature.cdz.CdzAccuracyErrorInjector
import ru.mesh.expressive.feature.cdz.CdzAiPreparedState
import ru.mesh.expressive.feature.cdz.CdzHumanTimingHelper
import ru.mesh.expressive.feature.cdz.CdzPromptMode
import ru.mesh.expressive.feature.cdz.CdzTask
import ru.mesh.expressive.feature.cdz.buildCdzPromptText
import ru.mesh.expressive.feature.cdz.parseAiScriptResponse
import ru.mesh.expressive.feature.cdz.parseTasks
import ru.mesh.expressive.feature.cdz.prepareNativeCdzAiAssets
import ru.mesh.expressive.feature.cdz.sanitizeCdzErrorText
import ru.mesh.expressive.util.CdzCollageAndPackageHelper
import ru.mesh.expressive.util.CdzCollageImageInput
import ru.mesh.expressive.util.MarksNotificationManager
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

typealias BgCdzWorkItem = CdzBackgroundSolveService.BgCdzWorkItem
typealias BgCdzItem = CdzBackgroundSolveService.BgCdzWorkItem
typealias BgCdzResultEntry = CdzBackgroundSolveService.BgCdzResultEntry

/**
 * Фоновый сервис режима «Коллажи + Промпт + JSON» для ЦДЗ:
 * 1) Собирает задания и фото в 2×2 коллажи (галерея) и копирует готовый промпт в буфер обмена
 *    (с быстрыми действиями в уведомлении «Открыть внешний ИИ» и «Сдать JSON из буфера»).
 * 2) Принимает ответы JSON / скриптом (из буфера обмена или JSON-файла), применяет настроенную
 *    точность/задержку (для Подарков/Турниров — всегда 100% и 0 сек), сохраняет ответы,
 *    сдаёт попытки, запускает авто-сбор звёзд и публикует итоговое уведомление с баллами.
 */
class CdzBackgroundSolveService : Service() {

    data class BgCdzWorkItem(
        val title: String,
        val url: String,
        val isGiftQuest: Boolean = false,
        val subject: String = "",
        val materialUuid: String? = null,
        val homeworkEntryId: Long? = null,
    ) {
        fun resolvedSubjectHint(): String {
            val explicit = subject.trim()
            if (explicit.isNotBlank()) return explicit
            val cleanTitle = title.trim()
            if (cleanTitle.isBlank()) return ""
            val dashSplit = cleanTitle.substringBefore(" — ").trim()
            if (dashSplit.length in 3..48 && dashSplit != cleanTitle) return dashSplit
            val colonSplit = cleanTitle.substringBefore(": ").trim()
            if (colonSplit.length in 3..48 && colonSplit != cleanTitle) return colonSplit
            return cleanTitle
        }
    }

    data class BgCdzResultEntry(
        val title: String,
        val gotScore: Int?,
        val maxScore: Int?,
        val isGiftQuest: Boolean = false,
        val error: String? = null,
        val resultUrl: String? = null,
    )

    data class CdzSolvedRecord(
        val id: String,
        val title: String,
        val gotScore: Int?,
        val maxScore: Int?,
        val percentage: Int?,
        val timestampMs: Long,
        val isGiftOrTournament: Boolean = false,
        val resultUrl: String? = null,
    )

    data class BgLiveSolveStatus(
        val isRunning: Boolean = false,
        val doneCount: Int = 0,
        val totalCount: Int = 0,
        val currentTitle: String = "",
        val currentAction: String = "",
        val recentResults: List<BgCdzResultEntry> = emptyList(),
    )

    private data class ExportedTestBundle(
        val testIndex: Int,
        val title: String,
        val tasks: List<CdzTask>,
        val assets: CdzAiPreparedState,
        val workItem: BgCdzWorkItem,
    )

    private data class PrefilledSubmitRequest(
        val items: List<BgCdzWorkItem>,
        val rawAnswersText: String,
        val isGiftsPack: Boolean,
        val humanModeEnabled: Boolean = true,
        val customMinutesByIndex: Map<Int, Int> = emptyMap(),
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val workerLock = Any()
    private val wakeLockLock = Any()
    @Volatile
    private var workerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile
    private var activeNotifTitle: String = "Коллажи и сдача ЦДЗ"
    @Volatile
    private var suppressNextCancelSummary: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        restoreLastExportState(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels(this)
        when (intent?.action) {
            ACTION_EXPORT_COLLAGES -> {
                cancelStaleSummaryNotification()
                var prevJob: Job? = null
                var newJob: Job? = null
                synchronized(workerLock) {
                    activeNotifTitle = "Коллажи + промпт ЦДЗ"
                    val initialTitle = peekNextExportTitle() ?: "ЦДЗ"
                    if (!enterForeground(
                            buildProgressNotification(
                                title = activeNotifTitle,
                                contentText = "Подготовка: $initialTitle",
                                current = 0,
                                total = exportQueueSnapshotSize().coerceAtLeast(1),
                            ),
                        )
                    ) {
                        clearAllQueues()
                        return START_NOT_STICKY
                    }
                    acquireWakeLock(BATCH_WAKELOCK_MS)
                    prevJob = workerJob
                    if (prevJob?.isActive == true) {
                        suppressNextCancelSummary = true
                    }
                    newJob = startExportCollagesLoopLocked()
                }
                prevJob?.cancel()
                newJob?.start()
            }

            ACTION_SUBMIT_PREFILLED -> {
                cancelStaleSummaryNotification()
                var prevJob: Job? = null
                var newJob: Job? = null
                synchronized(workerLock) {
                    activeNotifTitle = "Сдача ответов ЦДЗ"
                    val req = peekPrefilledRequest()
                    val initialTitle = req?.items?.firstOrNull()?.title?.takeIf { it.isNotBlank() } ?: "ЦДЗ"
                    if (!enterForeground(
                            buildProgressNotification(
                                title = activeNotifTitle,
                                contentText = "Подготовка: $initialTitle",
                                current = 0,
                                total = (req?.items?.size ?: 1).coerceAtLeast(1),
                            ),
                        )
                    ) {
                        clearAllQueues()
                        return START_NOT_STICKY
                    }
                    acquireWakeLock(BATCH_WAKELOCK_MS)
                    prevJob = workerJob
                    if (prevJob?.isActive == true) {
                        suppressNextCancelSummary = true
                    }
                    newJob = startSubmitPrefilledLoopLocked()
                }
                prevJob?.cancel()
                newJob?.start()
            }

            ACTION_CANCEL -> {
                clearAllQueues()
                val jobToCancel = synchronized(workerLock) {
                    suppressNextCancelSummary = false
                    val prev = workerJob
                    workerJob = null
                    _isRunning.value = false
                    _statusText.value = ""
                    _liveSolveStatus.value = BgLiveSolveStatus()
                    stopServiceCleanly()
                    prev
                }
                jobToCancel?.cancel()
            }

            else -> {
                synchronized(workerLock) {
                    if (workerJob?.isActive != true) {
                        stopServiceCleanly()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finishWorkerJob(myJob: Job?, wasCancelled: Boolean) {
        synchronized(workerLock) {
            if (workerJob !== myJob) return
            workerJob = null
            _isRunning.value = false
            _statusText.value = ""
            _liveSolveStatus.value = _liveSolveStatus.value.copy(
                isRunning = false,
                currentAction = "",
            )
            stopServiceCleanly()
        }
    }

    private suspend fun maybeAutoClaimStarsAfterBatch(
        results: List<BgCdzResultEntry>,
        sessionManager: SessionManager,
    ): String? {
        if (results.none { it.isGiftQuest }) return null
        if (!VibeAdvancedSettingsStore.current(applicationContext).autoClaimStarsEnabled) return null
        updateStage(
            text = "Авто-сбор доступных звёзд…",
            completedCount = results.size,
            totalCount = results.size.coerceAtLeast(1),
            notifTitle = activeNotifTitle,
        )
        val res = runCatching {
            MeshRepository(sessionManager).autoClaimAllAvailableStars()
        }.getOrNull() ?: return null
        if (res.claimedItems > 0 || res.claimedStars > 0) {
            val summaryText = res.summary.trim().ifBlank {
                "+${res.claimedStars} ★ (наград: ${res.claimedItems})"
            }
            return "★ Авто-сбор звёзд: $summaryText"
        }
        return null
    }

    private fun cancelStaleSummaryNotification() {
        runCatching { NotificationManagerCompat.from(this).cancel(NOTIF_SUMMARY_ID) }
    }

    private fun startExportCollagesLoopLocked(): Job {
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            val myJob = coroutineContext[Job]
            var wasCancelled = false
            cancelStaleSummaryNotification()
            _isRunning.value = true

            try {
                val items = drainExportQueue()
                if (items.isEmpty()) {
                    return@launch
                }

                val total = items.size
                val sessionManager = SessionManager(applicationContext)
                val bundles = mutableListOf<ExportedTestBundle>()
                val errors = mutableListOf<String>()
                val totalExportSteps = total + 1
                _liveSolveStatus.value = BgLiveSolveStatus(
                    isRunning = true,
                    doneCount = 0,
                    totalCount = total,
                    currentTitle = items.firstOrNull()?.title.orEmpty(),
                    currentAction = "Собираю задания и фото…",
                )
                for ((index, workItem) in items.withIndex()) {
                    val itemNumber = index + 1
                    val label = workItem.title.trim().ifBlank { "ЦДЗ #$itemNumber" }
                    updateStage(
                        text = "Собираю задания и фото ($itemNumber/$total)…",
                        completedCount = index,
                        totalCount = totalExportSteps,
                        notifTitle = "ЦДЗ $itemNumber/$total · $label",
                    )

                    try {
                        val fetched = fetchTasksAndAssetsForExport(
                            item = workItem.copy(title = label),
                            testIndex = itemNumber,
                            sessionManager = sessionManager,
                        )
                        if (fetched != null && fetched.tasks.isNotEmpty()) {
                            bundles += fetched
                            updateStage(
                                text = "Собираю задания (${fetched.tasks.size}/${fetched.tasks.size})…",
                                completedCount = itemNumber,
                                totalCount = totalExportSteps,
                                notifTitle = "ЦДЗ $itemNumber/$total · $label",
                            )
                        } else {
                            errors += "• $label: в попытке нет заданий"
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        val reason = sanitizeCdzErrorText(e.message, maxLen = 100).ifBlank { "ошибка загрузки" }
                        errors += "• $label: $reason"
                    }
                    _liveSolveStatus.value = _liveSolveStatus.value.copy(
                        doneCount = itemNumber,
                        totalCount = total,
                    )
                }

                if (bundles.isEmpty()) {
                    val failSummary = if (errors.isNotEmpty()) {
                        errors.joinToString("\n")
                    } else {
                        "Не удалось собрать ни одного задания ЦДЗ."
                    }
                    _lastExportSummary.value = "Не удалось собрать задания ЦДЗ"
                    if (synchronized(workerLock) { workerJob === myJob }) {
                        postExportSummaryNotification(
                            title = "Сбор коллажей ЦДЗ: ошибка",
                            shortLine = "Задания не собраны",
                            bigText = failSummary,
                        )
                    }
                    return@launch
                }

                val multiTest = bundles.size > 1
                val collageInputs = mutableListOf<CdzCollageImageInput>()
                for (bundle in bundles) {
                    for (img in bundle.assets.preparedImages) {
                        val prefixedTaskNums = if (multiTest) {
                            if (img.taskNumbers.isNotEmpty()) {
                                img.taskNumbers.map { "Т${bundle.testIndex}-$it" }
                            } else {
                                listOf("Т${bundle.testIndex}")
                            }
                        } else {
                            img.taskNumbers
                        }
                        collageInputs += CdzCollageImageInput(
                            bytes = img.bytes,
                            fileName = img.fileName,
                            tag = img.tag,
                            taskNumbers = prefixedTaskNums,
                            optionLabel = img.optionLabel,
                        )
                    }
                }

                var collageCount = 0
                val cellGroups = mutableListOf<List<String>>()
                if (collageInputs.isNotEmpty()) {
                    val allCellLabels = CdzCollageAndPackageHelper.buildCellLabels(collageInputs)
                    val groups = CdzCollageAndPackageHelper.chunkIntoCollageGroups(collageInputs, maxPerCollage = 4)
                    val stamp = System.currentTimeMillis()
                    var globalIdx = 0
                    val totalPhotos = collageInputs.size
                    groups.forEachIndexed { cIdx, group ->
                        val processedPhotos = (globalIdx + group.size).coerceAtMost(totalPhotos)
                        updateStage(
                            text = "Склеиваю коллаж 2×2 (фото $processedPhotos/$totalPhotos)…",
                            completedCount = total,
                            totalCount = totalExportSteps,
                            notifTitle = "Коллажи 2×2 · ${bundles.size} ЦДЗ",
                        )
                        val groupLabels = allCellLabels.subList(
                            globalIdx,
                            (globalIdx + group.size).coerceAtMost(allCellLabels.size),
                        )
                        val collage = CdzCollageAndPackageHelper.renderPhotoCollage(
                            group = group,
                            startGlobalIndex = globalIdx,
                            collageIndex = cIdx + 1,
                            totalCollages = groups.size,
                            stamp = stamp,
                            precomputedLabels = groupLabels,
                        )
                        globalIdx += group.size
                        if (collage != null) {
                            try {
                                val out = ByteArrayOutputStream()
                                collage.bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                                val uri = CdzCollageAndPackageHelper.saveCollageToGallery(
                                    context = applicationContext,
                                    bytes = out.toByteArray(),
                                    fileName = collage.fileName,
                                )
                                if (uri != null) {
                                    collageCount++
                                    cellGroups += collage.cellLabels
                                }
                            } finally {
                                collage.bitmap.recycle()
                            }
                        }
                    }
                }
                updateStage(
                    text = "Копирую промпт в буфер…",
                    completedCount = totalExportSteps,
                    totalCount = totalExportSteps,
                    notifTitle = "Коллажи 2×2 · ${bundles.size} ЦДЗ",
                )

                val studentClassName = runCatching { sessionManager.cachedProfile?.className }.getOrNull()
                val finalPrompt = buildExportedPrompt(bundles, cellGroups, studentClassName)
                val totalTasks = bundles.sumOf { it.tasks.size }
                val summaryTitle = "Готово: $collageCount коллажей в галерее · промпт скопирован"
                val exportSummaryText = "$summaryTitle (${bundles.size} тестов, $totalTasks зад.)"

                _lastExportedPrompt.value = finalPrompt
                _lastExportSummary.value = exportSummaryText
                saveLastExportedState(
                    context = applicationContext,
                    items = bundles.map { it.workItem },
                    prompt = finalPrompt,
                    summary = exportSummaryText,
                )

                withContext(Dispatchers.Main) {
                    runCatching {
                        val clipboard = applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", finalPrompt))
                    }
                }

                val bigText = buildString {
                    appendLine("Собрано тестов: ${bundles.size} · заданий: $totalTasks · коллажей 2×2: $collageCount")
                    appendLine("Промпт скопирован в буфер обмена.")
                    if (errors.isNotEmpty()) {
                        appendLine()
                        appendLine("Пропущены:")
                        errors.forEach { appendLine(it) }
                    }
                }.trim()

                if (synchronized(workerLock) { workerJob === myJob }) {
                    postExportSummaryNotification(
                        title = summaryTitle,
                        shortLine = "Тестов: ${bundles.size} · заданий: $totalTasks",
                        bigText = bigText,
                        includeQuickActions = true,
                    )
                }
            } catch (_: CancellationException) {
                wasCancelled = true
                suppressNextCancelSummary = false
                // Cancelled by user or superseded by a newer action — never show stale cancel summary
            } finally {
                finishWorkerJob(myJob, wasCancelled)
            }
        }
        workerJob = job
        return job
    }

    private suspend fun fetchTasksAndAssetsForExport(
        item: BgCdzWorkItem,
        testIndex: Int,
        sessionManager: SessionManager,
    ): ExportedTestBundle? {
        val derivedPage = CdzSolveClient.derivePageUrl(item.url)
        val derivedChallenge = CdzSolveClient.challengeOf(item.url)
            ?: derivedPage?.let { CdzSolveClient.challengeOf(it) }
        val fizikonTarget = derivedPage ?: item.url

        return if (derivedChallenge == null && CdzFizikonClient.isFizikonUrl(fizikonTarget)) {
            val fiz = CdzFizikonClient.open(applicationContext, sessionManager, fizikonTarget)
            val tasks = fiz.tasks
            val assets = prepareNativeCdzAiAssets(
                context = applicationContext,
                pageUrl = fizikonTarget,
                tasks = tasks,
                cookieHeader = null,
            )
            ExportedTestBundle(testIndex = testIndex, title = item.title, tasks = tasks, assets = assets, workItem = item)
        } else {
            val client = CdzSolveClient.create(applicationContext, sessionManager, item.url)
            val challenge = CdzSolveClient.challengeOf(client.pageUrl) ?: return null
            client.ensureSession()
            val attemptJson = JSONObject(client.startAttempt(challenge).toString())
            val tasks = parseTasks(attemptJson)
            val assets = prepareNativeCdzAiAssets(
                context = applicationContext,
                pageUrl = client.pageUrl,
                tasks = tasks,
                cookieHeader = client.cookieHeader().takeIf { it.isNotBlank() },
            )
            ExportedTestBundle(testIndex = testIndex, title = item.title, tasks = tasks, assets = assets, workItem = item)
        }
    }

    private fun buildExportedPrompt(
        bundles: List<ExportedTestBundle>,
        cellGroups: List<List<String>>,
        studentClassName: String? = null,
    ): String {
        val studentLabel = CdzHumanTimingHelper.formatStudentClassForPrompt(studentClassName)
        val collageHeader = if (cellGroups.isNotEmpty()) {
            buildString {
                appendLine("Приложенные 2×2 коллажи (Pictures/MeshExpressive):")
                cellGroups.forEachIndexed { idx, cells ->
                    appendLine("- Коллаж ${idx + 1}: ${cells.joinToString(", ")}")
                }
                appendLine()
            }
        } else {
            ""
        }

        if (bundles.size == 1) {
            val single = bundles.first()
            val body = buildCdzPromptText(
                title = single.title,
                tasks = single.tasks,
                mode = CdzPromptMode.SCRIPT,
                copiedImagesCount = single.assets.preparedImages.size,
                failedImageLinks = single.assets.failedLinks,
                imageTagsByTask = single.assets.extracted.imageTagsByTask,
                studentClassName = studentClassName,
            )
            return collageHeader + body
        }

        return buildString {
            appendLine("Реши ВСЕ ${bundles.size} тестов ЦДЗ ниже максимально точно.")
            appendLine("СТРОГИЙ ФОРМАТ: выведи ТОЛЬКО один блок кода (JSON или скрипт) без пояснений и текста до/после.")
            appendLine()
            appendLine("Формат JSON (предпочтительно):")
            appendLine("```json")
            appendLine("{")
            appendLine("  \"tests\": [")
            appendLine("    { \"test\": 1, \"human_minutes\": 6, \"answers\": [{ \"task\": 1, \"answer\": \"a\" }] },")
            appendLine("    { \"test\": 2, \"human_minutes\": 8, \"answers\": [{ \"task\": 1, \"answer\": 42 }] }")
            appendLine("  ]")
            appendLine("}")
            appendLine("```")
            appendLine("Поле \"human_minutes\" для КАЖДОГО теста: оцени реалистично (целое число, обычно 3–20), за сколько минут живой ученик ($studentLabel) спокойно прочитает и решит именно этот тест целиком с учётом класса, предмета, сложности и числа заданий.")
            appendLine("Или формат скрипта по секциям:")
            appendLine("```text")
            appendLine("### Тест 1")
            appendLine("1) a")
            appendLine("### Тест 2")
            appendLine("1) 42")
            appendLine("```")
            appendLine()
            if (collageHeader.isNotBlank()) {
                append(collageHeader)
            }
            bundles.forEach { bundle ->
                appendLine("### Тест ${bundle.testIndex}: ${bundle.title} (заданий: ${bundle.tasks.size})")
                val sectionPrompt = buildCdzPromptText(
                    title = bundle.title,
                    tasks = bundle.tasks,
                    mode = CdzPromptMode.SCRIPT,
                    copiedImagesCount = bundle.assets.preparedImages.size,
                    failedImageLinks = bundle.assets.failedLinks,
                    imageTagsByTask = bundle.assets.extracted.imageTagsByTask,
                    studentClassName = studentClassName,
                )
                val tasksMarker = "=== ЗАДАНИЯ ==="
                val tasksOnly = sectionPrompt.substringAfter(tasksMarker, sectionPrompt).trim()
                appendLine(tasksOnly)
                appendLine()
            }
        }.trim()
    }

    private fun startSubmitPrefilledLoopLocked(): Job {
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            val myJob = coroutineContext[Job]
            var wasCancelled = false
            cancelStaleSummaryNotification()
            _isRunning.value = true
            _lastFailedItems.value = emptyList()
            _lastFailedSummary.value = emptyList()
            val batchResults = mutableListOf<BgCdzResultEntry>()
            val batchFailedItems = mutableListOf<BgCdzWorkItem>()
            val batchFailedSummaries = mutableListOf<String>()
            val sessionManager = SessionManager(applicationContext)

            try {
                val request = drainPrefilledRequest()
                if (request == null || request.items.isEmpty()) {
                    return@launch
                }

                val items = request.items
                val total = items.size
                val sections = splitPrefilledAnswersByTest(request.rawAnswersText, total)
                val batchAiSecondsByIdx = CdzHumanTimingHelper.parseBatchHumanSeconds(request.rawAnswersText, total)
                val studentGrade = CdzHumanTimingHelper.extractGradeNumber(
                    runCatching { sessionManager.cachedProfile?.className }.getOrNull(),
                )
                _liveSolveStatus.value = BgLiveSolveStatus(
                    isRunning = true,
                    doneCount = 0,
                    totalCount = total,
                    currentTitle = items.firstOrNull()?.title.orEmpty(),
                    currentAction = "Вставляю ответы из JSON…",
                )

                for ((index, workItem) in items.withIndex()) {
                    val itemNumber = index + 1
                    val label = workItem.title.trim().ifBlank { "ЦДЗ #$itemNumber" }
                    val normalizedItem = workItem.copy(
                        title = label,
                        isGiftQuest = request.isGiftsPack || workItem.isGiftQuest,
                    )
                    val sectionText = sections.getOrElse(index) { "" }.trim()
                    if (sectionText.isBlank()) {
                        val missingErr = "нет ответов для теста #$itemNumber"
                        batchResults += BgCdzResultEntry(
                            title = label,
                            gotScore = null,
                            maxScore = null,
                            isGiftQuest = normalizedItem.isGiftQuest,
                            error = missingErr,
                        )
                        if (batchFailedItems.none { it.url == normalizedItem.url }) {
                            batchFailedItems += normalizedItem
                        }
                        batchFailedSummaries += "$label: $missingErr"
                        _lastFailedItems.value = batchFailedItems.toList()
                        _lastFailedSummary.value = batchFailedSummaries.toList()
                        continue
                    }

                    val aiSecondsForTest = batchAiSecondsByIdx[index]
                        ?: CdzHumanTimingHelper.parseSingleHumanSeconds(sectionText)
                    val customMinutesForTest = request.customMinutesByIndex[index]

                    val resultEntry = submitPrefilledSingleItem(
                        item = normalizedItem,
                        sectionText = sectionText,
                        isGiftsPack = normalizedItem.isGiftQuest,
                        itemNumber = itemNumber,
                        totalItems = total,
                        sessionManager = sessionManager,
                        humanModeEnabled = request.humanModeEnabled,
                        aiHumanSeconds = aiSecondsForTest,
                        customMinutesOverride = customMinutesForTest,
                        studentGrade = studentGrade,
                    )
                    batchResults += resultEntry
                    if (resultEntry.error == null) {
                        CdzSolvedStatsStore.recordFromEntry(applicationContext, resultEntry)
                    } else {
                        val cleanErr = sanitizeCdzErrorText(resultEntry.error, maxLen = 110)
                            .ifBlank { "сбой сдачи" }
                        if (batchFailedItems.none { it.url == normalizedItem.url }) {
                            batchFailedItems += normalizedItem
                        }
                        batchFailedSummaries += "$label: $cleanErr"
                        _lastFailedItems.value = batchFailedItems.toList()
                        _lastFailedSummary.value = batchFailedSummaries.toList()
                    }
                    _liveSolveStatus.value = _liveSolveStatus.value.copy(
                        doneCount = itemNumber,
                        totalCount = total,
                        recentResults = batchResults.toList(),
                    )

                    // Natural human pause (20-45s) between consecutive tests in human queue mode
                    if (index < total - 1 &&
                        resultEntry.error == null &&
                        request.humanModeEnabled &&
                        !normalizedItem.isGiftQuest
                    ) {
                        val nextItem = items[index + 1]
                        val nextIsGift = request.isGiftsPack || nextItem.isGiftQuest
                        val nextCustomMin = request.customMinutesByIndex[index + 1]
                        if (!nextIsGift && (nextCustomMin == null || nextCustomMin > 0)) {
                            val pauseSeed = buildTimingSeed(normalizedItem.url, itemNumber, total) xor 0x5A3CL
                            val pauseSec = CdzHumanTimingHelper.computeBetweenTestPauseSeconds(pauseSeed)
                            val nextSubject = nextItem.resolvedSubjectHint().ifBlank { nextItem.title.ifBlank { "ЦДЗ #${itemNumber + 1}" } }
                            ensureWakeLockForWaitSec(pauseSec)
                            waitBetweenTestsWithCountdown(
                                pauseSec = pauseSec,
                                nextItemNumber = itemNumber + 1,
                                totalItems = total,
                                nextSubject = nextSubject,
                                completedCount = itemNumber * 3,
                                totalCount = total * 3,
                            )
                        }
                    }
                }

                if (batchResults.isNotEmpty() && synchronized(workerLock) { workerJob === myJob }) {
                    val autoClaimFooter = maybeAutoClaimStarsAfterBatch(
                        results = batchResults,
                        sessionManager = sessionManager,
                    )
                    postSummaryNotification(
                        results = batchResults,
                        title = "Сдача ответов ЦДЗ завершена",
                        extraFooter = autoClaimFooter,
                    )
                }
            } catch (_: CancellationException) {
                wasCancelled = true
                val suppressed = suppressNextCancelSummary ||
                    synchronized(workerLock) { workerJob != null && workerJob !== myJob }
                suppressNextCancelSummary = false
                if (!suppressed && batchResults.isNotEmpty()) {
                    postSummaryNotification(batchResults, title = "Сдача ответов ЦДЗ прервана")
                }
            } finally {
                finishWorkerJob(myJob, wasCancelled)
            }
        }
        workerJob = job
        return job
    }

    private suspend fun submitPrefilledSingleItem(
        item: BgCdzWorkItem,
        sectionText: String,
        isGiftsPack: Boolean,
        itemNumber: Int,
        totalItems: Int,
        sessionManager: SessionManager,
        humanModeEnabled: Boolean = true,
        aiHumanSeconds: Int? = null,
        customMinutesOverride: Int? = null,
        studentGrade: Int? = null,
    ): BgCdzResultEntry {
        val subjectLabel = item.resolvedSubjectHint().ifBlank { item.title }
        val itemTitle = "Тест $itemNumber/$totalItems • $subjectLabel"
        updateStage(
            text = "Вставляю ответы из JSON…",
            completedCount = (itemNumber - 1) * 3,
            totalCount = totalItems * 3,
            notifTitle = itemTitle,
        )
        return try {
            val derivedPage = CdzSolveClient.derivePageUrl(item.url)
            val derivedChallenge = CdzSolveClient.challengeOf(item.url)
                ?: derivedPage?.let { CdzSolveClient.challengeOf(it) }
            val fizikonTarget = derivedPage ?: item.url

            if (derivedChallenge == null && CdzFizikonClient.isFizikonUrl(fizikonTarget)) {
                val fiz = CdzFizikonClient.open(applicationContext, sessionManager, fizikonTarget)
                val tasks = fiz.tasks
                if (tasks.isEmpty()) {
                    return BgCdzResultEntry(
                        title = item.title,
                        gotScore = null,
                        maxScore = null,
                        isGiftQuest = isGiftsPack,
                        error = "в тесте Физикон нет заданий",
                    )
                }
                val parsed = parseAiScriptResponse(sectionText, tasks)
                if (parsed.answersByTaskId.isEmpty()) {
                    return BgCdzResultEntry(
                        title = item.title,
                        gotScore = null,
                        maxScore = null,
                        isGiftQuest = isGiftsPack,
                        error = sanitizeCdzErrorText(parsed.error, maxLen = 120).ifBlank { "не удалось распознать ответы" },
                    )
                }
                val (finalAnswers, delaySecPerTask) = if (isGiftsPack) {
                    parsed.answersByTaskId to 0
                } else {
                    val magicSettings = CdzAccuracyErrorInjector.load(applicationContext)
                    val injected = CdzAccuracyErrorInjector.applyControlledAccuracy(
                        answers = parsed.answersByTaskId,
                        tasks = tasks,
                        minPct = magicSettings.minAccuracyPct,
                        maxPct = magicSettings.maxAccuracyPct,
                    )
                    injected.adjustedAnswers to magicSettings.secondsPerTask
                }

                val entries = finalAnswers.entries.toList()
                var sentCount = 0
                var failedTasksCount = 0
                var lastSendError: Throwable? = null
                for ((idx, entry) in entries.withIndex()) {
                    updateStage(
                        text = "Вставляю ответы из JSON (${idx + 1}/${entries.size})…",
                        completedCount = (itemNumber - 1) * 3 + 1,
                        totalCount = totalItems * 3,
                        notifTitle = itemTitle,
                    )
                    runCatching {
                        fiz.sendAnswer(entry.key, entry.value)
                    }.onSuccess {
                        sentCount++
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        failedTasksCount++
                        lastSendError = err
                        runCatching {
                            Log.w(
                                TAG,
                                "Fizikon sendAnswer failed for task ${entry.key} (${idx + 1}/${entries.size}): ${err.message}",
                                err,
                            )
                        }
                    }
                }
                if (sentCount == 0) {
                    val errMsg = sanitizeCdzErrorText(lastSendError?.message, maxLen = 120)
                        .ifBlank { "не удалось отправить ни одного ответа" }
                    return BgCdzResultEntry(
                        title = item.title,
                        gotScore = null,
                        maxScore = null,
                        isGiftQuest = isGiftsPack,
                        error = errMsg,
                    )
                }
                if (failedTasksCount > 0) {
                    runCatching {
                        Log.w(TAG, "Fizikon '${item.title}': sent $sentCount/${entries.size}, skipped $failedTasksCount failed task(s)")
                    }
                }
                val totalWaitSec = resolveBatchItemWaitSeconds(
                    isGiftsPack = isGiftsPack,
                    humanModeEnabled = humanModeEnabled,
                    customMinutesOverride = customMinutesOverride,
                    aiHumanSeconds = aiHumanSeconds ?: parsed.aiHumanSeconds,
                    taskCount = tasks.size,
                    answeredCount = entries.size,
                    legacyDelaySecPerTask = delaySecPerTask,
                    studentGrade = studentGrade,
                    seed = buildTimingSeed(item.url, itemNumber, tasks.size),
                )
                if (totalWaitSec > 0) {
                    ensureWakeLockForWaitSec(totalWaitSec)
                    waitBeforeFinishWithCountdown(
                        totalWaitSec = totalWaitSec,
                        completedCount = (itemNumber - 1) * 3 + 2,
                        totalCount = totalItems * 3,
                        itemNumber = itemNumber,
                        totalItems = totalItems,
                        subjectOrTitle = subjectLabel,
                        isAiHumanMode = humanModeEnabled,
                    )
                }
                updateStage(
                    text = "Сдаю попытку и получаю баллы…",
                    completedCount = (itemNumber - 1) * 3 + 2,
                    totalCount = totalItems * 3,
                    notifTitle = itemTitle,
                )
                val summary = fiz.completeAttempt()
                val score = summary.optInt("raw", -1).takeIf { it >= 0 }
                val max = summary.optInt("max", -1).takeIf { it > 0 }
                runCatching {
                    ru.mesh.expressive.data.local.CdzLocalResultCache.record(
                        context = applicationContext,
                        sessionManager = sessionManager,
                        materialUuid = item.materialUuid,
                        homeworkEntryId = item.homeworkEntryId,
                        challengeId = "fizikon_${fiz.sessionId}",
                        attemptId = fiz.sessionId,
                        score = score ?: -1,
                        maxScore = max ?: -1,
                    )
                }
                BgCdzResultEntry(
                    title = item.title,
                    gotScore = score,
                    maxScore = max,
                    isGiftQuest = isGiftsPack,
                    error = null,
                    resultUrl = null,
                )
            } else {
                val client = CdzSolveClient.create(applicationContext, sessionManager, item.url)
                val challenge = CdzSolveClient.challengeOf(client.pageUrl)
                    ?: return BgCdzResultEntry(
                        title = item.title,
                        gotScore = null,
                        maxScore = null,
                        isGiftQuest = isGiftsPack,
                        error = "некорректная ссылка ЦДЗ",
                    )
                client.ensureSession()
                val attemptJson = JSONObject(client.startAttempt(challenge).toString())
                val attemptId = attemptJson.optLong("challenge_attempt_id", 0L)
                val tasks = parseTasks(attemptJson)
                if (attemptId <= 0L || tasks.isEmpty()) {
                    return BgCdzResultEntry(
                        title = item.title,
                        gotScore = null,
                        maxScore = null,
                        isGiftQuest = isGiftsPack,
                        error = "в попытке нет заданий",
                    )
                }

                val parsed = parseAiScriptResponse(sectionText, tasks)
                if (parsed.answersByTaskId.isEmpty()) {
                    return BgCdzResultEntry(
                        title = item.title,
                        gotScore = null,
                        maxScore = null,
                        isGiftQuest = isGiftsPack,
                        error = sanitizeCdzErrorText(parsed.error, maxLen = 120).ifBlank { "не удалось распознать ответы" },
                    )
                }

                val (finalAnswers, delaySecPerTask) = if (isGiftsPack) {
                    parsed.answersByTaskId to 0
                } else {
                    val magicSettings = CdzAccuracyErrorInjector.load(applicationContext)
                    val injected = CdzAccuracyErrorInjector.applyControlledAccuracy(
                        answers = parsed.answersByTaskId,
                        tasks = tasks,
                        minPct = magicSettings.minAccuracyPct,
                        maxPct = magicSettings.maxAccuracyPct,
                    )
                    injected.adjustedAnswers to magicSettings.secondsPerTask
                }

                val entries = finalAnswers.entries.toList()
                var sentCount = 0
                var failedTasksCount = 0
                var lastSendError: Throwable? = null
                for ((idx, entry) in entries.withIndex()) {
                    updateStage(
                        text = "Вставляю ответы из JSON (${idx + 1}/${entries.size})…",
                        completedCount = (itemNumber - 1) * 3 + 1,
                        totalCount = totalItems * 3,
                        notifTitle = itemTitle,
                    )
                    runCatching {
                        client.sendAnswer(
                            taskId = entry.key,
                            attemptId = attemptId,
                            answer = JsonParser.parseString(entry.value.toString()).asJsonObject,
                        )
                    }.onSuccess {
                        sentCount++
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        failedTasksCount++
                        lastSendError = err
                        runCatching {
                            Log.w(
                                TAG,
                                "CDZ sendAnswer failed for task ${entry.key} (${idx + 1}/${entries.size}): ${err.message}",
                                err,
                            )
                        }
                    }
                }

                if (sentCount == 0) {
                    val errMsg = sanitizeCdzErrorText(lastSendError?.message, maxLen = 120)
                        .ifBlank { "не удалось отправить ни одного ответа" }
                    return BgCdzResultEntry(
                        title = item.title,
                        gotScore = null,
                        maxScore = null,
                        isGiftQuest = isGiftsPack,
                        error = errMsg,
                    )
                }
                if (failedTasksCount > 0) {
                    runCatching {
                        Log.w(TAG, "CDZ '${item.title}': sent $sentCount/${entries.size}, skipped $failedTasksCount failed task(s)")
                    }
                }

                val totalWaitSec = resolveBatchItemWaitSeconds(
                    isGiftsPack = isGiftsPack,
                    humanModeEnabled = humanModeEnabled,
                    customMinutesOverride = customMinutesOverride,
                    aiHumanSeconds = aiHumanSeconds ?: parsed.aiHumanSeconds,
                    taskCount = tasks.size,
                    answeredCount = entries.size,
                    legacyDelaySecPerTask = delaySecPerTask,
                    studentGrade = studentGrade,
                    seed = buildTimingSeed(item.url, itemNumber, tasks.size),
                )
                if (totalWaitSec > 0) {
                    ensureWakeLockForWaitSec(totalWaitSec)
                    waitBeforeFinishWithCountdown(
                        totalWaitSec = totalWaitSec,
                        completedCount = (itemNumber - 1) * 3 + 2,
                        totalCount = totalItems * 3,
                        itemNumber = itemNumber,
                        totalItems = totalItems,
                        subjectOrTitle = subjectLabel,
                        isAiHumanMode = humanModeEnabled,
                    )
                }

                updateStage(
                    text = "Сдаю попытку и получаю баллы…",
                    completedCount = (itemNumber - 1) * 3 + 2,
                    totalCount = totalItems * 3,
                    notifTitle = itemTitle,
                )
                client.completeAttempt(challenge)
                updateStage(
                    text = "Сдаю попытку и получаю баллы…",
                    completedCount = itemNumber * 3,
                    totalCount = totalItems * 3,
                    notifTitle = itemTitle,
                )

                val rawResult = runCatching {
                    JSONObject(client.attemptResult(challenge, attemptId).toString())
                }.getOrNull()
                val info = rawResult?.optJSONObject("attempt_info")
                val rawScore = info?.optDouble("got_score", -1.0)?.takeIf { !it.isNaN() && it >= 0.0 }
                val rawMax = info?.optDouble("max_score", -1.0)?.takeIf { !it.isNaN() && it > 0.0 }
                val finalScoreInt = rawScore?.roundToInt()
                val finalMaxInt = rawMax?.roundToInt()
                runCatching {
                    ru.mesh.expressive.data.local.CdzLocalResultCache.record(
                        context = applicationContext,
                        sessionManager = sessionManager,
                        materialUuid = item.materialUuid,
                        homeworkEntryId = item.homeworkEntryId,
                        challengeId = challenge.takeIf { it.isNotBlank() }
                            ?: CdzSolveClient.challengeOf(item.url),
                        attemptId = attemptId,
                        score = finalScoreInt ?: -1,
                        maxScore = finalMaxInt ?: -1,
                    )
                }

                BgCdzResultEntry(
                    title = item.title,
                    gotScore = finalScoreInt,
                    maxScore = finalMaxInt,
                    isGiftQuest = isGiftsPack,
                    error = null,
                    resultUrl = "${CdzSolveClient.BASE}/exam/challenge/$challenge/attempt/$attemptId",
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            BgCdzResultEntry(
                title = item.title,
                gotScore = null,
                maxScore = null,
                isGiftQuest = isGiftsPack,
                error = sanitizeCdzErrorText(e.message, maxLen = 120).ifBlank { "сбой сдачи" },
            )
        }
    }

    private suspend fun waitBeforeFinishWithCountdown(
        totalWaitSec: Int,
        completedCount: Int,
        totalCount: Int,
        itemNumber: Int,
        totalItems: Int,
        subjectOrTitle: String,
        isAiHumanMode: Boolean,
    ) {
        val notifTitle = "Тест $itemNumber/$totalItems • $subjectOrTitle"
        var left = totalWaitSec
        while (left > 0) {
            val actionLine = if (isAiHumanMode) {
                "ИИ-таймер: ост. ${formatCountdownSec(left)}"
            } else {
                "Ответы сохранены · сдача через ${formatCountdownSec(left)}…"
            }
            updateStage(
                text = actionLine,
                completedCount = completedCount,
                totalCount = totalCount,
                notifTitle = notifTitle,
                fullStatusOverride = if (isAiHumanMode) {
                    formatHumanQueueNotificationText(itemNumber, totalItems, subjectOrTitle, left)
                } else {
                    null
                },
            )
            val stepSec = 1
            delay(stepSec * 1000L)
            left -= stepSec
            val held = synchronized(wakeLockLock) { wakeLock?.isHeld == true }
            if (!held && left > 0) {
                val remainingMs = left.toLong() * 1000L + 10L * 60L * 1000L
                acquireWakeLock(maxOf(BATCH_WAKELOCK_MS, remainingMs))
            }
        }
    }

    private suspend fun waitBetweenTestsWithCountdown(
        pauseSec: Int,
        nextItemNumber: Int,
        totalItems: Int,
        nextSubject: String,
        completedCount: Int,
        totalCount: Int,
    ) {
        val notifTitle = "Тест $nextItemNumber/$totalItems • $nextSubject"
        var left = pauseSec
        while (left > 0) {
            updateStage(
                text = "Пауза «как человек» перед тестом $nextItemNumber/$totalItems: ост. ${formatCountdownSec(left)}",
                completedCount = completedCount,
                totalCount = totalCount,
                notifTitle = notifTitle,
            )
            delay(1000L)
            left -= 1
        }
    }

    private fun buildTimingSeed(url: String, itemNumber: Int, extra: Int): Long {
        return (url.hashCode().toLong() * 31L) xor
            (itemNumber.toLong() * 131L) xor
            (extra.toLong() * 17L)
    }

    private fun formatCountdownSec(totalSec: Int): String =
        CdzHumanTimingHelper.formatCountdownCompact(totalSec)

    private fun updateStage(
        text: String,
        completedCount: Int,
        totalCount: Int,
        notifTitle: String = activeNotifTitle,
        fullStatusOverride: String? = null,
    ) {
        _statusText.value = fullStatusOverride ?: "$notifTitle • $text"
        _liveSolveStatus.value = _liveSolveStatus.value.copy(
            isRunning = true,
            currentTitle = notifTitle,
            currentAction = text,
        )
        if (!MarksNotificationManager.hasNotificationPermission(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            nm.notify(
                NOTIF_FOREGROUND_ID,
                buildProgressNotification(
                    title = notifTitle,
                    contentText = text,
                    current = completedCount,
                    total = totalCount,
                ),
            )
        }
    }

    private fun postExportSummaryNotification(
        title: String,
        shortLine: String,
        bigText: String,
        includeQuickActions: Boolean = false,
    ) {
        if (!MarksNotificationManager.hasNotificationPermission(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val builder = Notification.Builder(this, CHANNEL_SUMMARY_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(shortLine)
            .setStyle(Notification.BigTextStyle().bigText(bigText))
            .setAutoCancel(true)
            .setContentIntent(buildOpenAppPendingIntent(this))

        if (includeQuickActions) {
            val adv = VibeAdvancedSettingsStore.load(applicationContext)
            val openAiIntent = Intent(Intent.ACTION_VIEW, Uri.parse(adv.resolveExternalAiUrl())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openAiPi = PendingIntent.getActivity(
                this,
                REQ_OPEN_EXTERNAL_AI,
                openAiIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                Notification.Action.Builder(
                    null,
                    "Открыть ${adv.preferredExternalAi.label}",
                    openAiPi,
                ).build(),
            )

            val submitClipboardIntent = Intent(this, MainActivity::class.java).apply {
                action = ACTION_SUBMIT_CLIPBOARD_FROM_NOTIFICATION
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val submitClipboardPi = PendingIntent.getActivity(
                this,
                REQ_SUBMIT_CLIPBOARD,
                submitClipboardIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                Notification.Action.Builder(
                    null,
                    "Сдать JSON из буфера",
                    submitClipboardPi,
                ).build(),
            )
        }

        runCatching { nm.notify(NOTIF_SUMMARY_ID, builder.build()) }
    }

    private fun postSummaryNotification(
        results: List<BgCdzResultEntry>,
        title: String = "Сдача ответов ЦДЗ завершена",
        extraFooter: String? = null,
    ) {
        if (!MarksNotificationManager.hasNotificationPermission(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val baseSummary = formatBatchScoreSummary(results)
        val summaryText = if (!extraFooter.isNullOrBlank()) {
            "$baseSummary\n${extraFooter.trim()}"
        } else {
            baseSummary
        }
        val okCount = results.count { it.error == null }
        val shortLine = "Выполнено: $okCount из ${results.size}"

        val notification = Notification.Builder(this, CHANNEL_SUMMARY_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(shortLine)
            .setStyle(Notification.BigTextStyle().bigText(summaryText))
            .setAutoCancel(true)
            .setContentIntent(buildOpenCdzStatsPendingIntent(this))
            .build()

        runCatching { nm.notify(NOTIF_SUMMARY_ID, notification) }
    }

    private fun buildProgressNotification(
        title: String,
        contentText: String,
        current: Int,
        total: Int,
    ): Notification {
        val cancelIntent = Intent(this, CdzBackgroundSolveService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPi = PendingIntent.getService(
            this,
            REQ_CANCEL,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val safeTotal = total.coerceAtLeast(1)
        val safeCurrent = current.coerceIn(0, safeTotal)
        val pct = ((safeCurrent.toDouble() / safeTotal.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)

        return Notification.Builder(this, CHANNEL_BG_ID)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(title)
            .setContentText(contentText)
            .setSubText("$pct%")
            .setStyle(Notification.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(safeTotal, safeCurrent, false)
            .setContentIntent(buildOpenAppPendingIntent(this))
            .addAction(Notification.Action.Builder(null, "Отмена", cancelPi).build())
            .build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val jobToCancel = synchronized(workerLock) {
            val prev = workerJob
            workerJob = null
            _isRunning.value = false
            _statusText.value = ""
            _liveSolveStatus.value = _liveSolveStatus.value.copy(
                isRunning = false,
                currentAction = "",
            )
            stopServiceCleanly()
            prev
        }
        jobToCancel?.cancel()
    }

    private fun enterForeground(notification: Notification): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_FOREGROUND_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIF_FOREGROUND_ID, notification)
            }
            true
        }.getOrElse {
            _isRunning.value = false
            _statusText.value = ""
            _liveSolveStatus.value = _liveSolveStatus.value.copy(
                isRunning = false,
                currentAction = "",
            )
            stopServiceCleanly()
            false
        }
    }

    private fun stopServiceCleanly() {
        releaseWakeLock()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val clampedMs = timeoutMs.coerceIn(60_000L, MAX_WAKELOCK_MS)
        synchronized(wakeLockLock) {
            val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
            }.also { wakeLock = it }
            runCatching {
                wl.acquire(clampedMs)
            }
        }
    }

    private fun ensureWakeLockForWaitSec(totalWaitSec: Int) {
        if (totalWaitSec <= 0) return
        val estimatedDelayMs = totalWaitSec.toLong() * 1000L
        val desiredMs = maxOf(BATCH_WAKELOCK_MS, estimatedDelayMs + 10L * 60L * 1000L)
            .coerceAtMost(MAX_WAKELOCK_MS)
        acquireWakeLock(desiredMs)
    }

    private fun releaseWakeLock() {
        synchronized(wakeLockLock) {
            runCatching {
                wakeLock?.let { if (it.isHeld) it.release() }
            }
            wakeLock = null
        }
    }

    override fun onDestroy() {
        val jobToCancel = synchronized(workerLock) {
            val prev = workerJob
            workerJob = null
            prev
        }
        jobToCancel?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        _isRunning.value = false
        _statusText.value = ""
        _liveSolveStatus.value = _liveSolveStatus.value.copy(
            isRunning = false,
            currentAction = "",
        )
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_BG_ID = "cdz_magic_bg_channel_v2"
        const val ACTION_OPEN_CDZ_STATS = "ru.mesh.vibediary.ACTION_OPEN_CDZ_STATS"
        const val ACTION_SUBMIT_CLIPBOARD_FROM_NOTIFICATION = "ru.mesh.vibediary.ACTION_SUBMIT_CLIPBOARD_FROM_NOTIFICATION"
        private const val CHANNEL_SUMMARY_ID = "cdz_magic_bg_summary_channel"

        private const val NOTIF_FOREGROUND_ID = 4401
        private const val NOTIF_SUMMARY_ID = 4402
        private const val REQ_CANCEL = 4403
        private const val REQ_OPEN_APP = 4404
        private const val REQ_OPEN_STATS = 4405
        private const val REQ_OPEN_EXTERNAL_AI = 4406
        private const val REQ_SUBMIT_CLIPBOARD = 4407

        private const val TAG = "CdzBackgroundSolveSvc"
        private const val PREFS_LAST_EXPORT = "cdz_last_export_batch"
        private const val KEY_LAST_EXPORT_ITEMS = "items_json"
        private const val KEY_LAST_EXPORT_PROMPT = "last_prompt"
        private const val KEY_LAST_EXPORT_SUMMARY = "last_summary"
        private const val KEY_BATCH_HUMAN_TIMING = "batch_human_timing_enabled"

        private const val BATCH_WAKELOCK_MS = 45L * 60L * 1000L
        private const val MAX_WAKELOCK_MS = 6L * 60L * 60L * 1000L
        private const val WAKE_LOCK_TAG = "VibeDiary:CdzMagicBgWakeLock"

        private const val ACTION_EXPORT_COLLAGES = "ru.mesh.expressive.cdz.magic.ACTION_EXPORT_COLLAGES"
        private const val ACTION_SUBMIT_PREFILLED = "ru.mesh.expressive.cdz.magic.ACTION_SUBMIT_PREFILLED"
        private const val ACTION_CANCEL = "ru.mesh.expressive.cdz.magic.ACTION_CANCEL"

        private val queueLock = Any()
        private val pendingExportQueue = ArrayDeque<BgCdzWorkItem>()
        private var pendingPrefilledRequest: PrefilledSubmitRequest? = null
        private var pendingHumanModeOverride: Boolean? = null
        private var pendingCustomMinutesOverride: Map<Int, Int>? = null
        @Volatile
        private var lastExportedItemsCache: List<BgCdzWorkItem> = emptyList()
        @Volatile
        private var metaRestoredFromPrefs: Boolean = false

        private val _batchHumanTimingEnabled = MutableStateFlow(true)
        val batchHumanTimingEnabled: StateFlow<Boolean> = _batchHumanTimingEnabled.asStateFlow()

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _statusText = MutableStateFlow("")
        val statusText: StateFlow<String> = _statusText.asStateFlow()

        private val _lastExportedPrompt = MutableStateFlow<String?>(null)
        val lastExportedPrompt: StateFlow<String?> = _lastExportedPrompt.asStateFlow()

        private val _lastExportSummary = MutableStateFlow<String?>(null)
        val lastExportSummary: StateFlow<String?> = _lastExportSummary.asStateFlow()

        private val _liveSolveStatus = MutableStateFlow(BgLiveSolveStatus())
        val liveSolveStatus: StateFlow<BgLiveSolveStatus> = _liveSolveStatus.asStateFlow()

        private val _lastFailedItems = MutableStateFlow<List<BgCdzWorkItem>>(emptyList())
        val lastFailedItems: StateFlow<List<BgCdzWorkItem>> = _lastFailedItems.asStateFlow()

        private val _lastFailedSummary = MutableStateFlow<List<String>>(emptyList())
        val lastFailedSummary: StateFlow<List<String>> = _lastFailedSummary.asStateFlow()

        private val TEST_SECTION_HEADER_REGEX = Regex(
            """(?imu)^[ \t]*(?:#{1,6}\s*|={2,}\s*|-{2,}\s*|\*{2}\s*)?(?:тест|test)\s*(?:#|№)?\s*(\d+)(?:\b[^\n]*)?$""",
        )
        private val FENCED_BLOCK_REGEX = Regex(
            """```(?:[a-zA-Z][a-zA-Z0-9_-]*[ \t]*(?:\r?\n|[ \t]+))?\s*([\s\S]*?)```""",
            RegexOption.IGNORE_CASE,
        )

        /**
         * Чистый JVM-тестируемый разделитель ответов по тестам для пакетной сдачи JSON / скриптов.
         * Поддерживает:
         * - одиночный тест (возвращает исходный блок как есть);
         * - JSON `{"tests": [...]}` или `{"1": {...}, "2": {...}}`;
         * - секции с заголовками `### Тест 1`, `=== Тест 1 ===`, `Тест 1:`;
         * - несколько fenced code-блоков.
         */
        fun splitPrefilledAnswersByTest(rawText: String, testCount: Int): List<String> {
            if (testCount <= 0) return emptyList()
            val trimmed = rawText.trim()
            if (trimmed.isBlank()) return List(testCount) { "" }

            // 1. Try JSON multi-test container first so {"tests": [...]} also unwraps when testCount == 1
            trySplitMultiTestJson(trimmed, testCount)?.let { return it }

            if (testCount == 1) return listOf(trimmed)

            // 2. Unwrap single outer ```text ... ``` fence if present before scanning headers
            val unwrapped = unwrapSingleOuterFence(trimmed)
            trySplitBySectionHeaders(unwrapped, testCount)?.let { return it }
            if (unwrapped != trimmed) {
                trySplitBySectionHeaders(trimmed, testCount)?.let { return it }
            }

            // 3. Multiple fenced blocks matching tests
            val fencedBlocks = FENCED_BLOCK_REGEX.findAll(trimmed)
                .map { it.groupValues[1].trim() }
                .filter { it.isNotBlank() }
                .toList()
            if (fencedBlocks.size >= 2) {
                return List(testCount) { idx -> fencedBlocks.getOrElse(idx) { "" } }
            }

            // 4. Fallback: put whole text into test 1
            return List(testCount) { idx -> if (idx == 0) trimmed else "" }
        }

        private fun unwrapSingleOuterFence(raw: String): String {
            val matches = FENCED_BLOCK_REGEX.findAll(raw).toList()
            if (matches.size == 1) {
                val inner = matches[0].groupValues[1].trim()
                if (inner.isNotBlank()) return inner
            }
            return raw
        }

        private fun extractBalancedJsonCandidate(raw: String): String? {
            for (match in FENCED_BLOCK_REGEX.findAll(raw)) {
                val block = match.groupValues[1].trim()
                val sanitized = CdzHumanTimingHelper.sanitizeRelaxedJson(block).trim()
                if (sanitized.startsWith("{") && runCatching { JSONObject(sanitized) }.isSuccess) return sanitized
                if (sanitized.startsWith("[") && runCatching { JSONArray(sanitized) }.isSuccess) return sanitized
                findValidBalancedJsonSlice(block)?.let { return it }
            }
            return findValidBalancedJsonSlice(raw)
        }

        private fun findValidBalancedJsonSlice(raw: String): String? {
            var bestObject: String? = null
            var bestArray: String? = null
            var pos = 0
            while (pos < raw.length) {
                val ch = raw[pos]
                if (ch != '{' && ch != '[') {
                    pos++
                    continue
                }
                val end = findBalancedEnd(raw, pos)
                if (end != null) {
                    val slice = CdzHumanTimingHelper.sanitizeRelaxedJson(raw.substring(pos, end + 1))
                    val isValid = if (ch == '{') {
                        runCatching { JSONObject(slice) }.isSuccess
                    } else {
                        runCatching { JSONArray(slice) }.isSuccess
                    }
                    if (isValid) {
                        if (ch == '{') {
                            if (bestObject == null || slice.length > bestObject.length) bestObject = slice
                        } else {
                            if (bestArray == null || slice.length > bestArray.length) bestArray = slice
                        }
                        pos = end + 1
                        continue
                    }
                }
                pos++
            }
            return bestObject ?: bestArray
        }

        private fun findBalancedEnd(raw: String, start: Int): Int? {
            val openChar = raw[start]
            val closeChar = if (openChar == '{') '}' else ']'
            var depth = 0
            var inString = false
            var escaped = false
            for (i in start until raw.length) {
                val ch = raw[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (ch == '\\' && inString) {
                    escaped = true
                    continue
                }
                if (ch == '"') {
                    inString = !inString
                    continue
                }
                if (!inString) {
                    if (ch == openChar) depth++
                    else if (ch == closeChar) {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            return null
        }

        private fun trySplitMultiTestJson(raw: String, testCount: Int): List<String>? {
            val candidate = extractBalancedJsonCandidate(raw)?.trim() ?: return null
            if (candidate.startsWith("{")) {
                val obj = runCatching { JSONObject(candidate) }.getOrNull() ?: return null

                // Pattern A: {"tests": [ ... ]}
                val testsArr = obj.optJSONArray("tests")
                if (testsArr != null && testsArr.length() > 0) {
                    val slots = MutableList(testCount) { "" }
                    for (i in 0 until testsArr.length()) {
                        val elem = testsArr.opt(i) ?: continue
                        val explicitNum = if (elem is JSONObject) {
                            extractTestIndexFromObj(elem)
                        } else {
                            null
                        }
                        val slotIdx = (explicitNum ?: (i + 1)) - 1
                        if (slotIdx in 0 until testCount) {
                            slots[slotIdx] = when (elem) {
                                is String -> elem.trim()
                                else -> elem.toString()
                            }
                        }
                    }
                    if (slots.any { it.isNotBlank() }) return slots
                }

                // Pattern B: {"1": {"answers": ...}, "2": ...} or {"test1": ..., "Тест 2": ...}
                val slots = MutableList(testCount) { "" }
                var matchedStructuredTests = 0
                val explicitTestPrefixRegex = Regex("""^(?:тест|test)\s*[_#№-]?\s*(\d+)$""", RegexOption.IGNORE_CASE)
                val keyRegex = Regex("""^(?:(?:тест|test)\s*[_#№-]?\s*)?(\d+)$""", RegexOption.IGNORE_CASE)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val cleanKey = key.trim()
                    val m = keyRegex.matchEntire(cleanKey) ?: continue
                    val num = m.groupValues[1].toIntOrNull() ?: continue
                    if (num !in 1..testCount) continue
                    val value = obj.opt(key) ?: continue
                    val hasExplicitTestPrefix = explicitTestPrefixRegex.matches(cleanKey)
                    val isStructuredTestVal = if (testCount == 1 && !hasExplicitTestPrefix) {
                        // Avoid misinterpreting a single-test answer map like {"1": ["a","b"], "2": "42"}
                        // or {"1": {"a": "1"}} as a multi-test wrapper.
                        (value is JSONObject && (value.has("answers") || value.has("tasks") || value.has("solutions") || value.has("test"))) ||
                            (value is JSONArray && value.length() > 0 && (0 until value.length()).all { value.optJSONObject(it) != null }) ||
                            (value is String && Regex("""^\s*1[).]\s*""").containsMatchIn(value))
                    } else {
                        value is JSONObject ||
                            value is JSONArray ||
                            (value is String && (value.contains('\n') || Regex("""^\s*1[).]\s*""").containsMatchIn(value)))
                    }
                    if (isStructuredTestVal) {
                        slots[num - 1] = if (value is String) value.trim() else value.toString()
                        matchedStructuredTests++
                    }
                }
                if (matchedStructuredTests > 0) {
                    val singleHijackInMultiBlock = testCount > 1 &&
                        matchedStructuredTests == 1 &&
                        (TEST_SECTION_HEADER_REGEX.containsMatchIn(raw) || FENCED_BLOCK_REGEX.findAll(raw).count() >= 2)
                    if (!singleHijackInMultiBlock) return slots
                }
            } else if (candidate.startsWith("[")) {
                val arr = runCatching { JSONArray(candidate) }.getOrNull() ?: return null
                if (arr.length() > 0) {
                    var hasStructuredTestObject = false
                    var allElementsAreArrays = true
                    var nonNullCount = 0
                    for (i in 0 until arr.length()) {
                        val el = arr.opt(i) ?: continue
                        if (el == JSONObject.NULL) continue
                        nonNullCount++
                        if (el !is JSONArray) {
                            allElementsAreArrays = false
                        }
                        if (el is JSONObject && (el.has("answers") || el.has("tasks") || el.has("solutions") || el.has("test"))) {
                            hasStructuredTestObject = true
                        }
                    }
                    // Не принимаем обычный массив ответов одного теста вроде ["a", "42", ["b", "c"]] за массив тестов
                    val looksLikeTestArray = hasStructuredTestObject ||
                        (testCount > 1 && nonNullCount > 0 && allElementsAreArrays)
                    if (looksLikeTestArray) {
                        val slots = MutableList(testCount) { "" }
                        for (i in 0 until arr.length()) {
                            val el = arr.opt(i) ?: continue
                            val explicitNum = if (el is JSONObject) extractTestIndexFromObj(el) else null
                            val slotIdx = (explicitNum ?: (i + 1)) - 1
                            if (slotIdx in 0 until testCount) {
                                slots[slotIdx] = if (el is String) el.trim() else el.toString()
                            }
                        }
                        if (slots.any { it.isNotBlank() }) return slots
                    }
                }
            }
            return null
        }

        private fun extractTestIndexFromObj(obj: JSONObject): Int? {
            val raw = obj.opt("test") ?: obj.opt("test_number") ?: obj.opt("testNumber") ?: obj.opt("index") ?: obj.opt("num")
            return when (raw) {
                is Number -> raw.toInt()
                is String -> raw.trim().toIntOrNull()
                else -> null
            }
        }

        private fun trySplitBySectionHeaders(raw: String, testCount: Int): List<String>? {
            val matches = TEST_SECTION_HEADER_REGEX.findAll(raw).toList()
            if (matches.isEmpty()) return null
            val slots = MutableList(testCount) { "" }
            for (i in matches.indices) {
                val match = matches[i]
                val bodyStart = match.range.last + 1
                val bodyEnd = if (i + 1 < matches.size) matches[i + 1].range.first else raw.length
                val body = raw.substring(bodyStart, bodyEnd).trim()
                if (body.isBlank()) continue
                val num = match.groupValues[1].toIntOrNull()
                val slotIdx = when {
                    num != null && num in 1..testCount -> num - 1
                    i < testCount -> i
                    else -> -1
                }
                if (slotIdx in 0 until testCount) {
                    slots[slotIdx] = if (slots[slotIdx].isBlank()) body else "${slots[slotIdx]}\n$body"
                }
            }
            return slots.takeIf { list -> list.any { it.isNotBlank() } }
        }

        /**
         * Чистый JVM-тестируемый форматтер итогового уведомления с точными баллами каждого ЦДЗ.
         */
        fun formatBatchScoreSummary(results: List<BgCdzResultEntry>): String {
            if (results.isEmpty()) return "Нет обработанных тестов ЦДЗ."
            return results.joinToString("\n") { entry ->
                val cleanTitle = entry.title.trim().ifBlank { "ЦДЗ" }
                when {
                    !entry.error.isNullOrBlank() -> {
                        val cleanErr = sanitizeCdzErrorText(entry.error).ifBlank { "сбой" }
                        "• $cleanTitle: ошибка ($cleanErr)"
                    }
                    entry.gotScore != null && entry.maxScore != null && entry.maxScore > 0 -> {
                        val pct = ((entry.gotScore.toDouble() / entry.maxScore.toDouble()) * 100.0)
                            .roundToInt()
                            .coerceIn(0, 100)
                        "• $cleanTitle: ${entry.gotScore} из ${entry.maxScore} ($pct%)"
                    }
                    else -> "• $cleanTitle: сдано"
                }
            }
        }

        /**
         * Pure JVM-testable formatter for live batch queue notification status line.
         * Example: `"Тест 2/4 • Алгебра • ИИ-таймер: ост. 4м 20с"`.
         */
        fun formatHumanQueueNotificationText(
            itemNumber: Int,
            totalItems: Int,
            subjectOrTitle: String,
            remainingSec: Int,
        ): String {
            val cleanSubject = subjectOrTitle.trim().ifBlank { "ЦДЗ #$itemNumber" }
            val safeTotal = totalItems.coerceAtLeast(1)
            val safeNum = itemNumber.coerceIn(1, safeTotal)
            return "Тест $safeNum/$safeTotal • $cleanSubject • ИИ-таймер: ост. ${CdzHumanTimingHelper.formatCountdownCompact(remainingSec)}"
        }

        /**
         * Pure JVM-testable resolver for per-item wait seconds in batch queue submission.
         */
        fun resolveBatchItemWaitSeconds(
            isGiftsPack: Boolean,
            humanModeEnabled: Boolean,
            customMinutesOverride: Int?,
            aiHumanSeconds: Int?,
            taskCount: Int,
            answeredCount: Int,
            legacyDelaySecPerTask: Int,
            studentGrade: Int?,
            seed: Long,
        ): Int {
            if (isGiftsPack || !humanModeEnabled) return 0
            if (customMinutesOverride != null) {
                if (customMinutesOverride <= 0) return 0
                val clampedSec = CdzHumanTimingHelper.clampHumanMinutesToSeconds(customMinutesOverride.toDouble())
                return CdzHumanTimingHelper.applyHumanJitter(clampedSec, seed)
            }
            if (aiHumanSeconds != null && aiHumanSeconds > 0) {
                val clampedSec = CdzHumanTimingHelper.clampHumanSeconds(aiHumanSeconds.toDouble())
                return CdzHumanTimingHelper.applyHumanJitter(clampedSec, seed)
            }
            if (legacyDelaySecPerTask > 0) {
                val raw = (legacyDelaySecPerTask.toLong() * answeredCount.coerceAtLeast(1).toLong())
                    .coerceIn(CdzHumanTimingHelper.MIN_HUMAN_SECONDS.toLong(), CdzHumanTimingHelper.MAX_HUMAN_SECONDS.toLong())
                    .toInt()
                return CdzHumanTimingHelper.applyHumanJitter(raw, seed)
            }
            return CdzHumanTimingHelper.resolveTimingEstimate(
                aiSeconds = null,
                taskCount = taskCount.coerceAtLeast(1),
                gradeNumber = studentGrade,
                seed = seed,
            ).jitteredSeconds
        }

        fun setBatchHumanTimingMode(context: Context?, enabled: Boolean) {
            _batchHumanTimingEnabled.value = enabled
            if (context != null) {
                runCatching {
                    context.applicationContext
                        .getSharedPreferences(PREFS_LAST_EXPORT, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_BATCH_HUMAN_TIMING, enabled)
                        .apply()
                }
            }
        }

        fun setPendingSubmitTimingOverrides(
            humanModeEnabled: Boolean,
            customMinutesByIndex: Map<Int, Int> = emptyMap(),
        ) {
            synchronized(queueLock) {
                pendingHumanModeOverride = humanModeEnabled
                pendingCustomMinutesOverride = customMinutesByIndex.toMap()
            }
        }

        private fun restoreLastExportMeta(context: Context) {
            if (metaRestoredFromPrefs && !_lastExportedPrompt.value.isNullOrBlank()) return
            runCatching {
                val prefs = context.applicationContext
                    .getSharedPreferences(PREFS_LAST_EXPORT, Context.MODE_PRIVATE)
                val savedPrompt = prefs.getString(KEY_LAST_EXPORT_PROMPT, null)?.takeIf { it.isNotBlank() }
                val savedSummary = prefs.getString(KEY_LAST_EXPORT_SUMMARY, null)?.takeIf { it.isNotBlank() }
                _batchHumanTimingEnabled.value = prefs.getBoolean(KEY_BATCH_HUMAN_TIMING, true)
                if (_lastExportedPrompt.value.isNullOrBlank() && savedPrompt != null) {
                    _lastExportedPrompt.value = savedPrompt
                }
                if (_lastExportSummary.value.isNullOrBlank() && savedSummary != null) {
                    _lastExportSummary.value = savedSummary
                }
                metaRestoredFromPrefs = true
            }
        }

        fun restoreLastExportState(context: Context) {
            restoreLastExportMeta(context)
            getLastExportedItems(context)
        }

        fun getLastExportedPrompt(context: Context): String? {
            if (_lastExportedPrompt.value.isNullOrBlank()) {
                restoreLastExportMeta(context)
            }
            return _lastExportedPrompt.value?.takeIf { it.isNotBlank() }
        }

        fun getLastExportSummary(context: Context): String? {
            if (_lastExportSummary.value.isNullOrBlank()) {
                restoreLastExportMeta(context)
            }
            return _lastExportSummary.value?.takeIf { it.isNotBlank() }
        }

        fun getLastExportedItems(context: Context): List<BgCdzWorkItem> {
            restoreLastExportMeta(context)
            val cached = lastExportedItemsCache
            if (cached.isNotEmpty()) return cached
            val raw = runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_LAST_EXPORT, Context.MODE_PRIVATE)
                    .getString(KEY_LAST_EXPORT_ITEMS, null)
            }.getOrNull() ?: return emptyList()
            val parsed = runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val url = obj.optString("url").trim()
                        if (url.isBlank()) continue
                        add(
                            BgCdzWorkItem(
                                title = obj.optString("title").trim().ifBlank { "ЦДЗ #${i + 1}" },
                                url = url,
                                isGiftQuest = obj.optBoolean("isGiftQuest", false),
                                subject = obj.optString("subject").trim(),
                                materialUuid = obj.optString("materialUuid").trim().takeIf { it.isNotBlank() },
                                homeworkEntryId = obj.optLong("homeworkEntryId", 0L).takeIf { it > 0L },
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) {
                lastExportedItemsCache = parsed
            }
            return parsed
        }

        private fun saveLastExportedState(
            context: Context,
            items: List<BgCdzWorkItem>,
            prompt: String?,
            summary: String?,
        ) {
            val clean = items.filter { it.url.isNotBlank() }
            lastExportedItemsCache = clean
            metaRestoredFromPrefs = true
            runCatching {
                val arr = JSONArray()
                clean.forEach { item ->
                    arr.put(
                        JSONObject()
                            .put("title", item.title)
                            .put("url", item.url)
                            .put("isGiftQuest", item.isGiftQuest)
                            .put("subject", item.subject)
                            .put("materialUuid", item.materialUuid ?: "")
                            .put("homeworkEntryId", item.homeworkEntryId ?: 0L),
                    )
                }
                val editor = context.applicationContext
                    .getSharedPreferences(PREFS_LAST_EXPORT, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_EXPORT_ITEMS, arr.toString())
                if (!prompt.isNullOrBlank()) {
                    editor.putString(KEY_LAST_EXPORT_PROMPT, prompt)
                } else {
                    editor.remove(KEY_LAST_EXPORT_PROMPT)
                }
                if (!summary.isNullOrBlank()) {
                    editor.putString(KEY_LAST_EXPORT_SUMMARY, summary)
                } else {
                    editor.remove(KEY_LAST_EXPORT_SUMMARY)
                }
                editor.apply()
            }
        }

        fun startExportCollagesForItems(
            context: Context,
            items: List<BgCdzWorkItem>,
        ) {
            val cleanItems = items.filter { it.url.isNotBlank() }
            if (cleanItems.isEmpty()) return

            synchronized(queueLock) {
                pendingExportQueue.clear()
                pendingExportQueue.addAll(cleanItems)
            }
            val appCtx = context.applicationContext
            ensureChannels(appCtx)
            val intent = Intent(appCtx, CdzBackgroundSolveService::class.java).apply {
                action = ACTION_EXPORT_COLLAGES
            }
            runCatching { ContextCompat.startForegroundService(appCtx, intent) }
                .onFailure {
                    synchronized(queueLock) { pendingExportQueue.clear() }
                }
        }

        fun startSubmitPrefilledAnswers(
            context: Context,
            items: List<BgCdzWorkItem>,
            rawAnswersText: String,
            isGiftsPack: Boolean,
            useHumanTiming: Boolean? = null,
            customMinutesByIndex: Map<Int, Int>? = null,
        ) {
            val cleanItems = items
                .filter { it.url.isNotBlank() }
                .map { item ->
                    if (isGiftsPack && !item.isGiftQuest) item.copy(isGiftQuest = true) else item
                }
            if (cleanItems.isEmpty() || rawAnswersText.isBlank()) return

            val appCtx = context.applicationContext
            restoreLastExportMeta(appCtx)

            synchronized(queueLock) {
                val consumedHumanOverride = if (useHumanTiming == null) pendingHumanModeOverride else useHumanTiming
                val consumedCustomOverride = if (customMinutesByIndex == null) pendingCustomMinutesOverride else customMinutesByIndex
                pendingHumanModeOverride = null
                pendingCustomMinutesOverride = null

                val hasExplicitAiTiming = !isGiftsPack &&
                    CdzHumanTimingHelper.parseBatchHumanSeconds(rawAnswersText, cleanItems.size).isNotEmpty()
                val resolvedHumanMode = when {
                    isGiftsPack -> false
                    consumedHumanOverride != null -> consumedHumanOverride
                    hasExplicitAiTiming -> true
                    else -> _batchHumanTimingEnabled.value
                }

                pendingPrefilledRequest = PrefilledSubmitRequest(
                    items = cleanItems,
                    rawAnswersText = rawAnswersText,
                    isGiftsPack = isGiftsPack,
                    humanModeEnabled = resolvedHumanMode,
                    customMinutesByIndex = consumedCustomOverride.orEmpty(),
                )
            }
            ensureChannels(appCtx)
            val intent = Intent(appCtx, CdzBackgroundSolveService::class.java).apply {
                action = ACTION_SUBMIT_PREFILLED
            }
            runCatching { ContextCompat.startForegroundService(appCtx, intent) }
                .onFailure {
                    synchronized(queueLock) { pendingPrefilledRequest = null }
                }
        }

        fun clearLastFailedItems() {
            _lastFailedItems.value = emptyList()
            _lastFailedSummary.value = emptyList()
        }

        fun cancel(context: Context) {
            stop(context)
        }

        fun stop(context: Context) {
            clearAllQueues()
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, CdzBackgroundSolveService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { appCtx.startService(intent) }
                .onFailure { runCatching { appCtx.stopService(Intent(appCtx, CdzBackgroundSolveService::class.java)) } }
        }

        private fun drainExportQueue(): List<BgCdzWorkItem> = synchronized(queueLock) {
            val out = pendingExportQueue.toList()
            pendingExportQueue.clear()
            out
        }

        private fun peekPrefilledRequest(): PrefilledSubmitRequest? = synchronized(queueLock) {
            pendingPrefilledRequest
        }

        private fun drainPrefilledRequest(): PrefilledSubmitRequest? = synchronized(queueLock) {
            val req = pendingPrefilledRequest
            pendingPrefilledRequest = null
            req
        }

        private fun peekNextExportTitle(): String? = synchronized(queueLock) {
            pendingExportQueue.firstOrNull()?.title?.takeIf { it.isNotBlank() }
        }

        private fun exportQueueSnapshotSize(): Int = synchronized(queueLock) {
            pendingExportQueue.size
        }

        private fun clearAllQueues() = synchronized(queueLock) {
            pendingExportQueue.clear()
            pendingPrefilledRequest = null
            pendingHumanModeOverride = null
            pendingCustomMinutesOverride = null
        }

        private fun buildOpenAppPendingIntent(context: Context): PendingIntent {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                REQ_OPEN_APP,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun buildOpenCdzStatsPendingIntent(context: Context): PendingIntent {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_CDZ_STATS
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                REQ_OPEN_STATS,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun ensureChannels(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_BG_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_BG_ID,
                        "Коллажи и сдача ЦДЗ (фон)",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = "Показывает прогресс сборки коллажей и сдачи ответов ЦДЗ в статус-баре"
                        setSound(null, null)
                        enableVibration(false)
                        setShowBadge(false)
                    },
                )
            }
            if (nm.getNotificationChannel(CHANNEL_SUMMARY_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_SUMMARY_ID,
                        "Итоги сдачи ЦДЗ",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = "Итоговые баллы по каждому сданному в фоне тесту ЦДЗ"
                    },
                )
            }
        }
    }
}

/**
 * Персистентное хранилище статистики решённых в фоне ЦДЗ (`SharedPreferences("cdz_solved_stats")`).
 * Null-safe для JVM-тестов.
 */
object CdzSolvedStatsStore {
    private const val PREFS_NAME = "cdz_solved_stats"
    private const val KEY_RECORDS_JSON = "records_json"
    private const val MAX_RECORDS = 150

    private val lock = Any()
    private val _recordsFlow = MutableStateFlow<List<CdzBackgroundSolveService.CdzSolvedRecord>>(emptyList())
    val recordsFlow: StateFlow<List<CdzBackgroundSolveService.CdzSolvedRecord>> = _recordsFlow.asStateFlow()

    fun loadAll(context: Context?): List<CdzBackgroundSolveService.CdzSolvedRecord> {
        if (context == null) return _recordsFlow.value
        val parsed = synchronized(lock) {
            val prefs = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull()
            val raw = prefs?.getString(KEY_RECORDS_JSON, null)
            parseRecords(raw)
        }
        _recordsFlow.value = parsed
        return parsed
    }

    fun recordFromEntry(
        context: Context?,
        entry: CdzBackgroundSolveService.BgCdzResultEntry,
        timestampMs: Long = System.currentTimeMillis(),
    ): CdzBackgroundSolveService.CdzSolvedRecord {
        val pct = if (entry.gotScore != null && entry.maxScore != null && entry.maxScore > 0) {
            ((entry.gotScore.toDouble() / entry.maxScore.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            null
        }
        val record = CdzBackgroundSolveService.CdzSolvedRecord(
            id = "${timestampMs}_${entry.title.hashCode()}",
            title = entry.title.trim().ifBlank { "ЦДЗ" },
            gotScore = entry.gotScore,
            maxScore = entry.maxScore,
            percentage = pct,
            timestampMs = timestampMs,
            isGiftOrTournament = entry.isGiftQuest,
            resultUrl = entry.resultUrl?.takeIf { it.isNotBlank() },
        )
        recordSolved(context, record)
        return record
    }

    fun recordSolved(context: Context?, record: CdzBackgroundSolveService.CdzSolvedRecord) {
        val updated = synchronized(lock) {
            val base = if (context != null) {
                val prefs = runCatching {
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                }.getOrNull()
                parseRecords(prefs?.getString(KEY_RECORDS_JSON, null))
            } else {
                _recordsFlow.value
            }
            val next = (listOf(record) + base.filterNot { it.id == record.id }).take(MAX_RECORDS)
            if (context != null) {
                runCatching {
                    context.applicationContext
                        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_RECORDS_JSON, serializeRecords(next))
                        .apply()
                }
            }
            next
        }
        _recordsFlow.value = updated
    }

    fun clearAll(context: Context?) {
        synchronized(lock) {
            if (context != null) {
                runCatching {
                    context.applicationContext
                        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .remove(KEY_RECORDS_JSON)
                        .apply()
                }
            }
        }
        _recordsFlow.value = emptyList()
    }

    fun serializeRecords(records: List<CdzBackgroundSolveService.CdzSolvedRecord>): String {
        val arr = JSONArray()
        records.forEach { rec ->
            val obj = JSONObject()
                .put("id", rec.id)
                .put("title", rec.title)
                .put("timestampMs", rec.timestampMs)
                .put("isGiftOrTournament", rec.isGiftOrTournament)
            if (rec.gotScore != null) obj.put("gotScore", rec.gotScore)
            if (rec.maxScore != null) obj.put("maxScore", rec.maxScore)
            if (rec.percentage != null) obj.put("percentage", rec.percentage)
            if (!rec.resultUrl.isNullOrBlank()) obj.put("resultUrl", rec.resultUrl)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun parseRecords(rawJson: String?): List<CdzBackgroundSolveService.CdzSolvedRecord> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(rawJson) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<CdzBackgroundSolveService.CdzSolvedRecord>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim().ifBlank { "rec_$i" }
            val title = obj.optString("title").trim().ifBlank { "ЦДЗ" }
            val ts = obj.optLong("timestampMs", 0L)
            val got = if (obj.has("gotScore") && !obj.isNull("gotScore")) obj.optInt("gotScore") else null
            val max = if (obj.has("maxScore") && !obj.isNull("maxScore")) obj.optInt("maxScore") else null
            val pct = if (obj.has("percentage") && !obj.isNull("percentage")) obj.optInt("percentage") else null
            val isGift = obj.optBoolean("isGiftOrTournament", false)
            val url = obj.optString("resultUrl").trim().takeIf { it.isNotBlank() }
            out += CdzBackgroundSolveService.CdzSolvedRecord(
                id = id,
                title = title,
                gotScore = got,
                maxScore = max,
                percentage = pct,
                timestampMs = ts,
                isGiftOrTournament = isGift,
                resultUrl = url,
            )
        }
        return out.sortedByDescending { it.timestampMs }
    }
}
