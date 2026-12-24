package ru.mesh.expressive.util

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.CustomClubItem
import ru.mesh.expressive.data.notifications.EveningBackpackReminderManager
import ru.mesh.expressive.data.notifications.HotPointsReminderManager
import ru.mesh.expressive.data.study.FlashcardDeck
import ru.mesh.expressive.data.study.FlashcardsStore
import ru.mesh.expressive.widget.CustomDashboardWidgetProvider

data class LessonNoteBackup(
    @SerializedName("text")
    val text: String = "",
    @SerializedName("photoUri")
    val photoUri: String = "",
)

data class VibeBackupPreferences(
    @SerializedName("themeMode") val themeMode: String = "SYSTEM",
    @SerializedName("isAmoledDark") val isAmoledDark: Boolean = false,
    @SerializedName("isMonetEnabled") val isMonetEnabled: Boolean = true,
    @SerializedName("accentPresetId") val accentPresetId: String = "MONET",
    @SerializedName("customAccentArgb") val customAccentArgb: Int = 0xFF6750A4.toInt(),
    @SerializedName("appFontId") val appFontId: String = "SYSTEM",
    @SerializedName("appFontScale") val appFontScale: Float = 1.0f,
    @SerializedName("appFontWeightDelta") val appFontWeightDelta: Int = 0,
    @SerializedName("cardCornerScale") val cardCornerScale: Float = 1.0f,
    @SerializedName("isTranslucentCards") val isTranslucentCards: Boolean = false,
    @SerializedName("cardOpacity") val cardOpacity: Float = 0.75f,
    @SerializedName("dockOpacity") val dockOpacity: Float = 1.0f,
    @SerializedName("dockStyle") val dockStyle: String = "CONNECTED",
    @SerializedName("dockRightAction") val dockRightAction: String = "SETTINGS",
    @SerializedName("menuStyle") val menuStyle: String = "NEW",
    @SerializedName("searchPlacement") val searchPlacement: String = "HEADER_LEFT",
    @SerializedName("eventsFeedPlacement") val eventsFeedPlacement: String = "HEADER_PROFILE_LEFT",
    @SerializedName("dockTabsOrder") val dockTabsOrder: String = "DASHBOARD,SCHEDULE,HOMEWORK,MARKS",
    @SerializedName("drawerVisibleTabs") val drawerVisibleTabs: String = "",
    @SerializedName("dashboardBlocksOrder") val dashboardBlocksOrder: String? = null,
    @SerializedName("startTab") val startTab: String = "DASHBOARD",
    @SerializedName("isCompactSchedule") val isCompactSchedule: Boolean = false,
    @SerializedName("hideExtraActivities") val hideExtraActivities: Boolean = false,
    @SerializedName("showWeightedGpa") val showWeightedGpa: Boolean = true,
    @SerializedName("hideCompletedQuests") val hideCompletedQuests: Boolean = false,
    @SerializedName("enableSpringPhysics") val enableSpringPhysics: Boolean = true,
    @SerializedName("hideEmptyScheduleDays") val hideEmptyScheduleDays: Boolean = false,
    @SerializedName("hapticFeedbackEnabled") val hapticFeedbackEnabled: Boolean = true,
    @SerializedName("hideCompletedHomework") val hideCompletedHomework: Boolean = false,
    @SerializedName("studyPeriodMode") val studyPeriodMode: String = "AUTO",
    @SerializedName("gpaTargetScore") val gpaTargetScore: Float = 4.60f,
    @SerializedName("isManualRoundingOverride") val isManualRoundingOverride: Boolean = false,
    @SerializedName("manualRoundingLimit3") val manualRoundingLimit3: Float = 2.60f,
    @SerializedName("manualRoundingLimit4") val manualRoundingLimit4: Float = 3.60f,
    @SerializedName("manualRoundingLimit5") val manualRoundingLimit5: Float = 4.60f,
    @SerializedName("autoRefreshIntervalMinutes") val autoRefreshIntervalMinutes: Int = 15,
    @SerializedName("bypassVpnForNetwork") val bypassVpnForNetwork: Boolean = false,
    @SerializedName("antiStressMode") val antiStressMode: Boolean = false,
    @SerializedName("liveLessonStatusEnabled") val liveLessonStatusEnabled: Boolean = false,
    @SerializedName("mealsLowBalanceThresholdRub") val mealsLowBalanceThresholdRub: Int = 100,
    @SerializedName("mealsDailyLimitRub") val mealsDailyLimitRub: Int = 0,
    @SerializedName("isSnowEnabled") val isSnowEnabled: Boolean = false,
    @SerializedName("snowMode") val snowMode: String = "HEADER",
    @SerializedName("snowOverCards") val snowOverCards: Boolean = false,
    @SerializedName("snowShape") val snowShape: String = "CIRCLE",
    @SerializedName("snowCustomCount") val snowCustomCount: Int = 60,
    @SerializedName("snowCustomSpeed") val snowCustomSpeed: Float = 65f,
    @SerializedName("snowCustomWind") val snowCustomWind: Float = 25f,
    @SerializedName("snowCustomSize") val snowCustomSize: Float = 1.0f,
    @SerializedName("customClubs") val customClubs: List<CustomClubItem> = emptyList(),
    @SerializedName("cdzSystemStyleEnabled") val cdzSystemStyleEnabled: Boolean = false,
    @SerializedName("cdzConfirmAnswers") val cdzConfirmAnswers: Boolean = true,
    @SerializedName("marksNotifyEnabled") val marksNotifyEnabled: Boolean = false,
    @SerializedName("marksNotifyNew") val marksNotifyNew: Boolean = true,
    @SerializedName("marksNotifyChanged") val marksNotifyChanged: Boolean = true,
    @SerializedName("marksNotifyPoint") val marksNotifyPoint: Boolean = true,
    @SerializedName("marksNotifyPointExpiring") val marksNotifyPointExpiring: Boolean = true,
    @SerializedName("marksNotifyFinal") val marksNotifyFinal: Boolean = true,
    @SerializedName("marksNotifyBirthdays") val marksNotifyBirthdays: Boolean = true,
    @SerializedName("marksNotifyShowDetails") val marksNotifyShowDetails: Boolean = true,
    @SerializedName("marksNotifyShowGpaDelta") val marksNotifyShowGpaDelta: Boolean = true,
    @SerializedName("marksNotifyQuietHours") val marksNotifyQuietHours: Boolean = true,
    @SerializedName("marksNotifyIntervalMin") val marksNotifyIntervalMin: Int = 2,
    @SerializedName("marksNotifyValues") val marksNotifyValues: List<Int> = listOf(2, 3, 4, 5),
    @SerializedName("scheduleNotifyChanges") val scheduleNotifyChanges: Boolean = true,
)

data class VibeBackupPayload(
    @SerializedName("app")
    val app: String = APP_MARKER,
    @SerializedName("schemaVersion")
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    @SerializedName("exportedAtMs")
    val exportedAtMs: Long = System.currentTimeMillis(),
    @SerializedName("preferences")
    val preferences: VibeBackupPreferences? = null,
    @SerializedName("mealsCycleHistory")
    val mealsCycleHistory: Map<String, CachedDayMenu> = emptyMap(),
    @SerializedName("mealsNotifyConfig")
    val mealsNotifyConfig: MealsNotificationConfig? = null,
    @SerializedName("preLessonAlertConfig")
    val preLessonAlertConfig: PreLessonAlertConfig? = null,
    @SerializedName("subjectNotes")
    val subjectNotes: Map<String, String> = emptyMap(),
    @SerializedName("lessonNotes")
    val lessonNotes: Map<String, LessonNoteBackup> = emptyMap(),
    @SerializedName("advancedSettings")
    val advancedSettings: VibeAdvancedSettings? = null,
    @SerializedName("flashcardDecks")
    val flashcardDecks: List<FlashcardDeck> = emptyList(),
    @SerializedName("studyNotes")
    val studyNotes: Map<String, String> = emptyMap(),
) {
    companion object {
        const val APP_MARKER = "VibeDiaryBackup"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class VibeBackupSummary(
    val schemaVersion: Int,
    val exportedAtMs: Long,
    val hasPreferences: Boolean,
    val aiEndpointsCount: Int = 0,
    val aiThreadsCount: Int = 0,
    val mealsHistoryDays: Int,
    val subjectNotesCount: Int,
    val lessonNotesCount: Int,
)

/**
 * Полный бэкап и восстановление настроек VibeДневник в 1 JSON-файл (#19):
 * - Настройки приложения и темы (SessionManager, без токенов/куки входа)
 * - Кэш 3-недельного цикла «Завтрак и обед» и настройки пушей (MealsCycleStore)
 * - Настройки уведомлений за 5 мин до урока (PreLessonAlertManager)
 * - Личные заметки по предметам/учителям (SubjectTeacherNotesStore) и заметки к урокам
 */
object VibeBackupManager {

    private val prettyGson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val compactGson: Gson = Gson()

    /**
     * Pure JVM-testable сериализация структуры бэкапа в JSON.
     */
    fun serializePayload(payload: VibeBackupPayload): String =
        prettyGson.toJson(payload)

    /**
     * Pure JVM-testable парсинг и валидация JSON бэкапа.
     */
    fun parsePayload(json: String): Result<VibeBackupPayload> {
        val trimmed = json.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Файл бэкапа пуст"))
        }
        return runCatching {
            val parsed = compactGson.fromJson(trimmed, VibeBackupPayload::class.java)
                ?: throw IllegalArgumentException("Не удалось разобрать JSON бэкапа")
            if (parsed.schemaVersion <= 0) {
                throw IllegalArgumentException("Некорректная версия формата бэкапа")
            }
            if (parsed.preferences == null &&
                parsed.mealsCycleHistory.isEmpty() &&
                parsed.subjectNotes.isEmpty() &&
                parsed.lessonNotes.isEmpty() &&
                parsed.advancedSettings == null &&
                parsed.flashcardDecks.isEmpty() &&
                parsed.studyNotes.isNullOrEmpty()
            ) {
                throw IllegalArgumentException("В файле нет данных VibeДневник")
            }
            parsed
        }
    }

    /**
     * Pure JVM-testable сводка по содержимому бэкапа.
     */
    fun summarizePayload(payload: VibeBackupPayload): VibeBackupSummary {
        return VibeBackupSummary(
            schemaVersion = payload.schemaVersion,
            exportedAtMs = payload.exportedAtMs,
            hasPreferences = payload.preferences != null,
            aiEndpointsCount = 0,
            aiThreadsCount = 0,
            mealsHistoryDays = payload.mealsCycleHistory.size,
            subjectNotesCount = payload.subjectNotes.size,
            lessonNotesCount = payload.lessonNotes.size,
        )
    }

    /**
     * Экспортирует все локальные данные приложения в один JSON-файл.
     */
    fun exportJson(
        context: Context,
        sessionManager: SessionManager = SessionManager(context),
    ): String {
        val appCtx = context.applicationContext
        val prefsSnapshot = capturePreferences(sessionManager)
        val mealsHistory = MealsCycleStore.loadHistory(appCtx)
        val mealsNotify = MealsSmartAnalyzer.loadNotificationConfig(appCtx)
        val preLessonConfig = PreLessonAlertManager.load(appCtx)
        val subjectNotes = SubjectTeacherNotesStore.getAllNotes(appCtx)
        val lessonNotes = sessionManager.getAllLessonNotes().mapValues { (_, pair) ->
            LessonNoteBackup(text = pair.first, photoUri = pair.second)
        }
        val advancedSettings = VibeAdvancedSettingsStore.load(appCtx)
        val flashcardDecks = runCatching { FlashcardsStore.loadDecks(appCtx) }.getOrDefault(emptyList())
        val studyNotes = StudyNotesStore.load(appCtx)

        val payload = VibeBackupPayload(
            app = VibeBackupPayload.APP_MARKER,
            schemaVersion = VibeBackupPayload.CURRENT_SCHEMA_VERSION,
            exportedAtMs = System.currentTimeMillis(),
            preferences = prefsSnapshot,
            mealsCycleHistory = mealsHistory,
            mealsNotifyConfig = mealsNotify,
            preLessonAlertConfig = preLessonConfig,
            subjectNotes = subjectNotes,
            lessonNotes = lessonNotes,
            advancedSettings = advancedSettings,
            flashcardDecks = flashcardDecks,
            studyNotes = studyNotes,
        )
        return serializePayload(payload)
    }

    /**
     * Восстанавливает настройки, цикл питания, заметки, карточки и расширенные параметры из 1 JSON-файла.
     */
    fun importJson(
        context: Context,
        json: String,
        sessionManager: SessionManager = SessionManager(context),
    ): Result<VibeBackupSummary> {
        val appCtx = context.applicationContext
        val parsed = parsePayload(json).getOrElse { return Result.failure(it) }

        return runCatching {
            // 1. Настройки и тема
            parsed.preferences?.let {
                applyPreferences(sessionManager, it)
                MarksNotificationManager.schedulePeriodicSync(appCtx, sessionManager)
            }

            // 2. Кэш цикла «Завтрак и обед» и уведомления
            if (parsed.mealsCycleHistory.isNotEmpty()) {
                val merged = MealsCycleStore.loadHistory(appCtx).toMutableMap()
                merged.putAll(parsed.mealsCycleHistory)
                MealsCycleStore.saveHistoryMap(appCtx, merged)
            }
            parsed.mealsNotifyConfig?.let { cfg ->
                MealsSmartAnalyzer.schedule(appCtx, cfg)
            }

            // 3. Настройки уведомлений за 5 минут до урока
            parsed.preLessonAlertConfig?.let { preCfg ->
                PreLessonAlertManager.save(appCtx, preCfg)
            }

            // 4. Заметки к предметам/учителям и заметки к урокам
            if (parsed.subjectNotes.isNotEmpty()) {
                SubjectTeacherNotesStore.importAllNotes(appCtx, parsed.subjectNotes)
            }
            parsed.lessonNotes.forEach { (key, note) ->
                sessionManager.saveLessonNote(key, note.text, note.photoUri)
            }

            // 5. Расширенные настройки (брифинг, рюкзак, замены, виджет, внешний ИИ для коллажей)
            parsed.advancedSettings?.let { adv ->
                VibeAdvancedSettingsStore.save(appCtx, adv)
                runCatching { EveningBackpackReminderManager.scheduleFromSettings(appCtx) }
                runCatching { HotPointsReminderManager.rescheduleFromCache(appCtx) }
                runCatching { ScheduleChangeNotificationHelper.reschedulePendingDigests(appCtx) }
                runCatching { CustomDashboardWidgetProvider.requestUpdateAll(appCtx) }
            }

            // 6. Офлайн карточки (FlashcardsStore)
            if (!parsed.flashcardDecks.isNullOrEmpty()) {
                val store = FlashcardsStore.forContext(appCtx)
                parsed.flashcardDecks.forEach { deck ->
                    runCatching { store.saveDeck(deck) }
                }
            }

            // 7. Офлайн-шпаргалка (StudyNotesStore: заметки к предметам, ДЗ и урокам)
            if (!parsed.studyNotes.isNullOrEmpty()) {
                StudyNotesStore.importAllNotes(appCtx, parsed.studyNotes)
            }

            summarizePayload(parsed)
        }
    }

    private fun capturePreferences(sm: SessionManager): VibeBackupPreferences =
        VibeBackupPreferences(
            themeMode = sm.themeMode,
            isAmoledDark = sm.isAmoledDark,
            isMonetEnabled = sm.isMonetEnabled,
            accentPresetId = sm.accentPresetId,
            customAccentArgb = sm.customAccentArgb,
            appFontId = sm.appFontId,
            appFontScale = sm.appFontScale,
            appFontWeightDelta = sm.appFontWeightDelta,
            cardCornerScale = sm.cardCornerScale,
            isTranslucentCards = sm.isTranslucentCards,
            cardOpacity = sm.cardOpacity,
            dockOpacity = sm.dockOpacity,
            dockStyle = sm.dockStyle,
            dockRightAction = sm.dockRightAction,
            menuStyle = sm.menuStyle,
            searchPlacement = sm.searchPlacement,
            eventsFeedPlacement = sm.eventsFeedPlacement,
            dockTabsOrder = sm.dockTabsOrder,
            drawerVisibleTabs = sm.drawerVisibleTabs,
            dashboardBlocksOrder = sm.dashboardBlocksOrder,
            startTab = sm.startTab,
            isCompactSchedule = sm.isCompactSchedule,
            hideExtraActivities = sm.hideExtraActivities,
            showWeightedGpa = sm.showWeightedGpa,
            hideCompletedQuests = sm.hideCompletedQuests,
            enableSpringPhysics = sm.enableSpringPhysics,
            hideEmptyScheduleDays = sm.hideEmptyScheduleDays,
            hapticFeedbackEnabled = sm.hapticFeedbackEnabled,
            hideCompletedHomework = sm.hideCompletedHomework,
            studyPeriodMode = sm.studyPeriodMode,
            gpaTargetScore = sm.gpaTargetScore,
            isManualRoundingOverride = sm.isManualRoundingOverride,
            manualRoundingLimit3 = sm.manualRoundingLimit3,
            manualRoundingLimit4 = sm.manualRoundingLimit4,
            manualRoundingLimit5 = sm.manualRoundingLimit5,
            autoRefreshIntervalMinutes = sm.autoRefreshIntervalMinutes,
            bypassVpnForNetwork = sm.bypassVpnForNetwork,
            antiStressMode = sm.antiStressMode,
            liveLessonStatusEnabled = sm.liveLessonStatusEnabled,
            mealsLowBalanceThresholdRub = sm.mealsLowBalanceThresholdRub,
            mealsDailyLimitRub = sm.mealsDailyLimitRub,
            isSnowEnabled = sm.isSnowEnabled,
            snowMode = sm.snowMode,
            snowOverCards = sm.snowOverCards,
            snowShape = sm.snowShape,
            snowCustomCount = sm.snowCustomCount,
            snowCustomSpeed = sm.snowCustomSpeed,
            snowCustomWind = sm.snowCustomWind,
            snowCustomSize = sm.snowCustomSize,
            customClubs = sm.customClubs,
            cdzSystemStyleEnabled = sm.cdzSystemStyleEnabled,
            cdzConfirmAnswers = sm.cdzConfirmAnswers,
            marksNotifyEnabled = sm.marksNotifyEnabled,
            marksNotifyNew = sm.marksNotifyNew,
            marksNotifyChanged = sm.marksNotifyChanged,
            marksNotifyPoint = sm.marksNotifyPoint,
            marksNotifyPointExpiring = sm.marksNotifyPointExpiring,
            marksNotifyFinal = sm.marksNotifyFinal,
            marksNotifyBirthdays = sm.marksNotifyBirthdays,
            marksNotifyShowDetails = sm.marksNotifyShowDetails,
            marksNotifyShowGpaDelta = sm.marksNotifyShowGpaDelta,
            marksNotifyQuietHours = sm.marksNotifyQuietHours,
            marksNotifyIntervalMin = sm.marksNotifyIntervalMin,
            marksNotifyValues = sm.marksNotifyValues.sorted(),
            scheduleNotifyChanges = sm.scheduleNotifyChanges,
        )

    private fun applyPreferences(sm: SessionManager, p: VibeBackupPreferences) {
        sm.themeMode = p.themeMode
        sm.isAmoledDark = p.isAmoledDark
        sm.isMonetEnabled = p.isMonetEnabled
        sm.accentPresetId = p.accentPresetId
        sm.customAccentArgb = p.customAccentArgb
        sm.appFontId = p.appFontId
        sm.appFontScale = p.appFontScale
        sm.appFontWeightDelta = p.appFontWeightDelta
        sm.cardCornerScale = p.cardCornerScale
        sm.isTranslucentCards = p.isTranslucentCards
        sm.cardOpacity = p.cardOpacity
        sm.dockOpacity = p.dockOpacity
        sm.dockStyle = p.dockStyle
        sm.dockRightAction = p.dockRightAction
        sm.menuStyle = p.menuStyle
        sm.searchPlacement = p.searchPlacement
        sm.eventsFeedPlacement = p.eventsFeedPlacement
        if (p.dockTabsOrder.isNotBlank()) {
            val cleaned = p.dockTabsOrder.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != "AUTH" && it != "AI_CHAT" }
                .distinct()
                .take(5)
            sm.dockTabsOrder = if (cleaned.size >= 2) cleaned.joinToString(",") else "DASHBOARD,SCHEDULE,HOMEWORK,MARKS"
        }
        if (p.drawerVisibleTabs.isNotBlank()) sm.drawerVisibleTabs = p.drawerVisibleTabs
        sm.dashboardBlocksOrder = p.dashboardBlocksOrder
        if (p.startTab.isNotBlank()) sm.startTab = p.startTab
        sm.isCompactSchedule = p.isCompactSchedule
        sm.hideExtraActivities = p.hideExtraActivities
        sm.showWeightedGpa = p.showWeightedGpa
        sm.hideCompletedQuests = p.hideCompletedQuests
        sm.enableSpringPhysics = p.enableSpringPhysics
        sm.hideEmptyScheduleDays = p.hideEmptyScheduleDays
        sm.hapticFeedbackEnabled = p.hapticFeedbackEnabled
        sm.hideCompletedHomework = p.hideCompletedHomework
        sm.studyPeriodMode = p.studyPeriodMode
        sm.gpaTargetScore = p.gpaTargetScore
        sm.isManualRoundingOverride = p.isManualRoundingOverride
        sm.manualRoundingLimit3 = p.manualRoundingLimit3
        sm.manualRoundingLimit4 = p.manualRoundingLimit4
        sm.manualRoundingLimit5 = p.manualRoundingLimit5
        sm.autoRefreshIntervalMinutes = p.autoRefreshIntervalMinutes
        sm.bypassVpnForNetwork = p.bypassVpnForNetwork
        sm.antiStressMode = p.antiStressMode
        sm.liveLessonStatusEnabled = p.liveLessonStatusEnabled
        sm.mealsLowBalanceThresholdRub = p.mealsLowBalanceThresholdRub
        sm.mealsDailyLimitRub = p.mealsDailyLimitRub
        sm.isSnowEnabled = p.isSnowEnabled
        sm.snowMode = p.snowMode
        sm.snowOverCards = p.snowOverCards
        sm.snowShape = p.snowShape
        sm.snowCustomCount = p.snowCustomCount
        sm.snowCustomSpeed = p.snowCustomSpeed
        sm.snowCustomWind = p.snowCustomWind
        sm.snowCustomSize = p.snowCustomSize
        if (p.customClubs.isNotEmpty()) sm.customClubs = p.customClubs
        sm.cdzSystemStyleEnabled = p.cdzSystemStyleEnabled
        sm.cdzConfirmAnswers = p.cdzConfirmAnswers
        sm.marksNotifyEnabled = p.marksNotifyEnabled
        sm.marksNotifyNew = p.marksNotifyNew
        sm.marksNotifyChanged = p.marksNotifyChanged
        sm.marksNotifyPoint = p.marksNotifyPoint
        sm.marksNotifyPointExpiring = p.marksNotifyPointExpiring
        sm.marksNotifyFinal = p.marksNotifyFinal
        sm.marksNotifyBirthdays = p.marksNotifyBirthdays
        sm.marksNotifyShowDetails = p.marksNotifyShowDetails
        sm.marksNotifyShowGpaDelta = p.marksNotifyShowGpaDelta
        sm.marksNotifyQuietHours = p.marksNotifyQuietHours
        sm.marksNotifyIntervalMin = p.marksNotifyIntervalMin
        if (p.marksNotifyValues.isNotEmpty()) sm.marksNotifyValues = p.marksNotifyValues.toSet()
        sm.scheduleNotifyChanges = p.scheduleNotifyChanges
    }
}
