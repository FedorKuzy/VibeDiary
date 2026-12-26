package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.ui.components.AuroraThemePresets
import ru.mesh.expressive.ui.theme.ACCENT_CUSTOM_ID
import ru.mesh.expressive.util.ThemePresetShareCodec

class ThemeStudioPresetsTest {

    @Test
    fun hasExactlyTwentyFourCuratedPresetsWithUniqueIds() {
        val presets = AuroraThemePresets.presets
        assertEquals(24, presets.size)

        val ids = presets.map { it.id }
        assertTrue(ids.all { it.isNotBlank() })
        assertEquals(presets.size, ids.toSet().size)
    }

    @Test
    fun allPresetsHaveNonBlankRussianLabelsAndDescriptions() {
        val cyrillicRegex = Regex("[А-Яа-яЁё]")
        AuroraThemePresets.presets.forEach { preset ->
            assertTrue("Preset ${preset.id} name must be non-blank", preset.name.isNotBlank())
            assertTrue("Preset ${preset.id} name must contain Russian text", cyrillicRegex.containsMatchIn(preset.name))
            assertTrue("Preset ${preset.id} description must be non-blank", preset.description.isNotBlank())
            assertTrue("Preset ${preset.id} description must contain Russian text", cyrillicRegex.containsMatchIn(preset.description))
            assertTrue("Preset ${preset.id} tag must be non-blank", preset.tag.isNotBlank())
        }
    }

    @Test
    fun allPresetsHaveValidOpaqueArgbColorsAndDistinctAccents() {
        val presets = AuroraThemePresets.presets
        presets.forEach { preset ->
            assertEquals("Accent alpha must be 0xFF for ${preset.id}", 0xFF, preset.accentArgb ushr 24)
            assertEquals("Secondary alpha must be 0xFF for ${preset.id}", 0xFF, preset.secondarySwatchArgb ushr 24)
            assertEquals("Surface alpha must be 0xFF for ${preset.id}", 0xFF, preset.surfaceSwatchArgb ushr 24)
        }
        assertEquals(presets.size, presets.map { it.accentArgb }.toSet().size)
    }

    @Test
    fun allPresetsHaveDistinctVisualConfigurations() {
        val validModes = setOf("DARK", "LIGHT", "SYSTEM")
        val validDensities = setOf("COMPACT", "STANDARD", "COZY")
        val signatures = AuroraThemePresets.presets.map { preset ->
            assertTrue("Invalid themeMode for ${preset.id}", preset.themeMode in validModes)
            assertTrue("Invalid densityMode for ${preset.id}", preset.densityMode in validDensities)
            assertTrue("cardOpacity out of range for ${preset.id}", preset.cardOpacity in 0.35f..1.0f)
            assertTrue("cardCornerScale out of range for ${preset.id}", preset.cardCornerScale in 0.5f..1.5f)
            assertTrue("cardCornerRadiusDp out of range for ${preset.id}", preset.cardCornerRadiusDp in 12..32)
            assertTrue("glassBlurPercent out of range for ${preset.id}", preset.glassBlurPercent in 0..100)
            listOf(
                preset.themeMode,
                preset.amoledDark,
                preset.accentArgb,
                preset.liquidGlass,
                preset.cardCornerScale,
                preset.densityMode,
            )
        }
        assertEquals(AuroraThemePresets.presets.size, signatures.toSet().size)

        // Verify Midnight AMOLED is pure black with amoledDark = true
        val amoled = AuroraThemePresets.findById("midnight_amoled")
        assertNotNull(amoled)
        assertTrue(amoled!!.amoledDark)
        assertEquals(0xFF000000.toInt(), amoled.surfaceSwatchArgb)

        // Verify Nordic Paper is light mode
        val nordic = AuroraThemePresets.findById("nordic_paper")
        assertNotNull(nordic)
        assertEquals("LIGHT", nordic!!.themeMode)
    }

    @Test
    fun findByIdAndMatchesCurrentWorkCorrectly() {
        val aurora = AuroraThemePresets.findById("AURORA_BOREALIS")
        assertNotNull(aurora)
        assertEquals("Аврора", aurora!!.name)

        assertNull(AuroraThemePresets.findById("unknown_preset"))

        val matched = AuroraThemePresets.matchesCurrent(
            themeMode = aurora.themeMode,
            amoledDark = aurora.amoledDark,
            accentPresetId = ACCENT_CUSTOM_ID,
            customAccentArgb = aurora.accentArgb,
        )
        assertEquals(aurora.id, matched?.id)

        val notMatched = AuroraThemePresets.matchesCurrent(
            themeMode = aurora.themeMode,
            amoledDark = aurora.amoledDark,
            accentPresetId = "MONET",
            customAccentArgb = aurora.accentArgb,
        )
        assertNull(notMatched)
    }

    @Test
    fun applyToAdvancedSettingsResetsAccentOverrideAndRoundTripsShareCodec() {
        val sakura = AuroraThemePresets.findById("sakura_glass")!!
        val dirtyBase = VibeAdvancedSettings(
            uiAccentPreset = "EMERALD",
            uiCardCornerRadiusDp = 14,
            uiGlassBlurPercent = 0,
            uiDensityMode = "COMPACT",
        )
        val applied = AuroraThemePresets.applyToAdvancedSettings(sakura, dirtyBase)
        assertEquals("DEFAULT", applied.uiAccentPreset)
        assertEquals(sakura.cardCornerRadiusDp, applied.uiCardCornerRadiusDp)
        assertEquals(sakura.glassBlurPercent, applied.uiGlassBlurPercent)
        assertEquals(sakura.densityMode, applied.uiDensityMode)

        val code = ThemePresetShareCodec.encodeThemeCode(applied)
        assertTrue(code.startsWith(ThemePresetShareCodec.PREFIX))
        val decoded = ThemePresetShareCodec.decodeThemeCode(code, dirtyBase).getOrThrow()
        assertEquals(applied.uiCardCornerRadiusDp, decoded.uiCardCornerRadiusDp)
        assertEquals(applied.uiGlassBlurPercent, decoded.uiGlassBlurPercent)
        assertEquals(applied.uiDensityMode, decoded.uiDensityMode)
    }
}
