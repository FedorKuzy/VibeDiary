package ru.mesh.expressive.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.ui.theme.ACCENT_CUSTOM_ID
import ru.mesh.expressive.ui.theme.ExpressiveBadgeShape
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.ThemePresetShareCodec

/**
 * Курируемый пресет оформления для «Студии тем Aurora» (VibeДневник v5.1.0).
 * Полностью чистая Kotlin-модель без Android-зависимостей — удобно тестировать на JVM.
 */
data class AuroraPreset(
    val id: String,
    val name: String,
    val description: String,
    val tag: String,
    val themeMode: String,
    val amoledDark: Boolean,
    val accentArgb: Int,
    val secondarySwatchArgb: Int,
    val surfaceSwatchArgb: Int,
    val liquidGlass: Boolean,
    val translucentCards: Boolean,
    val cardOpacity: Float,
    val cardCornerScale: Float,
    val cardCornerRadiusDp: Int,
    val glassBlurPercent: Int,
    val densityMode: String,
)

object AuroraThemePresets {
    val presets: List<AuroraPreset> = listOf(
        AuroraPreset(
            id = "aurora_borealis",
            name = "Аврора",
            description = "Глубокий индиго-фиолетовый акцент, мягкое жидкое стекло и выразительные углы",
            tag = "Liquid Glass",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFF6D4AFF.toInt(),
            secondarySwatchArgb = 0xFF00D4FF.toInt(),
            surfaceSwatchArgb = 0xFF151326.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.72f,
            cardCornerScale = 1.15f,
            cardCornerRadiusDp = 24,
            glassBlurPercent = 85,
            densityMode = "COZY",
        ),
        AuroraPreset(
            id = "midnight_amoled",
            name = "Ночной AMOLED",
            description = "Чистый чёрный #000000, контрастный электрик-синий акцент и экономия OLED",
            tag = "AMOLED",
            themeMode = "DARK",
            amoledDark = true,
            accentArgb = 0xFF2979FF.toInt(),
            secondarySwatchArgb = 0xFF00B0FF.toInt(),
            surfaceSwatchArgb = 0xFF000000.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 1.0f,
            cardCornerScale = 0.85f,
            cardCornerRadiusDp = 18,
            glassBlurPercent = 0,
            densityMode = "COMPACT",
        ),
        AuroraPreset(
            id = "nordic_paper",
            name = "Северная бумага",
            description = "Спокойная светлая тема, тёплый графитовый акцент и ровные матовые карточки",
            tag = "Светлая",
            themeMode = "LIGHT",
            amoledDark = false,
            accentArgb = 0xFF546E7A.toInt(),
            secondarySwatchArgb = 0xFF8D6E63.toInt(),
            surfaceSwatchArgb = 0xFFF6F4F0.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 1.0f,
            cardCornerScale = 0.75f,
            cardCornerRadiusDp = 16,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "sakura_glass",
            name = "Сакура",
            description = "Нежный розово-малиновый акцент, мягкие скругления и воздушная полупрозрачность",
            tag = "Нежная",
            themeMode = "LIGHT",
            amoledDark = false,
            accentArgb = 0xFFE91E63.toInt(),
            secondarySwatchArgb = 0xFFF48FB1.toInt(),
            surfaceSwatchArgb = 0xFFFFF0F5.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.80f,
            cardCornerScale = 1.25f,
            cardCornerRadiusDp = 26,
            glassBlurPercent = 75,
            densityMode = "COZY",
        ),
        AuroraPreset(
            id = "forest_focus",
            name = "Лесной фокус",
            description = "Изумрудно-шалфейная палитра для спокойной учёбы и концентрации без усталости глаз",
            tag = "Фокус",
            themeMode = "SYSTEM",
            amoledDark = false,
            accentArgb = 0xFF2E7D32.toInt(),
            secondarySwatchArgb = 0xFF66BB6A.toInt(),
            surfaceSwatchArgb = 0xFF101C14.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 0.95f,
            cardCornerScale = 1.0f,
            cardCornerRadiusDp = 20,
            glassBlurPercent = 20,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "cyber_cobalt",
            name = "Кибер-кобальт",
            description = "Глубокий тёмно-синий с неоновым цианом и чёткой современной геометрией",
            tag = "Неон",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFF00BCD4.toInt(),
            secondarySwatchArgb = 0xFF3D5AFE.toInt(),
            surfaceSwatchArgb = 0xFF0B132B.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.78f,
            cardCornerScale = 0.65f,
            cardCornerRadiusDp = 14,
            glassBlurPercent = 55,
            densityMode = "COMPACT",
        ),
        AuroraPreset(
            id = "tokyo_sunset",
            name = "Закат Токио",
            description = "Тёплый кораллово-янтарный градиент на глубоком сливовом фоне",
            tag = "Тёплая",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFFFF6E40.toInt(),
            secondarySwatchArgb = 0xFFFFAB40.toInt(),
            surfaceSwatchArgb = 0xFF1A1018.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.42f,
            cardCornerScale = 1.15f,
            cardCornerRadiusDp = 24,
            glassBlurPercent = 0,
            densityMode = "COZY",
        ),
        AuroraPreset(
            id = "ocean_abyss",
            name = "Ночной океан",
            description = "Бирюзово-морской акцент на чистом AMOLED с мягкими стеклянными гранями",
            tag = "AMOLED Glass",
            themeMode = "DARK",
            amoledDark = true,
            accentArgb = 0xFF00BFA5.toInt(),
            secondarySwatchArgb = 0xFF26C6DA.toInt(),
            surfaceSwatchArgb = 0xFF000000.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.36f,
            cardCornerScale = 1.05f,
            cardCornerRadiusDp = 22,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "warm_espresso",
            name = "Тёплый эспрессо",
            description = "Уютные кофейно-карамельные оттенки для вечерней подготовки без бликов",
            tag = "Уютная",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFFD4A373.toInt(),
            secondarySwatchArgb = 0xFFE9C46A.toInt(),
            surfaceSwatchArgb = 0xFF1B1613.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 1.0f,
            cardCornerScale = 1.0f,
            cardCornerRadiusDp = 20,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "lavender_mist",
            name = "Лавандовый туман",
            description = "Светлая воздушная палитра с сиреневым акцентом и мягким матовым стеклом",
            tag = "Светлая",
            themeMode = "LIGHT",
            amoledDark = false,
            accentArgb = 0xFF7C4DFF.toInt(),
            secondarySwatchArgb = 0xFFB388FF.toInt(),
            surfaceSwatchArgb = 0xFFF5F2FF.toInt(),
            liquidGlass = false,
            translucentCards = true,
            cardOpacity = 0.76f,
            cardCornerScale = 1.2f,
            cardCornerRadiusDp = 24,
            glassBlurPercent = 40,
            densityMode = "COZY",
        ),
        AuroraPreset(
            id = "emerald_neon",
            name = "Изумрудный неон",
            description = "Сочный лаймово-изумрудный акцент на чистом чёрном OLED-фоне",
            tag = "OLED",
            themeMode = "DARK",
            amoledDark = true,
            accentArgb = 0xFF00E676.toInt(),
            secondarySwatchArgb = 0xFF69F0AE.toInt(),
            surfaceSwatchArgb = 0xFF000000.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 1.0f,
            cardCornerScale = 0.85f,
            cardCornerRadiusDp = 18,
            glassBlurPercent = 0,
            densityMode = "COMPACT",
        ),
        AuroraPreset(
            id = "titanium_mono",
            name = "Титан Монохром",
            description = "Сдержанный минимализм в стиле титанового корпуса и строгой типографики",
            tag = "Минимализм",
            themeMode = "DARK",
            amoledDark = true,
            accentArgb = 0xFFB0BEC5.toInt(),
            secondarySwatchArgb = 0xFF78909C.toInt(),
            surfaceSwatchArgb = 0xFF000000.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.38f,
            cardCornerScale = 0.7f,
            cardCornerRadiusDp = 16,
            glassBlurPercent = 0,
            densityMode = "COMPACT",
        ),
        // ==================== v5.8.0: Легендарные палитры GitHub & соцсетей ====================
        AuroraPreset(
            id = "catppuccin_mocha",
            name = "Catppuccin Мокка",
            description = "Культовая пастельная тёмная тема GitHub (catppuccin/catppuccin) с лавандовым акцентом Mauve",
            tag = "GitHub • Пастель",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFFCBA6F7.toInt(),
            secondarySwatchArgb = 0xFF89B4FA.toInt(),
            surfaceSwatchArgb = 0xFF1E1E2E.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.78f,
            cardCornerScale = 1.1f,
            cardCornerRadiusDp = 22,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "catppuccin_latte",
            name = "Catppuccin Латте",
            description = "Светлая пастельная версия Catppuccin с мягким фиолетовым акцентом и кремовой бумагой",
            tag = "GitHub • Светлая",
            themeMode = "LIGHT",
            amoledDark = false,
            accentArgb = 0xFF8839EF.toInt(),
            secondarySwatchArgb = 0xFF1E66F5.toInt(),
            surfaceSwatchArgb = 0xFFEFF1F5.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 1.0f,
            cardCornerScale = 1.05f,
            cardCornerRadiusDp = 20,
            glassBlurPercent = 0,
            densityMode = "COZY",
        ),
        AuroraPreset(
            id = "tokyo_night_storm",
            name = "Tokyo Night Ночь",
            description = "Официальная палитра folke/tokyonight: ночной индиго #1A1B26 и неоново-синий #7AA2F7",
            tag = "GitHub • Токио",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFF7AA2F7.toInt(),
            secondarySwatchArgb = 0xFFBB9AF7.toInt(),
            surfaceSwatchArgb = 0xFF1A1B26.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.70f,
            cardCornerScale = 0.95f,
            cardCornerRadiusDp = 20,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "rose_pine_main",
            name = "Rosé Pine Роза",
            description = "Эстетичный минимализм rose-pine/palette: глубокий сливовый фон и пудрово-розовый акцент",
            tag = "GitHub • Эстетика",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFFEB6F92.toInt(),
            secondarySwatchArgb = 0xFFC4A7E7.toInt(),
            surfaceSwatchArgb = 0xFF191724.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.74f,
            cardCornerScale = 1.2f,
            cardCornerRadiusDp = 24,
            glassBlurPercent = 0,
            densityMode = "COZY",
        ),
        AuroraPreset(
            id = "kanagawa_wave",
            name = "Kanagawa Волна",
            description = "Японская гравюра Хокусая (rebelot/kanagawa): чернильный Sumi Ink и кристально-синий акцент",
            tag = "GitHub • Япония",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFF7E9CD8.toInt(),
            secondarySwatchArgb = 0xFFD27E99.toInt(),
            surfaceSwatchArgb = 0xFF1F1F28.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 0.96f,
            cardCornerScale = 0.9f,
            cardCornerRadiusDp = 18,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "dracula_classic",
            name = "Dracula Классика",
            description = "Легендарная высококонтрастная палитра dracula-theme: графит #282A36 и яркий фиолет #BD93F9",
            tag = "GitHub • Контраст",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFFBD93F9.toInt(),
            secondarySwatchArgb = 0xFFFF79C6.toInt(),
            surfaceSwatchArgb = 0xFF282A36.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 1.0f,
            cardCornerScale = 0.85f,
            cardCornerRadiusDp = 18,
            glassBlurPercent = 0,
            densityMode = "COMPACT",
        ),
        AuroraPreset(
            id = "gruvbox_retro",
            name = "Gruvbox Ретро",
            description = "Тёплая винтажная палитра morhetz/gruvbox с янтарно-оранжевым акцентом для комфорта глаз",
            tag = "GitHub • Ретро",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFFFE8019.toInt(),
            secondarySwatchArgb = 0xFFFABD2F.toInt(),
            surfaceSwatchArgb = 0xFF282828.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 1.0f,
            cardCornerScale = 0.8f,
            cardCornerRadiusDp = 16,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "nord_arctic",
            name = "Nord Арктика",
            description = "Северная арктическая палитра nordtheme/nord: полярная ночь и ледяной голубой Frost",
            tag = "GitHub • Арктика",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFF88C0D0.toInt(),
            secondarySwatchArgb = 0xFF81A1C1.toInt(),
            surfaceSwatchArgb = 0xFF2E3440.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.82f,
            cardCornerScale = 1.0f,
            cardCornerRadiusDp = 20,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "everforest_pine",
            name = "Everforest Хвоя",
            description = "Спокойная хвойная палитра sainnhe/everforest с мягким мятно-зелёным акцентом без усталости глаз",
            tag = "GitHub • Природа",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFFA7C080.toInt(),
            secondarySwatchArgb = 0xFF83C092.toInt(),
            surfaceSwatchArgb = 0xFF2D353B.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 0.98f,
            cardCornerScale = 1.05f,
            cardCornerRadiusDp = 22,
            glassBlurPercent = 0,
            densityMode = "COZY",
        ),
        AuroraPreset(
            id = "synthwave_84",
            name = "Synthwave '84 Неон",
            description = "Неоновый ретровейв 80-х в стиле TikTok/GitHub: горячая фуксия #FF7EDB на глубоком OLED",
            tag = "Ретровейв • OLED",
            themeMode = "DARK",
            amoledDark = true,
            accentArgb = 0xFFFF7EDB.toInt(),
            secondarySwatchArgb = 0xFF36F9F6.toInt(),
            surfaceSwatchArgb = 0xFF000000.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.45f,
            cardCornerScale = 1.15f,
            cardCornerRadiusDp = 24,
            glassBlurPercent = 0,
            densityMode = "STANDARD",
        ),
        AuroraPreset(
            id = "instagram_sunset",
            name = "Instagram Закат",
            description = "Сочный градиент сторис: малиново-розовый акцент #E1306C и тёплый янтарь на тёмном стекле",
            tag = "Instagram • Тренд",
            themeMode = "DARK",
            amoledDark = false,
            accentArgb = 0xFFE1306C.toInt(),
            secondarySwatchArgb = 0xFFF77737.toInt(),
            surfaceSwatchArgb = 0xFF180D16.toInt(),
            liquidGlass = true,
            translucentCards = true,
            cardOpacity = 0.62f,
            cardCornerScale = 1.25f,
            cardCornerRadiusDp = 26,
            glassBlurPercent = 0,
            densityMode = "COZY",
        ),
        AuroraPreset(
            id = "matcha_latte_aesthetic",
            name = "Матча Латте",
            description = "Эстетика Pinterest и TikTok: нежный зелёный чай матча на чистом кремово-белом фоне",
            tag = "TikTok • Светлая",
            themeMode = "LIGHT",
            amoledDark = false,
            accentArgb = 0xFF6B8E23.toInt(),
            secondarySwatchArgb = 0xFFA3B18A.toInt(),
            surfaceSwatchArgb = 0xFFF7F8F2.toInt(),
            liquidGlass = false,
            translucentCards = false,
            cardOpacity = 1.0f,
            cardCornerScale = 1.15f,
            cardCornerRadiusDp = 24,
            glassBlurPercent = 0,
            densityMode = "COZY",
        ),
    )

    fun findById(id: String): AuroraPreset? =
        presets.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }

    fun matchesCurrent(
        themeMode: String,
        amoledDark: Boolean,
        accentPresetId: String,
        customAccentArgb: Int,
    ): AuroraPreset? {
        if (!accentPresetId.equals(ACCENT_CUSTOM_ID, ignoreCase = true)) return null
        return presets.firstOrNull { preset ->
            preset.themeMode.equals(themeMode, ignoreCase = true) &&
                preset.amoledDark == amoledDark &&
                preset.accentArgb == customAccentArgb
        }
    }

    fun applyToAdvancedSettings(
        preset: AuroraPreset,
        base: VibeAdvancedSettings,
    ): VibeAdvancedSettings = base.copy(
        uiAccentPreset = "DEFAULT",
        uiCardCornerRadiusDp = preset.cardCornerRadiusDp,
        uiGlassBlurPercent = preset.glassBlurPercent,
        uiDensityMode = preset.densityMode,
    ).normalized()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeStudioSheet(
    viewModel: MeshMainViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val haptics = rememberExpressiveHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val themeMode by viewModel.themeMode.collectAsState()
    val isAmoledDark by viewModel.isAmoledDark.collectAsState()
    val accentPresetId by viewModel.accentPresetId.collectAsState()
    val customAccentArgb by viewModel.customAccentArgb.collectAsState()
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()

    val activePreset = remember(themeMode, isAmoledDark, accentPresetId, customAccentArgb) {
        AuroraThemePresets.matchesCurrent(
            themeMode = themeMode,
            amoledDark = isAmoledDark,
            accentPresetId = accentPresetId,
            customAccentArgb = customAccentArgb,
        )
    }

    var showImportBox by remember { mutableStateOf(false) }
    var importCodeDraft by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }

    fun applyAuroraPreset(preset: AuroraPreset) {
        haptics.confirm()
        viewModel.setThemeMode(preset.themeMode)
        viewModel.toggleAmoledDark(preset.amoledDark)
        viewModel.setAccentPreset(ACCENT_CUSTOM_ID, preset.accentArgb)
        viewModel.toggleLiquidGlass(preset.liquidGlass)
        viewModel.toggleTranslucentCards(preset.translucentCards)
        viewModel.setCardOpacity(preset.cardOpacity)
        viewModel.setCardCornerScale(preset.cardCornerScale)
        VibeAdvancedSettingsStore.update(context) { current ->
            AuroraThemePresets.applyToAdvancedSettings(preset, current)
        }
        Toast.makeText(context, "Применена тема «${preset.name}»", Toast.LENGTH_SHORT).show()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Заголовок студии
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(46.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Студия тем Aurora",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "6 готовых палитр в 1 касание и обмен кодом темы",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Сетка 2x3 курируемых пресетов
            val rows = remember { AuroraThemePresets.presets.chunked(2) }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        pair.forEach { preset ->
                            AuroraPresetCard(
                                preset = preset,
                                isSelected = activePreset?.id == preset.id,
                                onClick = { applyAuroraPreset(preset) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // Блок экспорта / импорта кода темы через ThemePresetShareCodec
            Surface(
                shape = ExpressiveCardShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Поделиться кодом темы",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Экспорт и импорт пресета (${ThemePresetShareCodec.PREFIX}...)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val code = ThemePresetShareCodec.encodeThemeCode(advSettings)
                                clipboardManager.setText(AnnotatedString(code))
                                haptics.confirm()
                                Toast.makeText(context, "Код темы скопирован в буфер", Toast.LENGTH_SHORT).show()
                            },
                            shape = PillShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Экспорт", maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                showImportBox = !showImportBox
                                importError = null
                                if (showImportBox && importCodeDraft.isBlank()) {
                                    val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                                    if (clip.startsWith(ThemePresetShareCodec.PREFIX)) {
                                        importCodeDraft = clip
                                    }
                                }
                            },
                            shape = PillShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Импорт", maxLines = 1)
                        }
                    }

                    AnimatedVisibility(visible = showImportBox) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = importCodeDraft,
                                onValueChange = {
                                    importCodeDraft = it
                                    importError = null
                                },
                                label = { Text("Код темы") },
                                placeholder = { Text("${ThemePresetShareCodec.PREFIX}...") },
                                isError = importError != null,
                                supportingText = importError?.let { err -> { Text(err) } },
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth(),
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                                            if (clip.isNotBlank()) {
                                                importCodeDraft = clip
                                                importError = null
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentPaste,
                                            contentDescription = "Вставить из буфера",
                                        )
                                    }
                                },
                            )

                            Button(
                                onClick = {
                                    val result = ThemePresetShareCodec.decodeThemeCode(
                                        code = importCodeDraft,
                                        base = advSettings,
                                    )
                                    result.onSuccess { decoded ->
                                        VibeAdvancedSettingsStore.update(context) { decoded }
                                        haptics.confirm()
                                        importError = null
                                        showImportBox = false
                                        Toast.makeText(context, "Код темы применён", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        haptics.reject()
                                        importError = err.message ?: "Некорректный код темы"
                                    }
                                },
                                enabled = importCodeDraft.isNotBlank(),
                                shape = PillShape,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Применить код темы")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuroraPresetCard(
    preset: AuroraPreset,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accentColor = Color(preset.accentArgb)
    val secondaryColor = Color(preset.secondarySwatchArgb)
    val surfaceColor = Color(preset.surfaceSwatchArgb)

    val borderStroke = if (isSelected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f))
    }

    Surface(
        shape = ExpressiveCardShape,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = borderStroke,
        modifier = modifier
            .clip(ExpressiveCardShape)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Визуальное мини-превью палитры
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                surfaceColor,
                                accentColor.copy(alpha = 0.85f),
                                secondaryColor.copy(alpha = 0.90f),
                            )
                        )
                    )
                    .border(
                        width = 0.75.dp,
                        color = Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    .padding(8.dp),
            ) {
                Surface(
                    shape = PillShape,
                    color = Color.Black.copy(alpha = 0.42f),
                    modifier = Modifier.align(Alignment.TopStart),
                ) {
                    Text(
                        text = preset.tag,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.BottomEnd),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(surfaceColor)
                            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                    )
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                    )
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(secondaryColor)
                            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Активно",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    text = preset.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Режим + скругление
            Surface(
                shape = ExpressiveBadgeShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                val modeLabel = when (preset.themeMode) {
                    "DARK" -> if (preset.amoledDark) "AMOLED" else "Тёмная"
                    "LIGHT" -> "Светлая"
                    else -> "Системная"
                }
                val glassLabel = if (preset.liquidGlass) "Стекло" else "Матовая"
                Text(
                    text = "$modeLabel · $glassLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}
