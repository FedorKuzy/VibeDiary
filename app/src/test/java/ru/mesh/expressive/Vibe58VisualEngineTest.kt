package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.BUILTIN_AURORA_GRADIENTS
import ru.mesh.expressive.data.local.VisualCustomizationMath
import ru.mesh.expressive.ui.components.GyroTiltMath

class Vibe58VisualEngineTest {

    @Test
    fun gyroTiltMath_clampsAndSmoothsCorrectly() {
        assertEquals(0.0f, GyroTiltMath.normalizeTiltDegrees(0f), 0.001f)
        assertEquals(1.0f, GyroTiltMath.normalizeTiltDegrees(90f), 0.001f)
        assertEquals(-1.0f, GyroTiltMath.normalizeTiltDegrees(-90f), 0.001f)

        val smoothed = GyroTiltMath.lowPass(0f, 1f, alpha = 0.2f)
        assertEquals(0.2f, smoothed, 0.001f)

        val rot = GyroTiltMath.computeRotationDegrees(1f, intensity = 1.5f, maxDeg = 8.5f)
        assertTrue(rot in -14f..14f)

        val sheen = GyroTiltMath.computeSheenProgress(rollNorm = 1f, pitchNorm = 1f)
        assertTrue(sheen in 0f..1f)
    }

    @Test
    fun visualCustomizationMath_clampsAndDetectsNightWindow() {
        assertEquals(10, VisualCustomizationMath.clampCornerRadiusDp(4))
        assertEquals(28, VisualCustomizationMath.clampCornerRadiusDp(40))
        assertEquals(20, VisualCustomizationMath.clampCornerRadiusDp(20))

        assertTrue(VisualCustomizationMath.isNightAmoledWindow(22))
        assertTrue(VisualCustomizationMath.isNightAmoledWindow(3))
        assertFalse(VisualCustomizationMath.isNightAmoledWindow(14))

        assertEquals("Вы", VisualCustomizationMath.maskClassmateName(5, isCurrentUser = true))
        assertEquals("Ученик 5", VisualCustomizationMath.maskClassmateName(5, isCurrentUser = false))
        assertTrue(BUILTIN_AURORA_GRADIENTS.size >= 9)

        assertEquals(
            "ROADMAP_3D",
            ru.mesh.expressive.data.local.VibeAdvancedSettings(scheduleViewMode = "ROADMAP_3D").normalized().scheduleViewMode
        )
        assertEquals(
            "TIKTOK_BENTO",
            ru.mesh.expressive.data.local.VibeAdvancedSettings(scheduleViewMode = "TIKTOK_BENTO").normalized().scheduleViewMode
        )
    }
}
