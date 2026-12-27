package ru.mesh.expressive.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore

private val LightColorScheme = lightColorScheme(
    primary = MdPrimaryLight,
    onPrimary = MdOnPrimaryLight,
    primaryContainer = MdPrimaryContainerLight,
    onPrimaryContainer = MdOnPrimaryContainerLight,
    secondary = MdSecondaryLight,
    onSecondary = MdOnSecondaryLight,
    secondaryContainer = MdSecondaryContainerLight,
    onSecondaryContainer = MdOnSecondaryContainerLight,
    tertiary = MdTertiaryLight,
    onTertiary = MdOnTertiaryLight,
    tertiaryContainer = MdTertiaryContainerLight,
    onTertiaryContainer = MdOnTertiaryContainerLight,
    surface = MdSurfaceLight,
    onSurface = MdOnSurfaceLight,
    surfaceVariant = MdSurfaceVariantLight,
    onSurfaceVariant = MdOnSurfaceVariantLight,
    surfaceContainer = MdSurfaceContainerLight,
    surfaceContainerHigh = MdSurfaceContainerHighLight,
    surfaceContainerHighest = MdSurfaceContainerHighestLight,
    surfaceContainerLow = MdSurfaceContainerLowLight,
    surfaceContainerLowest = MdSurfaceContainerLowestLight
)

private val DarkColorScheme = darkColorScheme(
    primary = MdPrimaryDark,
    onPrimary = MdOnPrimaryDark,
    primaryContainer = MdPrimaryContainerDark,
    onPrimaryContainer = MdOnPrimaryContainerDark,
    secondary = MdSecondaryDark,
    onSecondary = MdOnSecondaryDark,
    secondaryContainer = MdSecondaryContainerDark,
    onSecondaryContainer = MdOnSecondaryContainerDark,
    tertiary = MdTertiaryDark,
    onTertiary = MdOnTertiaryDark,
    tertiaryContainer = MdTertiaryContainerDark,
    onTertiaryContainer = MdOnTertiaryContainerDark,
    surface = MdSurfaceDark,
    onSurface = MdOnSurfaceDark,
    surfaceVariant = MdSurfaceVariantDark,
    onSurfaceVariant = MdOnSurfaceVariantDark,
    surfaceContainer = MdSurfaceContainerDark,
    surfaceContainerHigh = MdSurfaceContainerHighDark,
    surfaceContainerHighest = MdSurfaceContainerHighestDark,
    surfaceContainerLow = MdSurfaceContainerLowDark,
    surfaceContainerLowest = MdSurfaceContainerLowestDark
)

val LocalIsDarkTheme = androidx.compose.runtime.staticCompositionLocalOf { false }
val LocalVibeCardCornerRadiusDp = androidx.compose.runtime.compositionLocalOf<Dp> { 22.dp }
val LocalVibeDensityMode = androidx.compose.runtime.compositionLocalOf { "STANDARD" }
val LocalVibeGlassBlurPercent = androidx.compose.runtime.compositionLocalOf { 100 }

private fun accentPresetSeedColor(preset: String): Color? = when (preset.uppercase()) {
    "OCEAN" -> Color(0xFF0284C7)
    "EMERALD" -> Color(0xFF059669)
    "SUNSET" -> Color(0xFFEA580C)
    "BERRY" -> Color(0xFFDB2777)
    "MONO" -> Color(0xFF52525B)
    else -> null
}

@Composable
fun MeshExpressiveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true, // Monet Dynamic Color enabled by default on Android 12+
    amoledDark: Boolean = false,
    accentId: String = ACCENT_MONET_ID,
    customAccentArgb: Int = 0xFF6750A4.toInt(),
    wallpaperAccentArgb: Int = 0xFF6750A4.toInt(),
    translucentCards: Boolean = false,
    cardAlpha: Float = 0.75f,
    hasWallpaper: Boolean = false,
    liquidGlass: Boolean = false,
    cornerScale: Float = 1.0f,
    fontId: String = APP_FONT_SYSTEM,
    fontScale: Float = 1.0f,
    fontWeightDelta: Int = 0,
    sfProHeadings: Boolean? = null,
    uiAccentPreset: String? = null,
    uiCardCornerRadiusDp: Int? = null,
    content: @Composable () -> Unit
) {
    val themeContext = LocalContext.current
    androidx.compose.runtime.remember(themeContext) {
        AppFontPreferences.init(themeContext)
        VibeAdvancedSettingsStore.current(themeContext)
    }
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val visualCfg by ru.mesh.expressive.data.local.VisualCustomizationStore.state.collectAsState()
    val effectiveAccentPreset = (uiAccentPreset ?: advSettings.uiAccentPreset).uppercase()
    val designCornerOverride = when (visualCfg.designLanguage) {
        ru.mesh.expressive.data.local.UiDesignLanguage.NEO_BRUTALISM -> 8
        ru.mesh.expressive.data.local.UiDesignLanguage.NOTHING_OS -> 12
        ru.mesh.expressive.data.local.UiDesignLanguage.CYBERPUNK_HUD -> 10
        ru.mesh.expressive.data.local.UiDesignLanguage.SOFT_CLAY -> 28
        ru.mesh.expressive.data.local.UiDesignLanguage.IOS_LIQUID -> 22
        ru.mesh.expressive.data.local.UiDesignLanguage.MATERIAL_EXPRESSIVE -> visualCfg.cardCornerRadiusDp
    }
    val effectiveCardCornerDp = (uiCardCornerRadiusDp ?: designCornerOverride).coerceIn(8, 32)
    val effectiveGlassBlurPercent = advSettings.uiGlassBlurPercent.coerceIn(0, 100)
    val effectiveDensityMode = when (visualCfg.uiDensity) {
        ru.mesh.expressive.data.local.UiDensityMode.COMPACT -> "COMPACT"
        ru.mesh.expressive.data.local.UiDensityMode.SPACIOUS -> "COZY"
        ru.mesh.expressive.data.local.UiDensityMode.STANDARD -> advSettings.uiDensityMode
    }

    val rawBaseColorScheme = when {
        accentId == ACCENT_MONET_ID -> {
            if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (darkTheme) dynamicDarkColorScheme(themeContext) else dynamicLightColorScheme(themeContext)
            } else {
                if (darkTheme) DarkColorScheme else LightColorScheme
            }
        }
        accentId == ACCENT_WALLPAPER_ID -> generateM3ColorScheme(Color(wallpaperAccentArgb), darkTheme)
        accentId == ACCENT_CUSTOM_ID -> generateM3ColorScheme(Color(customAccentArgb), darkTheme)
        else -> {
            val preset = PRESET_ACCENTS.find { it.id == accentId }
            if (preset != null) {
                generateM3ColorScheme(preset.seedColor, darkTheme)
            } else {
                if (darkTheme) DarkColorScheme else LightColorScheme
            }
        }
    }

    val baseColorScheme = if (effectiveAccentPreset != "DEFAULT") {
        val seed = accentPresetSeedColor(effectiveAccentPreset)
        if (seed != null) {
            val presetScheme = generateM3ColorScheme(seed, darkTheme)
            if (effectiveAccentPreset == "MONO") {
                presetScheme.copy(
                    primary = if (darkTheme) Color(0xFFE4E4E7) else Color(0xFF27272A),
                    onPrimary = if (darkTheme) Color(0xFF18181B) else Color(0xFFFFFFFF),
                    primaryContainer = if (darkTheme) Color(0xFF3F3F46) else Color(0xFFE4E4E7),
                    onPrimaryContainer = if (darkTheme) Color(0xFFFAFAFA) else Color(0xFF18181B),
                    secondary = if (darkTheme) Color(0xFFA1A1AA) else Color(0xFF52525B),
                    secondaryContainer = if (darkTheme) Color(0xFF27272A) else Color(0xFFF4F4F5),
                    tertiary = if (darkTheme) Color(0xFFD4D4D8) else Color(0xFF3F3F46),
                    tertiaryContainer = if (darkTheme) Color(0xFF3F3F46) else Color(0xFFE4E4E7),
                )
            } else {
                rawBaseColorScheme.copy(
                    primary = presetScheme.primary,
                    onPrimary = presetScheme.onPrimary,
                    primaryContainer = presetScheme.primaryContainer,
                    onPrimaryContainer = presetScheme.onPrimaryContainer,
                    secondary = presetScheme.secondary,
                    onSecondary = presetScheme.onSecondary,
                    secondaryContainer = presetScheme.secondaryContainer,
                    onSecondaryContainer = presetScheme.onSecondaryContainer,
                    tertiary = presetScheme.tertiary,
                    onTertiary = presetScheme.onTertiary,
                    tertiaryContainer = presetScheme.tertiaryContainer,
                    onTertiaryContainer = presetScheme.onTertiaryContainer,
                )
            }
        } else {
            rawBaseColorScheme
        }
    } else {
        rawBaseColorScheme
    }

    val amoledColorScheme = if (darkTheme && amoledDark) {
        baseColorScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0A0A0A),
            surfaceContainer = Color(0xFF121212),
            surfaceContainerHigh = Color(0xFF1A1A1A),
            surfaceContainerHighest = Color(0xFF222222),
            surfaceVariant = Color(0xFF161616)
        )
    } else {
        baseColorScheme
    }

    val materialColorScheme = when (visualCfg.surfaceMaterial) {
        ru.mesh.expressive.data.local.SurfaceMaterialPreset.LIQUID_GLASS,
        ru.mesh.expressive.data.local.SurfaceMaterialPreset.IOS_GLASS -> {
            val a = (1f - visualCfg.materialDepth * 0.58f).coerceIn(0.32f, 0.92f)
            amoledColorScheme.copy(
                surfaceContainerLowest = amoledColorScheme.surfaceContainerLowest.copy(alpha = a),
                surfaceContainerLow = amoledColorScheme.surfaceContainerLow.copy(alpha = a),
                surfaceContainer = amoledColorScheme.surfaceContainer.copy(alpha = a),
                surfaceContainerHigh = amoledColorScheme.surfaceContainerHigh.copy(alpha = a),
                outlineVariant = amoledColorScheme.primary.copy(alpha = 0.42f)
            )
        }
        ru.mesh.expressive.data.local.SurfaceMaterialPreset.MATTE_FROST -> {
            val a = (1f - visualCfg.materialDepth * 0.28f).coerceIn(0.65f, 0.96f)
            amoledColorScheme.copy(
                surfaceContainerLow = amoledColorScheme.surfaceContainerLow.copy(alpha = a),
                surfaceContainer = amoledColorScheme.surfaceContainer.copy(alpha = a)
            )
        }
        ru.mesh.expressive.data.local.SurfaceMaterialPreset.NEON_EDGE -> {
            amoledColorScheme.copy(
                outlineVariant = amoledColorScheme.primary.copy(alpha = (0.45f + visualCfg.materialDepth * 0.45f).coerceIn(0.4f, 0.95f)),
                outline = amoledColorScheme.primary
            )
        }
        ru.mesh.expressive.data.local.SurfaceMaterialPreset.CARBON_MESH -> if (darkTheme) {
            amoledColorScheme.copy(
                surfaceContainerLow = Color(0xFF10131A),
                surfaceContainer = Color(0xFF161B24),
                surfaceContainerHigh = Color(0xFF1E2430),
                outlineVariant = Color(0xFF334155)
            )
        } else amoledColorScheme
        ru.mesh.expressive.data.local.SurfaceMaterialPreset.CERAMIC -> {
            amoledColorScheme.copy(
                surfaceContainerLow = if (darkTheme) Color(0xFF1B1D24) else Color(0xFFFAFBFD),
                surfaceContainer = if (darkTheme) Color(0xFF232630) else Color(0xFFF3F6FA),
                outlineVariant = if (darkTheme) Color(0x55FFFFFF) else Color(0x33000000)
            )
        }
        ru.mesh.expressive.data.local.SurfaceMaterialPreset.NEUMORPH_3D -> {
            amoledColorScheme.copy(
                surfaceContainerLow = if (darkTheme) Color(0xFF191C22) else Color(0xFFECEFF4),
                surfaceContainer = if (darkTheme) Color(0xFF20242C) else Color(0xFFE5E9F0),
                outlineVariant = amoledColorScheme.onSurface.copy(alpha = 0.18f)
            )
        }
        ru.mesh.expressive.data.local.SurfaceMaterialPreset.STANDARD -> amoledColorScheme
    }

    val designColorScheme = when (visualCfg.designLanguage) {
        ru.mesh.expressive.data.local.UiDesignLanguage.NOTHING_OS -> materialColorScheme.copy(
            primary = Color(0xFFFF2A2A),
            onPrimary = Color.White,
            secondary = if (darkTheme) Color(0xFFE4E4E7) else Color(0xFF18181B),
            outlineVariant = if (darkTheme) Color(0x66FFFFFF) else Color(0x66000000)
        )
        ru.mesh.expressive.data.local.UiDesignLanguage.CYBERPUNK_HUD -> materialColorScheme.copy(
            primary = Color(0xFF00F5FF),
            onPrimary = Color(0xFF061018),
            secondary = Color(0xFFFF2E93),
            tertiary = Color(0xFFFDE047),
            outlineVariant = Color(0x8800F5FF)
        )
        ru.mesh.expressive.data.local.UiDesignLanguage.NEO_BRUTALISM -> materialColorScheme.copy(
            outlineVariant = if (darkTheme) Color(0xFFFFFFFF) else Color(0xFF000000),
            outline = if (darkTheme) Color(0xFFFFFFFF) else Color(0xFF000000)
        )
        else -> materialColorScheme
    }

    val translucentColorScheme = if (translucentCards) {
        val baseAlpha = if (liquidGlass && hasWallpaper) {
            if (darkTheme) 0.14f else 0.18f
        } else {
            cardAlpha.coerceIn(0.35f, 1f)
        }
        val glassFactor = effectiveGlassBlurPercent / 100f
        val clampedAlpha = (1f - (1f - baseAlpha) * glassFactor).coerceIn(0.14f, 1f)
        designColorScheme.copy(
            surfaceContainerLowest = designColorScheme.surfaceContainerLowest.copy(alpha = clampedAlpha),
            surfaceContainerLow = designColorScheme.surfaceContainerLow.copy(alpha = clampedAlpha),
            surfaceContainer = designColorScheme.surfaceContainer.copy(alpha = clampedAlpha),
            surfaceContainerHigh = designColorScheme.surfaceContainerHigh.copy(alpha = clampedAlpha),
            surfaceContainerHighest = designColorScheme.surfaceContainerHighest.copy(alpha = clampedAlpha),
            surfaceVariant = designColorScheme.surfaceVariant.copy(alpha = clampedAlpha),
            primaryContainer = designColorScheme.primaryContainer.copy(alpha = clampedAlpha),
            secondaryContainer = designColorScheme.secondaryContainer.copy(alpha = clampedAlpha),
            tertiaryContainer = designColorScheme.tertiaryContainer.copy(alpha = clampedAlpha),
            errorContainer = designColorScheme.errorContainer.copy(alpha = clampedAlpha)
        )
    } else {
        designColorScheme
    }

    val colorScheme = if (hasWallpaper) {
        translucentColorScheme.copy(
            background = Color.Transparent,
            surface = Color.Transparent
        )
    } else {
        translucentColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    @Suppress("DEPRECATION")
    val customRippleTheme = androidx.compose.runtime.remember(colorScheme) {
        object : androidx.compose.material.ripple.RippleTheme {
            @Composable
            override fun defaultColor() = colorScheme.primary

            @Composable
            override fun rippleAlpha() = androidx.compose.material.ripple.RippleAlpha(
                draggedAlpha = 0.08f,
                focusedAlpha = 0.08f,
                hoveredAlpha = 0.06f,
                pressedAlpha = 0.10f
            )
        }
    }

    val clampedCorner = (cornerScale * (effectiveCardCornerDp / 22f)).coerceIn(0.5f, 1.5f)
    val scaledShapes = androidx.compose.material3.Shapes(
        extraSmall = androidx.compose.foundation.shape.RoundedCornerShape((4f * clampedCorner).dp),
        small = androidx.compose.foundation.shape.RoundedCornerShape((8f * clampedCorner).dp),
        medium = androidx.compose.foundation.shape.RoundedCornerShape((12f * clampedCorner).dp),
        large = androidx.compose.foundation.shape.RoundedCornerShape(effectiveCardCornerDp.dp),
        extraLarge = androidx.compose.foundation.shape.RoundedCornerShape((effectiveCardCornerDp + 6).coerceAtMost(36).dp)
    )

    val sfProHeadingsPref by AppFontPreferences.sfProHeadings.collectAsState()
    val effectiveSfProHeadings = sfProHeadings ?: sfProHeadingsPref

    val typography = androidx.compose.runtime.remember(fontId, fontScale, fontWeightDelta, effectiveSfProHeadings) {
        val headingFamily = if (effectiveSfProHeadings) {
            fontFamilyForId(APP_FONT_SF_PRO, fontWeightDelta)
        } else {
            null
        }
        val baseTypography = buildAppTypography(
            fontFamily = fontFamilyForId(fontId, fontWeightDelta),
            fontScale = fontScale,
            fontWeightDelta = fontWeightDelta,
            headingFontFamily = headingFamily
        )
        applyExpressiveTypography(baseTypography, fontWeightDelta)
    }

    @Suppress("DEPRECATION")
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material.ripple.LocalRippleTheme provides customRippleTheme,
        LocalIsDarkTheme provides darkTheme,
        LocalVibeCardCornerRadiusDp provides effectiveCardCornerDp.dp,
        LocalVibeDensityMode provides effectiveDensityMode,
        LocalVibeGlassBlurPercent provides effectiveGlassBlurPercent,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = scaledShapes,
            content = content
        )
    }
}

/**
 * Material 3 Expressive typographic polish:
 * confident bold display/headline hierarchy with tight negative tracking and
 * tabular numerals ("tnum") for numeric stability while preserving user font choice,
 * scale, and weight delta.
 */
private fun applyExpressiveTypography(
    base: Typography,
    fontWeightDelta: Int
): Typography {
    fun expressiveWeight(target: FontWeight): FontWeight =
        FontWeight((target.weight + fontWeightDelta).coerceIn(100, 900))

    return base.copy(
        displayLarge = base.displayLarge.copy(
            fontWeight = expressiveWeight(FontWeight.Bold),
            letterSpacing = (-1.0).sp,
            fontFeatureSettings = "tnum"
        ),
        displayMedium = base.displayMedium.copy(
            fontWeight = expressiveWeight(FontWeight.Bold),
            letterSpacing = (-0.75).sp,
            fontFeatureSettings = "tnum"
        ),
        displaySmall = base.displaySmall.copy(
            fontWeight = expressiveWeight(FontWeight.Bold),
            letterSpacing = (-0.5).sp,
            fontFeatureSettings = "tnum"
        ),
        headlineLarge = base.headlineLarge.copy(
            fontWeight = expressiveWeight(FontWeight.Bold),
            letterSpacing = (-0.6).sp
        ),
        headlineMedium = base.headlineMedium.copy(
            fontWeight = expressiveWeight(FontWeight.Bold),
            letterSpacing = (-0.5).sp
        ),
        headlineSmall = base.headlineSmall.copy(
            fontWeight = expressiveWeight(FontWeight.SemiBold),
            letterSpacing = (-0.25).sp
        ),
        titleLarge = base.titleLarge.copy(
            fontWeight = expressiveWeight(FontWeight.SemiBold),
            letterSpacing = (-0.2).sp
        ),
        labelLarge = base.labelLarge.copy(
            fontFeatureSettings = "tnum"
        ),
        labelMedium = base.labelMedium.copy(
            fontFeatureSettings = "tnum"
        )
    )
}
