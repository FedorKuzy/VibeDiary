package ru.mesh.expressive.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime

enum class UiDensityMode(val title: String, val scale: Float) {
    COMPACT("Компактный", 0.86f),
    STANDARD("Стандарт", 1.0f),
    SPACIOUS("Просторный", 1.14f)
}

enum class PinnedDockTab(val title: String, val routeKey: String?) {
    NONE("Выкл (4 вкладки)", null),
    RATING("Рейтинг", "RATING"),
    MOSKVENOK("Москвёнок", "MOSKVENOK"),
    FRIEND_SCHEDULE("Друг", "FRIEND_SCHEDULE")
}

enum class SurfaceMaterialPreset(val title: String, val subtitle: String) {
    STANDARD("Стандарт", "Чистый Material 3"),
    LIQUID_GLASS("Liquid Glass", "Стекло без мути"),
    IOS_GLASS("Стекло iOS", "Фростированный блеск"),
    MATTE_FROST("Матовый", "Спокойный сатин"),
    NEON_EDGE("Неон-контур", "Светящиеся грани"),
    CERAMIC("Керамика", "Гладкий глянец"),
    CARBON_MESH("Карбон", "Техно-текстура"),
    NEUMORPH_3D("3D Неоморф", "Мягкий объём")
}

enum class LiveBackdropStyle(val title: String) {
    NONE("Выкл"),
    AURORA_WAVES("Аврора-волны"),
    STARFIELD("Звёздное небо"),
    SOFT_BOKEH("Мягкое боке"),
    CYBER_GRID("Кибер-сетка"),
    NEON_RAIN("Неон-дождь")
}

enum class ScheduleLayoutStyle(val title: String) {
    ROADMAP_CLASSIC("Дорожная карта"),
    ROADMAP_3D("3D Трасса"),
    TIKTOK_BENTO("TikTok Bento"),
    CLASSIC_LIST("Список")
}

enum class TapEffectStyle(val title: String) {
    NONE("Выкл"),
    NEON_RIPPLE("Неон-кольца"),
    SPARK_BURST("Искры и звёзды"),
    CONFETTI_POP("Конфетти"),
    CYBER_PIXELS("Кибер-пиксели"),
    LIQUID_DROP("Водная капля"),
    HEARTS_POP("Сердечки"),
    LIGHTNING_ARC("Молния")
}

enum class EdgeGlowStyle(val title: String) {
    NONE("Выкл"),
    NEON_BREATH("Неон-дыхание"),
    RAINBOW_FLOW("Радужный край"),
    CYBER_CORNERS("Кибер-углы HUD")
}

enum class UiDesignLanguage(val title: String, val subtitle: String) {
    MATERIAL_EXPRESSIVE("M3 Expressive", "Пружины и мягкие формы"),
    IOS_LIQUID("iOS Liquid", "Стекло и воздушность"),
    NEO_BRUTALISM("Neo-Brutalism", "Контрастные грани"),
    NOTHING_OS("Nothing OS", "Точечный минимализм"),
    CYBERPUNK_HUD("Cyberpunk HUD", "Неон и кибер-сетка"),
    SOFT_CLAY("Soft Clay", "Объёмный пастельный стиль")
}

data class CustomAuroraGradientPreset(
    val id: String,
    val title: String,
    val colorsArgb: List<Long>
)

val BUILTIN_AURORA_GRADIENTS: List<CustomAuroraGradientPreset> = listOf(
    CustomAuroraGradientPreset("none", "По теме", emptyList()),
    CustomAuroraGradientPreset("cyber_neon", "Киберпанк", listOf(0xFF0A051A, 0xFF1F0B3D, 0xFF092A3D)),
    CustomAuroraGradientPreset("sunset_silk", "Закат Шёлк", listOf(0xFF1C0B1B, 0xFF3E152E, 0xFF16132B)),
    CustomAuroraGradientPreset("arctic_prism", "Арктика", listOf(0xFF071521, 0xFF0C2E42, 0xFF091B2C)),
    CustomAuroraGradientPreset("emerald_velvet", "Изумруд", listOf(0xFF061A14, 0xFF0C3629, 0xFF091D1A)),
    CustomAuroraGradientPreset("royal_amethyst", "Аметист", listOf(0xFF130924, 0xFF28124D, 0xFF0D0E26)),
    CustomAuroraGradientPreset("golden_hour", "Золотой час", listOf(0xFF1D1408, 0xFF38240E, 0xFF1A120E)),
    CustomAuroraGradientPreset("midnight_ocean", "Океан", listOf(0xFF050D1A, 0xFF0D2142, 0xFF061224)),
    CustomAuroraGradientPreset("sakura_mist", "Сакура", listOf(0xFF1D0D18, 0xFF36182B, 0xFF181124))
)

data class VisualCustomizationState(
    val gyroTiltEnabled: Boolean = true,
    val gyroHoloSheenEnabled: Boolean = true,
    val gyroIntensity: Float = 0.75f,
    val perGradeHapticsEnabled: Boolean = true,
    val cardCornerRadiusDp: Int = 20,
    val uiDensity: UiDensityMode = UiDensityMode.STANDARD,
    val autoNightAmoledEnabled: Boolean = false,
    val customAuroraGradientId: String = "none",
    val customGradientAngleDeg: Int = 135,
    val pinnedFifthDockTab: PinnedDockTab = PinnedDockTab.NONE,
    val surfaceMaterial: SurfaceMaterialPreset = SurfaceMaterialPreset.STANDARD,
    val materialDepth: Float = 0.65f,
    val liveBackdrop: LiveBackdropStyle = LiveBackdropStyle.NONE,
    val scheduleLayout: ScheduleLayoutStyle = ScheduleLayoutStyle.ROADMAP_CLASSIC,
    val roadVehicleId: String = "car",
    val tapEffect: TapEffectStyle = TapEffectStyle.SPARK_BURST,
    val fingerTrailEnabled: Boolean = false,
    val edgeGlow: EdgeGlowStyle = EdgeGlowStyle.NONE,
    val designLanguage: UiDesignLanguage = UiDesignLanguage.MATERIAL_EXPRESSIVE
)

object VisualCustomizationMath {
    fun clampCornerRadiusDp(raw: Int): Int = raw.coerceIn(10, 28)

    fun clampGyroIntensity(raw: Float): Float = raw.coerceIn(0.2f, 1.5f)

    fun isNightAmoledWindow(hour24: Int = LocalTime.now().hour): Boolean {
        return hour24 >= 21 || hour24 < 7
    }

    fun maskClassmateName(index1Based: Int, isCurrentUser: Boolean): String {
        return if (isCurrentUser) "Вы" else "Ученик $index1Based"
    }
}

object VisualCustomizationStore {
    private const val PREFS = "vibe_visual_studio_v58_prefs"
    private const val K_GYRO_TILT = "gyro_tilt"
    private const val K_GYRO_HOLO = "gyro_holo"
    private const val K_GYRO_INT = "gyro_intensity"
    private const val K_GRADE_HAPTIC = "per_grade_haptic"
    private const val K_CORNER_DP = "card_corner_dp"
    private const val K_DENSITY = "ui_density"
    private const val K_AUTO_AMOLED = "auto_night_amoled"
    private const val K_GRADIENT_ID = "aurora_grad_id"
    private const val K_GRADIENT_ANGLE = "aurora_grad_angle"
    private const val K_FIFTH_TAB = "pinned_fifth_tab"
    private const val K_MATERIAL = "surface_material_v59"
    private const val K_MATERIAL_DEPTH = "material_depth_v59"
    private const val K_BACKDROP = "live_backdrop_v59"
    private const val K_SCHED_LAYOUT = "schedule_layout_v59"
    private const val K_VEHICLE = "road_vehicle_v59"
    private const val K_TAP_FX = "tap_fx_v510"
    private const val K_TRAIL = "finger_trail_v510"
    private const val K_EDGE_GLOW = "edge_glow_v510"
    private const val K_DESIGN_LANG = "design_lang_v510"

    private val _state = MutableStateFlow(VisualCustomizationState())
    val state: StateFlow<VisualCustomizationState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val density = UiDensityMode.entries.firstOrNull {
                it.name == p.getString(K_DENSITY, UiDensityMode.STANDARD.name)
            } ?: UiDensityMode.STANDARD
            val tab = PinnedDockTab.entries.firstOrNull {
                it.name == p.getString(K_FIFTH_TAB, PinnedDockTab.NONE.name)
            } ?: PinnedDockTab.NONE
            val mat = SurfaceMaterialPreset.entries.firstOrNull {
                it.name == p.getString(K_MATERIAL, SurfaceMaterialPreset.STANDARD.name)
            } ?: SurfaceMaterialPreset.STANDARD
            val backdrop = LiveBackdropStyle.entries.firstOrNull {
                it.name == p.getString(K_BACKDROP, LiveBackdropStyle.NONE.name)
            } ?: LiveBackdropStyle.NONE
            val schedLayout = ScheduleLayoutStyle.entries.firstOrNull {
                it.name == p.getString(K_SCHED_LAYOUT, ScheduleLayoutStyle.ROADMAP_CLASSIC.name)
            } ?: ScheduleLayoutStyle.ROADMAP_CLASSIC
            val tapFx = TapEffectStyle.entries.firstOrNull {
                it.name == p.getString(K_TAP_FX, TapEffectStyle.SPARK_BURST.name)
            } ?: TapEffectStyle.SPARK_BURST
            val edgeGlow = EdgeGlowStyle.entries.firstOrNull {
                it.name == p.getString(K_EDGE_GLOW, EdgeGlowStyle.NONE.name)
            } ?: EdgeGlowStyle.NONE
            val designLang = UiDesignLanguage.entries.firstOrNull {
                it.name == p.getString(K_DESIGN_LANG, UiDesignLanguage.MATERIAL_EXPRESSIVE.name)
            } ?: UiDesignLanguage.MATERIAL_EXPRESSIVE
            _state.value = VisualCustomizationState(
                gyroTiltEnabled = p.getBoolean(K_GYRO_TILT, true),
                gyroHoloSheenEnabled = p.getBoolean(K_GYRO_HOLO, true),
                gyroIntensity = VisualCustomizationMath.clampGyroIntensity(p.getFloat(K_GYRO_INT, 0.75f)),
                perGradeHapticsEnabled = p.getBoolean(K_GRADE_HAPTIC, true),
                cardCornerRadiusDp = VisualCustomizationMath.clampCornerRadiusDp(p.getInt(K_CORNER_DP, 20)),
                uiDensity = density,
                autoNightAmoledEnabled = p.getBoolean(K_AUTO_AMOLED, false),
                customAuroraGradientId = p.getString(K_GRADIENT_ID, "none").orEmpty().ifBlank { "none" },
                customGradientAngleDeg = p.getInt(K_GRADIENT_ANGLE, 135),
                pinnedFifthDockTab = tab,
                surfaceMaterial = mat,
                materialDepth = p.getFloat(K_MATERIAL_DEPTH, 0.65f).coerceIn(0f, 1f),
                liveBackdrop = backdrop,
                scheduleLayout = schedLayout,
                roadVehicleId = p.getString(K_VEHICLE, "car").orEmpty().ifBlank { "car" },
                tapEffect = tapFx,
                fingerTrailEnabled = p.getBoolean(K_TRAIL, false),
                edgeGlow = edgeGlow,
                designLanguage = designLang
            )
            loaded = true
        }
    }

    fun update(context: Context, transform: (VisualCustomizationState) -> VisualCustomizationState) {
        load(context)
        val raw = transform(_state.value)
        val next = raw.copy(
            gyroIntensity = VisualCustomizationMath.clampGyroIntensity(raw.gyroIntensity),
            cardCornerRadiusDp = VisualCustomizationMath.clampCornerRadiusDp(raw.cardCornerRadiusDp)
        )
        _state.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(K_GYRO_TILT, next.gyroTiltEnabled)
            .putBoolean(K_GYRO_HOLO, next.gyroHoloSheenEnabled)
            .putFloat(K_GYRO_INT, next.gyroIntensity)
            .putBoolean(K_GRADE_HAPTIC, next.perGradeHapticsEnabled)
            .putInt(K_CORNER_DP, next.cardCornerRadiusDp)
            .putString(K_DENSITY, next.uiDensity.name)
            .putBoolean(K_AUTO_AMOLED, next.autoNightAmoledEnabled)
            .putString(K_GRADIENT_ID, next.customAuroraGradientId)
            .putInt(K_GRADIENT_ANGLE, next.customGradientAngleDeg)
            .putString(K_FIFTH_TAB, next.pinnedFifthDockTab.name)
            .putString(K_MATERIAL, next.surfaceMaterial.name)
            .putFloat(K_MATERIAL_DEPTH, next.materialDepth.coerceIn(0f, 1f))
            .putString(K_BACKDROP, next.liveBackdrop.name)
            .putString(K_SCHED_LAYOUT, next.scheduleLayout.name)
            .putString(K_VEHICLE, next.roadVehicleId)
            .putString(K_TAP_FX, next.tapEffect.name)
            .putBoolean(K_TRAIL, next.fingerTrailEnabled)
            .putString(K_EDGE_GLOW, next.edgeGlow.name)
            .putString(K_DESIGN_LANG, next.designLanguage.name)
            .apply()
    }
}
