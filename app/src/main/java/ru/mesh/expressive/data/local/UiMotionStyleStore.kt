package ru.mesh.expressive.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MotionPersonality(
    val title: String,
    val subtitle: String,
    val fastDamping: Float,
    val fastStiffness: Float,
    val defaultDamping: Float,
    val defaultStiffness: Float,
    val slowDamping: Float,
    val slowStiffness: Float
) {
    SPRING_M3(
        title = "Пружина M3",
        subtitle = "Упругий выразительный отскок",
        fastDamping = 0.66f,
        fastStiffness = 720f,
        defaultDamping = 0.74f,
        defaultStiffness = 410f,
        slowDamping = 0.78f,
        slowStiffness = 230f
    ),
    SILK_IOS(
        title = "Шёлк iOS",
        subtitle = "Плавная физика без лишнего отскока",
        fastDamping = 0.92f,
        fastStiffness = 620f,
        defaultDamping = 0.95f,
        defaultStiffness = 340f,
        slowDamping = 0.98f,
        slowStiffness = 210f
    ),
    LIGHTNING(
        title = "Молния",
        subtitle = "Сверхбыстрый мгновенный отклик",
        fastDamping = 0.85f,
        fastStiffness = 1350f,
        defaultDamping = 0.88f,
        defaultStiffness = 880f,
        slowDamping = 0.92f,
        slowStiffness = 560f
    ),
    ZEN(
        title = "Дзен",
        subtitle = "Спокойные мягкие переходы",
        fastDamping = 1.0f,
        fastStiffness = 420f,
        defaultDamping = 1.0f,
        defaultStiffness = 240f,
        slowDamping = 1.0f,
        slowStiffness = 150f
    )
}

data class UiMotionAndToolsState(
    val personality: MotionPersonality = MotionPersonality.SPRING_M3,
    val showMarkSniperBadges: Boolean = true,
    val mergeDoubleLessons: Boolean = false
)

object UiMotionStyleStore {
    private const val PREFS = "vibe_ui_motion_style_prefs"
    private const val KEY_PERSONALITY = "motion_personality"
    private const val KEY_SNIPER = "show_mark_sniper_badges"
    private const val KEY_MERGE_DOUBLE = "merge_double_lessons"

    private val _state = MutableStateFlow(UiMotionAndToolsState())
    val state: StateFlow<UiMotionAndToolsState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun currentPersonality(): MotionPersonality = _state.value.personality

    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val personality = MotionPersonality.entries.firstOrNull {
                it.name == prefs.getString(KEY_PERSONALITY, MotionPersonality.SPRING_M3.name)
            } ?: MotionPersonality.SPRING_M3
            val sniper = prefs.getBoolean(KEY_SNIPER, true)
            val mergeDouble = prefs.getBoolean(KEY_MERGE_DOUBLE, false)
            _state.value = UiMotionAndToolsState(
                personality = personality,
                showMarkSniperBadges = sniper,
                mergeDoubleLessons = mergeDouble
            )
            loaded = true
        }
    }

    private fun persist(context: Context, next: UiMotionAndToolsState) {
        _state.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PERSONALITY, next.personality.name)
            .putBoolean(KEY_SNIPER, next.showMarkSniperBadges)
            .putBoolean(KEY_MERGE_DOUBLE, next.mergeDoubleLessons)
            .apply()
    }

    fun setPersonality(context: Context, personality: MotionPersonality) {
        load(context)
        persist(context, _state.value.copy(personality = personality))
    }

    fun setShowMarkSniperBadges(context: Context, enabled: Boolean) {
        load(context)
        persist(context, _state.value.copy(showMarkSniperBadges = enabled))
    }

    fun setMergeDoubleLessons(context: Context, enabled: Boolean) {
        load(context)
        persist(context, _state.value.copy(mergeDoubleLessons = enabled))
    }
}
