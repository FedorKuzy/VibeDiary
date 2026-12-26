package ru.mesh.expressive.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ExternalAiTarget(
    val id: String,
    val label: String,
    val defaultUrl: String,
) {
    @SerializedName("CHATGPT")
    CHATGPT("CHATGPT", "ChatGPT", "https://chatgpt.com/"),

    @SerializedName("DEEPSEEK")
    DEEPSEEK("DEEPSEEK", "DeepSeek", "https://chat.deepseek.com/"),

    @SerializedName("GEMINI")
    GEMINI("GEMINI", "Gemini", "https://gemini.google.com/"),

    @SerializedName("PERPLEXITY")
    PERPLEXITY("PERPLEXITY", "Perplexity", "https://www.perplexity.ai/"),

    @SerializedName("CLAUDE")
    CLAUDE("CLAUDE", "Claude", "https://claude.ai/"),

    @SerializedName("CUSTOM")
    CUSTOM("CUSTOM", "Свой URL", "https://chatgpt.com/"),
    ;

    companion object {
        fun fromId(raw: String?): ExternalAiTarget =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: CHATGPT
    }
}

enum class CustomWidgetStyle(
    val id: String,
    val label: String,
) {
    @SerializedName("GLASS")
    GLASS("GLASS", "Стекло"),

    @SerializedName("AMOLED")
    AMOLED("AMOLED", "AMOLED"),

    @SerializedName("GRADIENT")
    GRADIENT("GRADIENT", "Градиент"),

    @SerializedName("DYNAMIC")
    DYNAMIC("DYNAMIC", "Динамика"),
    ;

    companion object {
        fun fromId(raw: String?): CustomWidgetStyle =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: GLASS
    }
}

data class CustomWidgetConfig(
    @SerializedName("title")
    val title: String = "Мой день",
    @SerializedName("style")
    val style: CustomWidgetStyle = CustomWidgetStyle.GLASS,
    @SerializedName("opacityPercent")
    val opacityPercent: Int = 82,
    @SerializedName("cornerRadiusDp")
    val cornerRadiusDp: Int = 22,
    @SerializedName("accentHex")
    val accentHex: String = "#6750A4",
    @SerializedName("compactMode")
    val compactMode: Boolean = false,
    @SerializedName("showNextLesson")
    val showNextLesson: Boolean = true,
    @SerializedName("showGpaAndHotPoints")
    val showGpaAndHotPoints: Boolean = true,
    @SerializedName("showHomeworkAndCdz")
    val showHomeworkAndCdz: Boolean = true,
    @SerializedName("showTodayMeal")
    val showTodayMeal: Boolean = true,
    @SerializedName("showHolidaysCountdown")
    val showHolidaysCountdown: Boolean = false,
    @SerializedName("showQrQuickButton")
    val showQrQuickButton: Boolean = true,
) {
    fun normalized(): CustomWidgetConfig = copy(
        title = title.trim().take(28).ifBlank { "Мой день" },
        opacityPercent = opacityPercent.coerceIn(35, 100),
        cornerRadiusDp = cornerRadiusDp.coerceIn(8, 32),
        accentHex = if (Regex("^#[0-9A-Fa-f]{6}$").matches(accentHex.trim())) accentHex.trim().uppercase() else "#6750A4",
    )
}

enum class ScheduleNotifyDeliveryMode(
    val id: String,
    val label: String,
) {
    @SerializedName("SCHEDULED_DIGEST")
    SCHEDULED_DIGEST("SCHEDULED_DIGEST", "Сводка (21:00 / 07:00)"),

    @SerializedName("IMMEDIATE")
    IMMEDIATE("IMMEDIATE", "Сразу (ночью в 07:00)"),
    ;

    companion object {
        fun fromId(raw: String?): ScheduleNotifyDeliveryMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: SCHEDULED_DIGEST
    }
}

data class SubjectReplacementIgnoreRule(
    @SerializedName("subject")
    val subject: String,
    @SerializedName("hideAllMentionsInUi")
    val hideAllMentionsInUi: Boolean = true,
    @SerializedName("ignoreTeacherReplace")
    val ignoreTeacherReplace: Boolean = true,
    @SerializedName("ignoreRoomChange")
    val ignoreRoomChange: Boolean = false,
    @SerializedName("ignoreSubjectReplace")
    val ignoreSubjectReplace: Boolean = false,
    @SerializedName("ignoreCanceled")
    val ignoreCanceled: Boolean = false,
    @SerializedName("ignoreAdded")
    val ignoreAdded: Boolean = false,
) {
    fun matchesSubject(candidateSubject: String?): Boolean {
        val ruleClean = subject.trim()
        val targetClean = candidateSubject?.trim().orEmpty()
        if (ruleClean.isBlank() || targetClean.isBlank()) return false
        return targetClean.equals(ruleClean, ignoreCase = true) ||
            targetClean.contains(ruleClean, ignoreCase = true)
    }
}

data class VibeAdvancedSettings(
    // #8 Утренний брифинг на Главной
    @SerializedName("morningBriefingEnabled")
    val morningBriefingEnabled: Boolean = true,
    @SerializedName("morningBriefingUntilHour")
    val morningBriefingUntilHour: Int = 23,

    // #9 Вечерний сбор рюкзака (можно выключить!)
    @SerializedName("eveningBackpackEnabled")
    val eveningBackpackEnabled: Boolean = false,
    @SerializedName("eveningBackpackHour")
    val eveningBackpackHour: Int = 20,
    @SerializedName("eveningBackpackMinute")
    val eveningBackpackMinute: Int = 30,

    // #3 Горящие точки (долги)
    @SerializedName("hotPointsReminderEnabled")
    val hotPointsReminderEnabled: Boolean = true,
    @SerializedName("hotPointsDaysBefore")
    val hotPointsDaysBefore: Int = 2,
    @SerializedName("hotPointsReminderHour")
    val hotPointsReminderHour: Int = 18,

    // #1 План спасения оценок
    @SerializedName("gradeRescueTargetGpa")
    val gradeRescueTargetGpa: Double = 4.5,

    // #10 Лимит пропусков по предметам
    @SerializedName("attendanceWarningPercent")
    val attendanceWarningPercent: Int = 20,

    // #5 Внешний ИИ для уведомления «Коллаж + JSON»
    @SerializedName("preferredExternalAi")
    val preferredExternalAi: ExternalAiTarget = ExternalAiTarget.CHATGPT,
    @SerializedName("customExternalAiUrl")
    val customExternalAiUrl: String = "",

    // Автоопределение цикла еды (0 = Авто, 7..28 = вручную)
    @SerializedName("mealCycleAutoDetect")
    val mealCycleAutoDetect: Boolean = true,
    @SerializedName("mealCycleManualDays")
    val mealCycleManualDays: Int = 21,

    // Конструктор кастомного виджета рабочего стола
    @SerializedName("customWidget")
    val customWidget: CustomWidgetConfig = CustomWidgetConfig(),

    // Замены уроков: фильтры по видам, скрытие по предметам и расписание сводки (21:00 / 07:00)
    @SerializedName("scheduleNotifySubjectReplaced")
    val scheduleNotifySubjectReplaced: Boolean = true,
    @SerializedName("scheduleNotifyTeacherReplaced")
    val scheduleNotifyTeacherReplaced: Boolean = true,
    @SerializedName("scheduleNotifyRoomChanged")
    val scheduleNotifyRoomChanged: Boolean = true,
    @SerializedName("scheduleNotifyLessonCanceled")
    val scheduleNotifyLessonCanceled: Boolean = true,
    @SerializedName("scheduleNotifyLessonAdded")
    val scheduleNotifyLessonAdded: Boolean = true,
    @SerializedName("hideTeacherReplacementBadgeGlobally")
    val hideTeacherReplacementBadgeGlobally: Boolean = false,
    @SerializedName("ignoredReplacementRules")
    val ignoredReplacementRules: List<SubjectReplacementIgnoreRule> = emptyList(),
    @SerializedName("scheduleDeliveryMode")
    val scheduleDeliveryMode: ScheduleNotifyDeliveryMode = ScheduleNotifyDeliveryMode.SCHEDULED_DIGEST,
    @SerializedName("scheduleEveningDigestHour")
    val scheduleEveningDigestHour: Int = 21,
    @SerializedName("scheduleEveningDigestMinute")
    val scheduleEveningDigestMinute: Int = 0,
    @SerializedName("scheduleMorningDigestHour")
    val scheduleMorningDigestHour: Int = 7,
    @SerializedName("scheduleMorningDigestMinute")
    val scheduleMorningDigestMinute: Int = 0,
    @SerializedName("scheduleImmediateSameDay")
    val scheduleImmediateSameDay: Boolean = true,

    // Авто-сбор звёзд и QR «Москвёнок» офлайн / предзагрузка по урокам
    @SerializedName("autoClaimStarsEnabled")
    val autoClaimStarsEnabled: Boolean = true,
    @SerializedName("moskvenokOfflineGraceMode")
    val moskvenokOfflineGraceMode: Boolean = true,
    @SerializedName("moskvenokPreFetchMinutesBefore")
    val moskvenokPreFetchMinutesBefore: Int = 5,
    @SerializedName("moskvenokLessonPreFetchEnabled")
    val moskvenokLessonPreFetchEnabled: Boolean = true,
    @SerializedName("moskvenokBeforeFirstLessonMin")
    val moskvenokBeforeFirstLessonMin: Int = 15,
    @SerializedName("moskvenokBeforeLastLessonEndMin")
    val moskvenokBeforeLastLessonEndMin: Int = 15,
    @SerializedName("moskvenokExcludeExtraLessons")
    val moskvenokExcludeExtraLessons: Boolean = true,

    // Полная кастомизация VibeДневник v4.4+
    @SerializedName("scheduleViewMode")
    val scheduleViewMode: String = "ROADMAP",
    @SerializedName("uiCardCornerRadiusDp")
    val uiCardCornerRadiusDp: Int = 22,
    @SerializedName("uiDensityMode")
    val uiDensityMode: String = "STANDARD",
    @SerializedName("uiAccentPreset")
    val uiAccentPreset: String = "DEFAULT",
    @SerializedName("uiGlassBlurPercent")
    val uiGlassBlurPercent: Int = 100,
    @SerializedName("uiShowNextRoomHero")
    val uiShowNextRoomHero: Boolean = true,
    @SerializedName("marksCompactGrid")
    val marksCompactGrid: Boolean = true,
    @SerializedName("remainingLessonsGoalHintEnabled")
    val remainingLessonsGoalHintEnabled: Boolean = false,
) {
    fun resolveExternalAiUrl(): String {
        if (preferredExternalAi == ExternalAiTarget.CUSTOM) {
            val trimmed = customExternalAiUrl.trim()
            if (trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true)
            ) {
                return trimmed
            }
        }
        return preferredExternalAi.defaultUrl
    }

    fun normalized(): VibeAdvancedSettings = copy(
        morningBriefingUntilHour = morningBriefingUntilHour.coerceIn(9, 23),
        eveningBackpackHour = eveningBackpackHour.coerceIn(15, 23),
        eveningBackpackMinute = eveningBackpackMinute.coerceIn(0, 59),
        hotPointsDaysBefore = hotPointsDaysBefore.coerceIn(1, 7),
        hotPointsReminderHour = hotPointsReminderHour.coerceIn(8, 22),
        gradeRescueTargetGpa = gradeRescueTargetGpa.coerceIn(2.5, 5.0),
        attendanceWarningPercent = attendanceWarningPercent.coerceIn(5, 60),
        mealCycleManualDays = mealCycleManualDays.coerceIn(5, 35),
        customWidget = (customWidget ?: CustomWidgetConfig()).normalized(),
        ignoredReplacementRules = (ignoredReplacementRules ?: emptyList())
            .mapNotNull { rule ->
                val clean = (rule.subject ?: "").trim().take(64)
                if (clean.isBlank()) null else rule.copy(subject = clean)
            }
            .distinctBy { it.subject.lowercase() },
        scheduleDeliveryMode = scheduleDeliveryMode ?: ScheduleNotifyDeliveryMode.SCHEDULED_DIGEST,
        scheduleEveningDigestHour = scheduleEveningDigestHour.coerceIn(16, 23),
        scheduleEveningDigestMinute = scheduleEveningDigestMinute.coerceIn(0, 59),
        scheduleMorningDigestHour = scheduleMorningDigestHour.coerceIn(5, 11),
        scheduleMorningDigestMinute = scheduleMorningDigestMinute.coerceIn(0, 59),
        moskvenokPreFetchMinutesBefore = moskvenokPreFetchMinutesBefore.coerceIn(1, 30),
        moskvenokBeforeFirstLessonMin = moskvenokBeforeFirstLessonMin.coerceIn(0, 60),
        moskvenokBeforeLastLessonEndMin = moskvenokBeforeLastLessonEndMin.coerceIn(0, 60),
        scheduleViewMode = when (scheduleViewMode?.trim()?.uppercase()) {
            "LIST" -> "LIST"
            "ROADMAP_3D" -> "ROADMAP_3D"
            "TIKTOK_BENTO" -> "TIKTOK_BENTO"
            else -> "ROADMAP"
        },
        uiCardCornerRadiusDp = uiCardCornerRadiusDp.coerceIn(12, 32),
        uiDensityMode = when (uiDensityMode?.trim()?.uppercase()) {
            "COMPACT" -> "COMPACT"
            "COZY" -> "COZY"
            else -> "STANDARD"
        },
        uiAccentPreset = when (uiAccentPreset?.trim()?.uppercase()) {
            "OCEAN" -> "OCEAN"
            "EMERALD" -> "EMERALD"
            "SUNSET" -> "SUNSET"
            "BERRY" -> "BERRY"
            "MONO" -> "MONO"
            else -> "DEFAULT"
        },
        uiGlassBlurPercent = uiGlassBlurPercent.coerceIn(0, 100),
    )
}

/**
 * Центральное null-safe хранилище расширенных настроек VibeДневник v4.4+
 * (Утренний брифинг, Вечерний рюкзак, Горящие точки, План спасения оценок,
 * Пропуски, Внешний ИИ для коллажей, Авто-цикл еды, QR «Москвёнок», Конструктор виджетов).
 */
object VibeAdvancedSettingsStore {
    const val PREFS_NAME = "vibe_advanced_settings_v1"
    private const val KEY_JSON = "settings_json"
    private val gson = Gson()

    private val _state = MutableStateFlow(VibeAdvancedSettings())
    val state: StateFlow<VibeAdvancedSettings> = _state.asStateFlow()

    @Volatile
    private var loadedFromPrefs = false

    fun serialize(settings: VibeAdvancedSettings): String =
        gson.toJson(settings.normalized())

    fun parse(rawJson: String?): VibeAdvancedSettings {
        if (rawJson.isNullOrBlank()) return VibeAdvancedSettings()
        return runCatching {
            val parsed = gson.fromJson(rawJson, VibeAdvancedSettings::class.java)
            (parsed ?: VibeAdvancedSettings()).normalized()
        }.getOrDefault(VibeAdvancedSettings())
    }

    fun load(context: Context?): VibeAdvancedSettings {
        if (context == null) return _state.value
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_JSON, null)
        }.getOrNull()
        val parsed = parse(raw)
        loadedFromPrefs = true
        _state.value = parsed
        return parsed
    }

    fun current(context: Context? = null): VibeAdvancedSettings =
        if (!loadedFromPrefs && context != null) load(context) else _state.value

    fun save(context: Context?, settings: VibeAdvancedSettings): VibeAdvancedSettings {
        val clean = settings.normalized()
        loadedFromPrefs = true
        _state.value = clean
        if (context != null) {
            val json = serialize(clean)
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_JSON, json)
                    .apply()
            }
        }
        return clean
    }

    fun update(
        context: Context?,
        transform: (VibeAdvancedSettings) -> VibeAdvancedSettings,
    ): VibeAdvancedSettings {
        val base = current(context)
        return save(context, transform(base))
    }

    fun resetToDefaults(context: Context?): VibeAdvancedSettings =
        save(context, VibeAdvancedSettings())
}
