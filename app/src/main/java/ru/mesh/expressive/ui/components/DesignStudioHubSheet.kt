package ru.mesh.expressive.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.automirrored.rounded.ViewQuilt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.local.BUILTIN_AURORA_GRADIENTS
import ru.mesh.expressive.data.local.EdgeGlowStyle
import ru.mesh.expressive.data.local.LiveBackdropStyle
import ru.mesh.expressive.data.local.MotionPersonality
import ru.mesh.expressive.data.local.ScheduleLayoutStyle
import ru.mesh.expressive.data.local.SurfaceMaterialPreset
import ru.mesh.expressive.data.local.TapEffectStyle
import ru.mesh.expressive.data.local.UiDensityMode
import ru.mesh.expressive.data.local.UiDesignLanguage
import ru.mesh.expressive.data.local.UiMotionStyleStore
import ru.mesh.expressive.data.local.VisualCustomizationStore
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.PillShape

/**
 * Единая аккуратная «Дизайн-студия Vibe» (v5.9.0):
 * все визуальные настройки разложены по 4 чистым вкладкам без каши:
 * 0 — Материалы (8 поверхностей + глубина + скругление)
 * 1 — Фоны и темы (9 градиентов + 5 живых фонов + Авто-AMOLED)
 * 2 — Раскладки (3D Трасса / Дорожная карта / TikTok Bento / Список + Плотность)
 * 3 — Гироскоп, анимации и вибро (3D-наклон + блик + физика + тест вибро 5/4/3/2)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesignStudioHubSheet(
    onOpenThemePresets: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val hapticsOn = LocalHapticFeedbackEnabled.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val visualCfg by VisualCustomizationStore.state.collectAsState()
    val motionStyle by UiMotionStyleStore.state.collectAsState()
    val gyroTilt by rememberGyroscopeTilt(enabled = visualCfg.gyroTiltEnabled)
    var selectedTab by remember { mutableIntStateOf(0) }

    val tabs = listOf(
        "Материалы" to Icons.Rounded.Layers,
        "Касания" to Icons.Rounded.TouchApp,
        "Фоны" to Icons.Rounded.Palette,
        "Раскладки" to Icons.AutoMirrored.Rounded.ViewQuilt,
        "Гироскоп" to Icons.Rounded.ScreenRotation
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Дизайн-студия Vibe",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Материалы, живые фоны, 3D-раскладки и гироскоп",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            // Живое окно предпросмотра (с выбранным живым фоном, материалом, скруглением и гироскопом!)
            val gradPreset = BUILTIN_AURORA_GRADIENTS.firstOrNull { it.id == visualCfg.customAuroraGradientId }
            val previewBrush = if (gradPreset != null && gradPreset.colorsArgb.size >= 2) {
                Brush.linearGradient(gradPreset.colorsArgb.map { Color(it) })
            } else {
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.secondaryContainer
                    )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp)
                    .gyroParallax3D(
                        tilt = gyroTilt,
                        enabled = visualCfg.gyroTiltEnabled,
                        intensity = visualCfg.gyroIntensity,
                        withHoloSheen = visualCfg.gyroHoloSheenEnabled
                    )
            ) {
                Surface(
                    shape = RoundedCornerShape(visualCfg.cardCornerRadiusDp.dp),
                    color = Color.Transparent,
                    border = BorderStroke(
                        width = if (visualCfg.surfaceMaterial == SurfaceMaterialPreset.NEON_EDGE) 2.dp else 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(previewBrush)) {
                        LiveBackdropOverlay(style = visualCfg.liveBackdrop)
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "${visualCfg.surfaceMaterial.title} • ${visualCfg.scheduleLayout.title}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "Фон: ${visualCfg.liveBackdrop.title} • Углы ${visualCfg.cardCornerRadiusDp}dp",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.82f)
                                )
                            }
                            Text(
                                text = "5",
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // 4 чистые вкладки категорий
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { idx, (label, icon) ->
                    FilterChip(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(label, fontWeight = FontWeight.SemiBold) },
                        shape = PillShape
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    // 8 материалов поверхностей (сетка 2×4)
                    Text("Материал поверхностей (8 стилей)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    SurfaceMaterialPreset.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { mat ->
                                val selected = visualCfg.surfaceMaterial == mat
                                Surface(
                                    onClick = {
                                        VisualCustomizationStore.update(context) { it.copy(surfaceMaterial = mat) }
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = mat.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = mat.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text("Глубина эффекта материала: ${(visualCfg.materialDepth * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = visualCfg.materialDepth,
                        onValueChange = { v -> VisualCustomizationStore.update(context) { it.copy(materialDepth = v) } },
                        valueRange = 0f..1f
                    )
                    Text("Скругление карточек: ${visualCfg.cardCornerRadiusDp} dp", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = visualCfg.cardCornerRadiusDp.toFloat(),
                        onValueChange = { v -> VisualCustomizationStore.update(context) { it.copy(cardCornerRadiusDp = v.toInt()) } },
                        valueRange = 10f..28f,
                        steps = 8
                    )
                }

                1 -> {
                    Text("Эффект при тапе под пальцем (8 стилей)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Появляется при каждом нажатии по любой кнопке или экрану — выбери и тапни в любом месте!",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TapEffectStyle.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { fx ->
                                val selected = visualCfg.tapEffect == fx
                                Surface(
                                    onClick = {
                                        ExpressiveHaptics.tap(view, hapticsOn)
                                        VisualCustomizationStore.update(context) { it.copy(tapEffect = fx) }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = fx.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Световой шлейф за пальцем", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("Хвост кометы при свайпе и скролле", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = visualCfg.fingerTrailEnabled,
                            onCheckedChange = { c ->
                                ExpressiveHaptics.toggle(view, c, hapticsOn)
                                VisualCustomizationStore.update(context) { it.copy(fingerTrailEnabled = c) }
                            }
                        )
                    }
                    Text("Живая OLED-рамка экрана (Edge Glow)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EdgeGlowStyle.entries.forEach { glow ->
                            FilterChip(
                                selected = visualCfg.edgeGlow == glow,
                                onClick = {
                                    ExpressiveHaptics.tabSwitch(view, hapticsOn)
                                    VisualCustomizationStore.update(context) { it.copy(edgeGlow = glow) }
                                },
                                label = { Text(glow.title) }
                            )
                        }
                    }
                    Text("Стиль дизайна интерфейса (6 языков)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        UiDesignLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = visualCfg.designLanguage == lang,
                                onClick = {
                                    ExpressiveHaptics.tabSwitch(view, hapticsOn)
                                    VisualCustomizationStore.update(context) { it.copy(designLanguage = lang) }
                                },
                                label = { Text(lang.title) }
                            )
                        }
                    }
                }

                2 -> {
                    Text("Живой анимированный фон", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LiveBackdropStyle.entries.forEach { bg ->
                            FilterChip(
                                selected = visualCfg.liveBackdrop == bg,
                                onClick = { VisualCustomizationStore.update(context) { it.copy(liveBackdrop = bg) } },
                                label = { Text(bg.title) }
                            )
                        }
                    }
                    Text("Градиент Aurora (9 палитр)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BUILTIN_AURORA_GRADIENTS.forEach { grad ->
                            FilterChip(
                                selected = visualCfg.customAuroraGradientId == grad.id,
                                onClick = { VisualCustomizationStore.update(context) { it.copy(customAuroraGradientId = grad.id) } },
                                label = { Text(grad.title) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Авто-AMOLED ночью (21:00–07:00)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("Чистый чёрный фон вечером", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = visualCfg.autoNightAmoledEnabled,
                            onCheckedChange = { c -> VisualCustomizationStore.update(context) { it.copy(autoNightAmoledEnabled = c) } }
                        )
                    }
                    Surface(
                        onClick = {
                            onDismiss()
                            onOpenThemePresets()
                        },
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Открыть 24 темы GitHub и трендов →",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp)
                        )
                    }
                }

                3 -> {
                    Text("Стиль расписания", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ScheduleLayoutStyle.entries.forEach { layout ->
                            FilterChip(
                                selected = visualCfg.scheduleLayout == layout,
                                onClick = {
                                    ExpressiveHaptics.tabSwitch(view, hapticsOn)
                                    VisualCustomizationStore.update(context) { it.copy(scheduleLayout = layout) }
                                    val modeId = when (layout) {
                                        ScheduleLayoutStyle.ROADMAP_3D -> "ROADMAP_3D"
                                        ScheduleLayoutStyle.TIKTOK_BENTO -> "TIKTOK_BENTO"
                                        ScheduleLayoutStyle.CLASSIC_LIST -> "LIST"
                                        ScheduleLayoutStyle.ROADMAP_CLASSIC -> "ROADMAP"
                                    }
                                    ru.mesh.expressive.data.local.VibeAdvancedSettingsStore.update(context) {
                                        it.copy(scheduleViewMode = modeId)
                                    }
                                },
                                label = { Text(layout.title) }
                            )
                        }
                    }
                    if (visualCfg.scheduleLayout == ScheduleLayoutStyle.ROADMAP_3D) {
                        Text("Транспорт на 3D-трассе", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("car" to "🏎️ Спорткар", "cyber" to "🚙 Кибер", "ship" to "🚀 Ракета", "ufo" to "🛸 НЛО").forEach { (id, title) ->
                                FilterChip(
                                    selected = visualCfg.roadVehicleId == id,
                                    onClick = { VisualCustomizationStore.update(context) { it.copy(roadVehicleId = id) } },
                                    label = { Text(title) }
                                )
                            }
                        }
                    }
                    Text("Плотность интерфейса", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UiDensityMode.entries.forEach { d ->
                            FilterChip(
                                selected = visualCfg.uiDensity == d,
                                onClick = { VisualCustomizationStore.update(context) { it.copy(uiDensity = d) } },
                                label = { Text(d.title) }
                            )
                        }
                    }
                }

                else -> {
                    Text("Физика анимаций", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MotionPersonality.entries.forEach { mp ->
                            FilterChip(
                                selected = motionStyle.personality == mp,
                                onClick = { UiMotionStyleStore.setPersonality(context, mp) },
                                label = { Text(mp.title) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("3D-параллакс от гироскопа", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Switch(
                            checked = visualCfg.gyroTiltEnabled,
                            onCheckedChange = { c -> VisualCustomizationStore.update(context) { it.copy(gyroTiltEnabled = c) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Голографический блик на «5»", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Switch(
                            checked = visualCfg.gyroHoloSheenEnabled,
                            onCheckedChange = { c -> VisualCustomizationStore.update(context) { it.copy(gyroHoloSheenEnabled = c) } }
                        )
                    }
                    Text("Уникальный вибро-отклик оценок (проверь на ощупь)", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(5, 4, 3, 2).forEach { g ->
                            FilterChip(
                                selected = false,
                                onClick = { ExpressiveHaptics.gradeImpact(view, g, hapticsOn) },
                                label = { Text("«$g»") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}
