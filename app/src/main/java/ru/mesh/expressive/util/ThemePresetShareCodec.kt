package ru.mesh.expressive.util

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import java.nio.charset.StandardCharsets
import java.util.Base64

data class VibeThemePreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val uiAccentPreset: String,
    val uiCardCornerRadiusDp: Int,
    val uiDensityMode: String,
    val uiGlassBlurPercent: Int,
    val scheduleViewMode: String,
    val swatchColorHex: Long,
) {
    fun applyTo(base: VibeAdvancedSettings): VibeAdvancedSettings = base.copy(
        uiAccentPreset = uiAccentPreset,
        uiCardCornerRadiusDp = uiCardCornerRadiusDp,
        uiDensityMode = uiDensityMode,
        uiGlassBlurPercent = uiGlassBlurPercent,
        scheduleViewMode = scheduleViewMode,
    ).normalized()

    fun matches(settings: VibeAdvancedSettings): Boolean {
        val norm = settings.normalized()
        return norm.uiAccentPreset == uiAccentPreset &&
            norm.uiCardCornerRadiusDp == uiCardCornerRadiusDp &&
            norm.uiDensityMode == uiDensityMode &&
            norm.uiGlassBlurPercent == uiGlassBlurPercent &&
            norm.scheduleViewMode == scheduleViewMode
    }
}

private data class CompactThemePayload(
    @SerializedName("a") val accent: String? = null,
    @SerializedName("r") val radius: Int? = null,
    @SerializedName("d") val density: String? = null,
    @SerializedName("b") val blur: Int? = null,
    @SerializedName("s") val scheduleView: String? = null,
    @SerializedName("h") val showNextRoomHero: Boolean? = null,
)

/**
 * Пресеты оформления VibeДневник в 1 тап + компактный экспорт/импорт кода темы (`VIBE-THEME-1:<base64-json>`).
 * Полностью JVM-тестируемый (без Android-зависимостей).
 */
object ThemePresetShareCodec {
    const val PREFIX = "VIBE-THEME-1:"

    private val gson = Gson()

    val presets: List<VibeThemePreset> = listOf(
        VibeThemePreset(
            id = "AMOLED_NEON",
            title = "AMOLED Неон",
            subtitle = "Изумрудный акцент · компактно",
            uiAccentPreset = "EMERALD",
            uiCardCornerRadiusDp = 18,
            uiDensityMode = "COMPACT",
            uiGlassBlurPercent = 30,
            scheduleViewMode = "ROADMAP",
            swatchColorHex = 0xFF00C853,
        ),
        VibeThemePreset(
            id = "FROSTED_GLASS",
            title = "Матовое стекло",
            subtitle = "Океан · 100% размытие · уютно",
            uiAccentPreset = "OCEAN",
            uiCardCornerRadiusDp = 26,
            uiDensityMode = "COZY",
            uiGlassBlurPercent = 100,
            scheduleViewMode = "ROADMAP",
            swatchColorHex = 0xFF0288D1,
        ),
        VibeThemePreset(
            id = "MINIMAL_PAPER",
            title = "Минимал бумага",
            subtitle = "Монохром · без размытия · список",
            uiAccentPreset = "MONO",
            uiCardCornerRadiusDp = 14,
            uiDensityMode = "STANDARD",
            uiGlassBlurPercent = 0,
            scheduleViewMode = "LIST",
            swatchColorHex = 0xFF616161,
        ),
        VibeThemePreset(
            id = "CYBERPUNK",
            title = "Киберпанк",
            subtitle = "Ягодный неон · острые углы",
            uiAccentPreset = "BERRY",
            uiCardCornerRadiusDp = 12,
            uiDensityMode = "COMPACT",
            uiGlassBlurPercent = 65,
            scheduleViewMode = "ROADMAP",
            swatchColorHex = 0xFFD81B60,
        ),
    )

    fun findPresetById(id: String): VibeThemePreset? =
        presets.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }

    fun findMatchingPreset(settings: VibeAdvancedSettings): VibeThemePreset? =
        presets.firstOrNull { it.matches(settings) }

    fun encodeThemeCode(settings: VibeAdvancedSettings): String {
        val norm = settings.normalized()
        val payload = CompactThemePayload(
            accent = norm.uiAccentPreset,
            radius = norm.uiCardCornerRadiusDp,
            density = norm.uiDensityMode,
            blur = norm.uiGlassBlurPercent,
            scheduleView = norm.scheduleViewMode,
            showNextRoomHero = norm.uiShowNextRoomHero,
        )
        val json = gson.toJson(payload)
        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(json.toByteArray(StandardCharsets.UTF_8))
        return "$PREFIX$encoded"
    }

    fun decodeThemeCode(
        code: String,
        base: VibeAdvancedSettings = VibeAdvancedSettings(),
    ): Result<VibeAdvancedSettings> {
        val trimmed = code.trim()
        if (!trimmed.startsWith(PREFIX)) {
            return Result.failure(IllegalArgumentException("Код темы должен начинаться с $PREFIX"))
        }
        val body = trimmed.removePrefix(PREFIX).trim()
        if (body.isEmpty()) {
            return Result.failure(IllegalArgumentException("Пустой код темы"))
        }
        return runCatching {
            val bytes = try {
                Base64.getUrlDecoder().decode(body)
            } catch (_: IllegalArgumentException) {
                Base64.getDecoder().decode(body)
            }
            val jsonStr = String(bytes, StandardCharsets.UTF_8)
            val jsonElem = JsonParser.parseString(jsonStr)
            if (!jsonElem.isJsonObject) {
                throw IllegalArgumentException("Некорректный формат JSON темы")
            }
            val parsed = gson.fromJson(jsonElem, CompactThemePayload::class.java)
                ?: throw IllegalArgumentException("Не удалось прочитать параметры темы")

            if (parsed.accent == null &&
                parsed.radius == null &&
                parsed.density == null &&
                parsed.blur == null &&
                parsed.scheduleView == null &&
                parsed.showNextRoomHero == null
            ) {
                throw IllegalArgumentException("В коде не найдены параметры темы")
            }

            base.copy(
                uiAccentPreset = parsed.accent ?: base.uiAccentPreset,
                uiCardCornerRadiusDp = parsed.radius ?: base.uiCardCornerRadiusDp,
                uiDensityMode = parsed.density ?: base.uiDensityMode,
                uiGlassBlurPercent = parsed.blur ?: base.uiGlassBlurPercent,
                scheduleViewMode = parsed.scheduleView ?: base.scheduleViewMode,
                uiShowNextRoomHero = parsed.showNextRoomHero ?: base.uiShowNextRoomHero,
            ).normalized()
        }
    }
}

fun encodeThemeCode(settings: VibeAdvancedSettings): String =
    ThemePresetShareCodec.encodeThemeCode(settings)

fun decodeThemeCode(
    code: String,
    base: VibeAdvancedSettings = VibeAdvancedSettings(),
): Result<VibeAdvancedSettings> =
    ThemePresetShareCodec.decodeThemeCode(code, base)
