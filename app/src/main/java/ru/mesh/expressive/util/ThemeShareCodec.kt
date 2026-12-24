package ru.mesh.expressive.util

import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.math.roundToInt

data class ThemeShareConfig(
    val darkMode: String = "SYSTEM",
    val accentId: String = "MONET",
    val customSeedArgb: Int = 0xFF6750A4.toInt(),
    val translucentCards: Boolean = false,
    val cardOpacity: Float = 0.75f,
    val dockOpacity: Float = 1.0f
)

/**
 * Pure JVM-testable codec for compact shareable theme codes (`VIBE-THEME:...`).
 * Encodes darkMode, accentId, customSeedArgb, translucentCards, cardOpacity, dockOpacity
 * into a URL-safe Base64 string.
 */
object ThemeShareCodec {
    const val PREFIX = "VIBE-THEME:"
    private const val VERSION = "v1"
    private val VALID_DARK_MODES = setOf("SYSTEM", "DARK", "LIGHT")

    fun encode(config: ThemeShareConfig): String {
        val safeMode = config.darkMode.uppercase().takeIf { it in VALID_DARK_MODES } ?: "SYSTEM"
        val safeAccent = config.accentId.trim().replace("|", "").ifBlank { "MONET" }
        val translucentBit = if (config.translucentCards) "1" else "0"
        val cardPct = (config.cardOpacity.coerceIn(0.35f, 1.0f) * 100f).roundToInt()
        val dockPct = (config.dockOpacity.coerceIn(0.35f, 1.0f) * 100f).roundToInt()

        val payload = listOf(
            VERSION,
            safeMode,
            safeAccent,
            config.customSeedArgb.toString(),
            translucentBit,
            cardPct.toString(),
            dockPct.toString()
        ).joinToString("|")

        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(payload.toByteArray(StandardCharsets.UTF_8))

        return "$PREFIX$encoded"
    }

    fun decode(code: String): ThemeShareConfig? {
        val trimmed = code.trim()
        if (!trimmed.startsWith(PREFIX, ignoreCase = false)) return null
        val rawBody = trimmed.removePrefix(PREFIX).trim()
        if (rawBody.isEmpty()) return null

        val decoded = runCatching {
            String(Base64.getUrlDecoder().decode(rawBody), StandardCharsets.UTF_8)
        }.getOrNull() ?: return null

        val parts = decoded.split("|")
        if (parts.size != 7) return null
        if (parts[0] != VERSION) return null

        val darkMode = parts[1].uppercase()
        if (darkMode !in VALID_DARK_MODES) return null

        val accentId = parts[2].trim()
        if (accentId.isEmpty()) return null

        val customSeedArgb = parts[3].toIntOrNull() ?: return null
        val translucentCards = when (parts[4]) {
            "1" -> true
            "0" -> false
            else -> return null
        }

        val cardPct = parts[5].toIntOrNull()?.takeIf { it in 35..100 } ?: return null
        val dockPct = parts[6].toIntOrNull()?.takeIf { it in 35..100 } ?: return null

        return ThemeShareConfig(
            darkMode = darkMode,
            accentId = accentId,
            customSeedArgb = customSeedArgb,
            translucentCards = translucentCards,
            cardOpacity = cardPct / 100f,
            dockOpacity = dockPct / 100f
        )
    }
}
