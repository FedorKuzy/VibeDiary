package ru.mesh.expressive.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MarkBadgeShapeStyle(val title: String, val subtitle: String) {
    ROUNDED("Квадрат M3", "Классические мягкие углы"),
    CIRCLE("Круг", "Аккуратные круглые бейджи"),
    COOKIE("Печенька", "Фигурная форма M3 Expressive"),
    SQUIRCLE("Капсула", "Выразительное сильное скругление")
}

enum class MarkColorPaletteStyle(val title: String, val subtitle: String) {
    CLASSIC("Классика", "Насыщенные тональные цвета M3"),
    PASTEL("Пастель", "Мягкие спокойные оттенки"),
    NEON("Неон", "Контрастная подсветка граней"),
    MONOCHROME("Монохром", "Строгий минимализм")
}

data class MarkBadgeStyleState(
    val shape: MarkBadgeShapeStyle = MarkBadgeShapeStyle.ROUNDED,
    val palette: MarkColorPaletteStyle = MarkColorPaletteStyle.CLASSIC,
    val showSubtleBorder: Boolean = false,
    val liveAnimationsEnabled: Boolean = true,
    val shimmerOnFives: Boolean = true,
    val pulseOnPoints: Boolean = true
)

object MarkBadgeStyleStore {
    private const val PREFS = "vibe_mark_badge_style_prefs"
    private const val KEY_SHAPE = "shape"
    private const val KEY_PALETTE = "palette"
    private const val KEY_BORDER = "show_border"
    private const val KEY_LIVE_ANIM = "live_anim"
    private const val KEY_SHIMMER_FIVE = "shimmer_five"
    private const val KEY_PULSE_POINT = "pulse_point"

    private val _state = MutableStateFlow(MarkBadgeStyleState())
    val state: StateFlow<MarkBadgeStyleState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val shape = MarkBadgeShapeStyle.entries.firstOrNull {
                it.name == prefs.getString(KEY_SHAPE, MarkBadgeShapeStyle.ROUNDED.name)
            } ?: MarkBadgeShapeStyle.ROUNDED
            val palette = MarkColorPaletteStyle.entries.firstOrNull {
                it.name == prefs.getString(KEY_PALETTE, MarkColorPaletteStyle.CLASSIC.name)
            } ?: MarkColorPaletteStyle.CLASSIC
            val border = prefs.getBoolean(KEY_BORDER, false)
            val liveAnim = prefs.getBoolean(KEY_LIVE_ANIM, true)
            val shimmerFive = prefs.getBoolean(KEY_SHIMMER_FIVE, true)
            val pulsePoint = prefs.getBoolean(KEY_PULSE_POINT, true)
            _state.value = MarkBadgeStyleState(
                shape = shape,
                palette = palette,
                showSubtleBorder = border,
                liveAnimationsEnabled = liveAnim,
                shimmerOnFives = shimmerFive,
                pulseOnPoints = pulsePoint
            )
            loaded = true
        }
    }

    private fun persist(context: Context, next: MarkBadgeStyleState) {
        _state.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SHAPE, next.shape.name)
            .putString(KEY_PALETTE, next.palette.name)
            .putBoolean(KEY_BORDER, next.showSubtleBorder)
            .putBoolean(KEY_LIVE_ANIM, next.liveAnimationsEnabled)
            .putBoolean(KEY_SHIMMER_FIVE, next.shimmerOnFives)
            .putBoolean(KEY_PULSE_POINT, next.pulseOnPoints)
            .apply()
    }

    fun setLiveAnimationsEnabled(context: Context, enabled: Boolean) {
        load(context)
        persist(context, _state.value.copy(liveAnimationsEnabled = enabled))
    }

    fun setShimmerOnFives(context: Context, enabled: Boolean) {
        load(context)
        persist(context, _state.value.copy(shimmerOnFives = enabled))
    }

    fun setPulseOnPoints(context: Context, enabled: Boolean) {
        load(context)
        persist(context, _state.value.copy(pulseOnPoints = enabled))
    }

    fun setShape(context: Context, shape: MarkBadgeShapeStyle) {
        load(context)
        persist(context, _state.value.copy(shape = shape))
    }

    fun setPalette(context: Context, palette: MarkColorPaletteStyle) {
        load(context)
        persist(context, _state.value.copy(palette = palette))
    }

    fun setShowSubtleBorder(context: Context, enabled: Boolean) {
        load(context)
        persist(context, _state.value.copy(showSubtleBorder = enabled))
    }
}
