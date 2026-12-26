package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.PrivacyMaskCategory
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.analytics.ClassRankNeighbor
import ru.mesh.expressive.feature.analytics.ClassRivalsReport
import ru.mesh.expressive.feature.analytics.ControlFormRadarReport
import ru.mesh.expressive.feature.analytics.ControlFormStat
import ru.mesh.expressive.feature.analytics.MeshDataIntelligenceEngine
import ru.mesh.expressive.feature.analytics.MomentumDirection
import ru.mesh.expressive.feature.analytics.MomentumReport
import ru.mesh.expressive.feature.analytics.PeriodComparisonReport
import ru.mesh.expressive.feature.analytics.SubjectMomentumItem
import ru.mesh.expressive.feature.analytics.SubjectPeriodComparison
import ru.mesh.expressive.feature.analytics.WeekdayRiskReport
import ru.mesh.expressive.feature.marks.CertificateForecast
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveHeroShape
import ru.mesh.expressive.ui.theme.ExpressiveSheetCardShape
import ru.mesh.expressive.ui.theme.ExpressiveSheetInnerShape
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.ScoreBlueContainerDark
import ru.mesh.expressive.ui.theme.ScoreBlueContainerLight
import ru.mesh.expressive.ui.theme.ScoreBlueDark
import ru.mesh.expressive.ui.theme.ScoreBlueLight
import ru.mesh.expressive.ui.theme.ScoreGreenContainerDark
import ru.mesh.expressive.ui.theme.ScoreGreenContainerLight
import ru.mesh.expressive.ui.theme.ScoreGreenDark
import ru.mesh.expressive.ui.theme.ScoreGreenLight
import ru.mesh.expressive.ui.theme.ScoreOrangeContainerDark
import ru.mesh.expressive.ui.theme.ScoreOrangeContainerLight
import ru.mesh.expressive.ui.theme.ScoreOrangeDark
import ru.mesh.expressive.ui.theme.ScoreOrangeLight
import ru.mesh.expressive.ui.theme.ScoreRedContainerDark
import ru.mesh.expressive.ui.theme.ScoreRedContainerLight
import ru.mesh.expressive.ui.theme.ScoreRedDark
import ru.mesh.expressive.ui.theme.ScoreRedLight
import ru.mesh.expressive.ui.theme.StarGold
import ru.mesh.expressive.ui.theme.StarGoldContainer
import ru.mesh.expressive.ui.theme.expressiveSheetSegmentShape
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class MeshIntelligenceTab(val label: String) {
    TRENDS_AND_FORMS("Тренды и формы"),
    PERIODS_AND_YEAR("Периоды и год"),
    CLASS_RADAR("Радар класса")
}

private data class IntelligencePalette(
    val greenFg: Color,
    val greenBg: Color,
    val blueFg: Color,
    val blueBg: Color,
    val orangeFg: Color,
    val orangeBg: Color,
    val redFg: Color,
    val redBg: Color
)

@Composable
private fun rememberIntelligencePalette(isAntiStress: Boolean): IntelligencePalette {
    val isDark = LocalIsDarkTheme.current
    val secondaryFg = MaterialTheme.colorScheme.onSecondaryContainer
    val secondaryBg = MaterialTheme.colorScheme.secondaryContainer
    return if (isAntiStress) {
        IntelligencePalette(
            greenFg = MaterialTheme.colorScheme.onPrimaryContainer,
            greenBg = MaterialTheme.colorScheme.primaryContainer,
            blueFg = secondaryFg,
            blueBg = secondaryBg,
            orangeFg = secondaryFg,
            orangeBg = secondaryBg,
            redFg = secondaryFg,
            redBg = secondaryBg
        )
    } else {
        IntelligencePalette(
            greenFg = if (isDark) ScoreGreenDark else ScoreGreenLight,
            greenBg = if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight,
            blueFg = if (isDark) ScoreBlueDark else ScoreBlueLight,
            blueBg = if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight,
            orangeFg = if (isDark) ScoreOrangeDark else ScoreOrangeLight,
            orangeBg = if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight,
            redFg = if (isDark) ScoreRedDark else ScoreRedLight,
            redBg = if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
        )
    }
}

/**
 * Material 3 Expressive аналитический центр на 100% реальных данных МЭШ.
 * Вкладки: «Тренды и формы», «Периоды и год», «Радар класса».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeshDataIntelligenceSheet(
    subjects: List<SubjectSummary>,
    academicClassRanks: List<AcademicClassRankItem> = emptyList(),
    roundingLimits: RoundingLimits = RoundingLimits(),
    showWeightedGpa: Boolean = true,
    isAntiStress: Boolean = false,
    initialTab: MeshIntelligenceTab = MeshIntelligenceTab.TRENDS_AND_FORMS,
    onSelectSubject: ((SubjectSummary) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var useLast30DaysForRanks by remember { mutableStateOf(false) }

    val gyroTilt by rememberGyroscopeTilt(enabled = true)
    val motion = rememberExpressiveMotion()
    val haptics = rememberExpressiveHaptics()
    val palette = rememberIntelligencePalette(isAntiStress)

    val report = remember(
        subjects,
        academicClassRanks,
        roundingLimits,
        showWeightedGpa,
        useLast30DaysForRanks
    ) {
        MeshDataIntelligenceEngine.buildFullReport(
            subjects = subjects,
            academicClassRanks = academicClassRanks,
            roundingLimits = roundingLimits,
            showWeighted = showWeightedGpa,
            useLast30DaysForRanks = useLast30DaysForRanks
        )
    }

    val subjectLookup = remember(subjects) {
        subjects.associateBy { it.subject.trim().lowercase(Locale("ru")) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 36.dp,
                height = 4.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Заголовок шита
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Insights,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Аналитика МЭШ",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val modeLabel = if (showWeightedGpa) "взвешенный балл" else "средний балл"
                    Text(
                        text = "${report.controlForms.totalAnalyzedMarks} оценок · ${subjects.size} предм. · $modeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(36.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Переключатель 3 вкладок (M3 Expressive Connected Button Group)
            M3ConnectedButtonGroup(
                items = MeshIntelligenceTab.entries,
                selectedItem = selectedTab,
                onItemSelected = { tab ->
                    haptics.tabSwitch()
                    selectedTab = tab
                },
                label = { it.label },
                icon = { tab ->
                    when (tab) {
                        MeshIntelligenceTab.TRENDS_AND_FORMS -> Icons.Rounded.AutoGraph
                        MeshIntelligenceTab.PERIODS_AND_YEAR -> Icons.Rounded.CalendarMonth
                        MeshIntelligenceTab.CLASS_RADAR -> Icons.Rounded.Leaderboard
                    }
                },
                showCheckmark = false,
                scrollable = true
            )

            // Содержимое выбранной вкладки с пружинным переходом
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val enter = slideInHorizontally(
                        animationSpec = motion.spatialDefault(),
                        initialOffsetX = { if (forward) it / 4 else -it / 4 }
                    ) + fadeIn(animationSpec = motion.effectsFast())
                    val exit = slideOutHorizontally(
                        animationSpec = motion.spatialDefault(),
                        targetOffsetX = { if (forward) -it / 4 else it / 4 }
                    ) + fadeOut(animationSpec = motion.effectsFast())
                    enter togetherWith exit
                },
                label = "mesh_intelligence_tab_content",
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
            ) { tab ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (tab) {
                        MeshIntelligenceTab.TRENDS_AND_FORMS -> {
                            TrendsAndFormsTab(
                                controlForms = report.controlForms,
                                momentum = report.momentum,
                                weekdayRisk = report.weekdayRisk,
                                showWeighted = showWeightedGpa,
                                gyroTilt = gyroTilt,
                                palette = palette,
                                onSubjectClick = onSelectSubject?.let { callback ->
                                    { subjectName ->
                                        subjectLookup[subjectName.trim().lowercase(Locale("ru"))]
                                            ?.let(callback)
                                    }
                                }
                            )
                        }
                        MeshIntelligenceTab.PERIODS_AND_YEAR -> {
                            PeriodsAndYearTab(
                                periodReport = report.periodComparison,
                                gyroTilt = gyroTilt,
                                palette = palette,
                                onSubjectClick = onSelectSubject?.let { callback ->
                                    { subjectName ->
                                        subjectLookup[subjectName.trim().lowercase(Locale("ru"))]
                                            ?.let(callback)
                                    }
                                }
                            )
                        }
                        MeshIntelligenceTab.CLASS_RADAR -> {
                            ClassRadarTab(
                                rivals = report.classRivals,
                                useLast30Days = useLast30DaysForRanks,
                                onToggle30Days = { next ->
                                    haptics.tabSwitch()
                                    useLast30DaysForRanks = next
                                },
                                gyroTilt = gyroTilt,
                                palette = palette
                            )
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// TAB 1: «Тренды и формы»
// =====================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrendsAndFormsTab(
    controlForms: ControlFormRadarReport,
    momentum: MomentumReport,
    weekdayRisk: WeekdayRiskReport,
    showWeighted: Boolean,
    gyroTilt: GyroTiltState,
    palette: IntelligencePalette,
    onSubjectClick: ((String) -> Unit)?
) {
    // 1. Hero-карточка радара форм контроля с 3D-гироскопом и волнистым прогрессом
    Surface(
        shape = ExpressiveHeroShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
        modifier = Modifier
            .fillMaxWidth()
            .auroraCascade(0)
            .gyroParallax3D(tilt = gyroTilt, intensity = 0.65f, withHoloSheen = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Радар форм контроля",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = controlForms.insightText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (controlForms.totalAnalyzedMarks > 0) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            OdometerNumberText(
                                text = fmtScore(controlForms.overallWeightedAverage),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = scoreColorFor(controlForms.overallWeightedAverage, palette),
                                modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
                            )
                            Text(
                                text = "общий балл",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (controlForms.totalAnalyzedMarks > 0) {
                val progress = ((controlForms.overallWeightedAverage - 2.0) / 3.0).toFloat().coerceIn(0f, 1f)
                ExpressiveWavyProgressBar(
                    progress = progress,
                    activeColor = scoreColorFor(controlForms.overallWeightedAverage, palette),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeWidth = 4.dp,
                    amplitude = 3.dp
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    controlForms.strongestForm?.let { best ->
                        val avg = if (showWeighted) best.weightedAverage else best.unweightedAverage
                        ExpressiveMetricPill(
                            icon = Icons.Rounded.Star,
                            text = "Сильнее: ${best.category.shortTitleRu} (${fmtScore(avg)})",
                            bgColor = palette.greenBg,
                            fgColor = palette.greenFg
                        )
                    }
                    controlForms.growthOpportunity?.let { weak ->
                        val avg = if (showWeighted) weak.weightedAverage else weak.unweightedAverage
                        ExpressiveMetricPill(
                            icon = Icons.Rounded.Bolt,
                            text = "Точка роста: ${weak.category.shortTitleRu} (${fmtScore(avg)})",
                            bgColor = palette.orangeBg,
                            fgColor = palette.orangeFg
                        )
                    }
                }
            }
        }
    }

    // 2. Список всех форм контроля
    if (controlForms.stats.isNotEmpty()) {
        IntelligenceSectionHeader(
            icon = Icons.Rounded.AutoAwesome,
            title = "Баланс по типам работ",
            subtitle = "Вес и средний балл по реальным формам МЭШ"
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .auroraCascade(1),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            controlForms.stats.forEachIndexed { index, stat ->
                ControlFormStatRow(
                    stat = stat,
                    showWeighted = showWeighted,
                    isStrongest = controlForms.strongestForm?.category == stat.category,
                    isOpportunity = controlForms.growthOpportunity?.category == stat.category,
                    shape = expressiveSheetSegmentShape(index, controlForms.stats.size),
                    palette = palette
                )
            }
        }
    } else {
        IntelligenceEmptyCard(
            icon = Icons.Rounded.AutoGraph,
            title = "Нет данных по формам контроля",
            subtitle = "Как только в дневнике появятся оценки, радар покажет сильные форматы и точки роста."
        )
    }

    // 3. Импульс и скорость (Subject Momentum & Velocity)
    IntelligenceSectionHeader(
        icon = Icons.AutoMirrored.Rounded.TrendingUp,
        title = "Импульс предметов",
        subtitle = momentum.headlineRu
    )

    if (momentum.allSubjects.isEmpty()) {
        IntelligenceEmptyCard(
            icon = Icons.AutoMirrored.Rounded.TrendingUp,
            title = "Мало оценок для расчёта импульса",
            subtitle = "Движок сравнивает последние 3 оценки с ранними — нужно минимум 4 оценки по предмету."
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .auroraCascade(2),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (momentum.risingStars.isNotEmpty()) {
                MomentumSubgroupHeader(
                    title = "Звёзды роста (≥ +0.20)",
                    badgeCount = momentum.risingStars.size,
                    bgColor = palette.greenBg,
                    fgColor = palette.greenFg
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    momentum.risingStars.forEachIndexed { index, item ->
                        SubjectMomentumCard(
                            item = item,
                            shape = expressiveSheetSegmentShape(index, momentum.risingStars.size),
                            palette = palette,
                            onClick = onSubjectClick?.let { cb -> { cb(item.subject) } }
                        )
                    }
                }
            }

            if (momentum.fallingAlerts.isNotEmpty()) {
                MomentumSubgroupHeader(
                    title = "Сигналы спада (≤ −0.20)",
                    badgeCount = momentum.fallingAlerts.size,
                    bgColor = palette.redBg,
                    fgColor = palette.redFg
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    momentum.fallingAlerts.forEachIndexed { index, item ->
                        SubjectMomentumCard(
                            item = item,
                            shape = expressiveSheetSegmentShape(index, momentum.fallingAlerts.size),
                            palette = palette,
                            onClick = onSubjectClick?.let { cb -> { cb(item.subject) } }
                        )
                    }
                }
            }

            if (momentum.stableSubjects.isNotEmpty()) {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Стабильный темп (${momentum.stableSubjects.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            momentum.stableSubjects.take(8).forEach { item ->
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.then(
                                        if (onSubjectClick != null) {
                                            Modifier.clickable { onSubjectClick(item.subject) }
                                        } else Modifier
                                    )
                                ) {
                                    Text(
                                        text = "${item.subject} (${fmtSignedDelta(item.delta)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 4. Профиль дней недели (ПН–СБ)
    IntelligenceSectionHeader(
        icon = Icons.Rounded.CalendarMonth,
        title = "Риск по дням недели",
        subtitle = weekdayRisk.insightText
    )

    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .auroraCascade(3)
    ) {
        if (weekdayRisk.activeDaysCount == 0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Нет датированных оценок за учебные дни ПН–СБ.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(138.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    weekdayRisk.days.forEach { day ->
                        val avg = if (showWeighted) day.weightedAverage else day.unweightedAverage
                        val barFraction = if (day.hasData) {
                            ((avg - 1.8) / 3.2).toFloat().coerceIn(0.18f, 1f)
                        } else {
                            0.08f
                        }
                        val barColor = when {
                            !day.hasData -> MaterialTheme.colorScheme.surfaceContainerHighest
                            day.isLuckiestDay -> palette.greenFg
                            day.isToughestDay -> palette.redFg
                            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Text(
                                text = if (day.hasData) fmtScore(avg) else "—",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (day.isLuckiestDay || day.isToughestDay) FontWeight.Bold else FontWeight.Medium,
                                color = if (day.hasData) barColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                maxLines = 1,
                                modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.68f)
                                        .fillMaxHeight(barFraction)
                                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                        .background(barColor)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = PillShape,
                                color = when {
                                    day.isLuckiestDay -> palette.greenBg
                                    day.isToughestDay -> palette.redBg
                                    else -> Color.Transparent
                                }
                            ) {
                                Text(
                                    text = day.shortNameRu,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        day.isLuckiestDay -> palette.greenFg
                                        day.isToughestDay -> palette.redFg
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = if (day.hasData) "${day.marksCount} оц." else "",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                maxLines = 1
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    weekdayRisk.luckiestDay?.let { lucky ->
                        val avg = if (showWeighted) lucky.weightedAverage else lucky.unweightedAverage
                        ExpressiveMetricPill(
                            icon = Icons.Rounded.CheckCircle,
                            text = "Удачный: ${lucky.fullNameRu} (${fmtScore(avg)})",
                            bgColor = palette.greenBg,
                            fgColor = palette.greenFg
                        )
                    }
                    weekdayRisk.toughestDay?.let { tough ->
                        val avg = if (showWeighted) tough.weightedAverage else tough.unweightedAverage
                        ExpressiveMetricPill(
                            icon = Icons.Rounded.WarningAmber,
                            text = "Сложный: ${tough.fullNameRu} (${fmtScore(avg)})",
                            bgColor = palette.redBg,
                            fgColor = palette.redFg
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlFormStatRow(
    stat: ControlFormStat,
    showWeighted: Boolean,
    isStrongest: Boolean,
    isOpportunity: Boolean,
    shape: RoundedCornerShape,
    palette: IntelligencePalette
) {
    val avg = if (showWeighted) stat.weightedAverage else stat.unweightedAverage
    val accent = when {
        isStrongest -> palette.greenFg
        isOpportunity -> palette.orangeFg
        else -> scoreColorFor(avg, palette)
    }
    val progress = ((avg - 2.0) / 3.0).toFloat().coerceIn(0f, 1f)

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stat.category.titleRu,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isStrongest) {
                        CompactTagPill(text = "Топ", bgColor = palette.greenBg, fgColor = palette.greenFg)
                    } else if (isOpportunity) {
                        CompactTagPill(text = "Рост", bgColor = palette.orangeBg, fgColor = palette.orangeFg)
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = fmtScore(avg),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = accent,
                    modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
                )
            }

            if (isStrongest || isOpportunity) {
                ExpressiveWavyProgressBar(
                    progress = progress,
                    activeColor = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeWidth = 3.5.dp,
                    amplitude = 2.5.dp,
                    wavelength = 22.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(PillShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .clip(PillShape)
                            .background(accent)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${stat.count} оц. · ср. вес ×${String.format(Locale.US, "%.1f", stat.avgWeight)} · «5»: ${stat.fivesCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                stat.topRiskSubject?.let { riskSubj ->
                    Text(
                        text = "Риск: $riskSubj",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = palette.orangeFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MomentumSubgroupHeader(
    title: String,
    badgeCount: Int,
    bgColor: Color,
    fgColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = fgColor
        )
        Surface(shape = PillShape, color = bgColor) {
            Text(
                text = "$badgeCount",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = fgColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun SubjectMomentumCard(
    item: SubjectMomentumItem,
    shape: RoundedCornerShape,
    palette: IntelligencePalette,
    onClick: (() -> Unit)?
) {
    val isRising = item.direction == MomentumDirection.RISING
    val fg = if (isRising) palette.greenFg else palette.redFg
    val bg = if (isRising) palette.greenBg else palette.redBg

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = bg,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isRising) {
                            Icons.AutoMirrored.Rounded.TrendingUp
                        } else {
                            Icons.AutoMirrored.Rounded.TrendingDown
                        },
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = item.subject,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Было ${fmtScore(item.earlierAverage)} → последние 3: ${fmtScore(item.recentAverage)} (${item.recentValues.joinToString(", ")})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
                )
            }

            if (item.trendSeries.size >= 2) {
                MomentumSparkline(
                    series = item.trendSeries,
                    lineColor = fg,
                    modifier = Modifier.size(width = 46.dp, height = 24.dp)
                )
            }

            Surface(shape = PillShape, color = bg) {
                Text(
                    text = fmtSignedDelta(item.delta),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = fg,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun MomentumSparkline(
    series: List<Double>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (series.size < 2) return@Canvas
        val minV = (series.minOrNull() ?: 2.0).coerceAtMost(4.5)
        val maxV = (series.maxOrNull() ?: 5.0).coerceAtLeast(minV + 0.35)
        val range = (maxV - minV).coerceAtLeast(0.1)
        val stepX = size.width / (series.size - 1).toFloat()

        val path = Path()
        series.forEachIndexed { idx, value ->
            val x = idx * stepX
            val norm = ((value - minV) / range).toFloat().coerceIn(0f, 1f)
            val y = size.height * (1f - norm * 0.8f - 0.1f)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val lastNorm = ((series.last() - minV) / range).toFloat().coerceIn(0f, 1f)
        drawCircle(
            color = lineColor,
            radius = 3.dp.toPx(),
            center = Offset(size.width, size.height * (1f - lastNorm * 0.8f - 0.1f))
        )
    }
}

// =====================================================================
// TAB 2: «Периоды и год»
// =====================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeriodsAndYearTab(
    periodReport: PeriodComparisonReport,
    gyroTilt: GyroTiltState,
    palette: IntelligencePalette,
    onSubjectClick: ((String) -> Unit)?
) {
    val cert: CertificateForecast? = periodReport.certificateForecast

    // 1. Hero-карточка прогноза аттестата с 3D-гироскопом
    Surface(
        shape = ExpressiveHeroShape,
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)),
        modifier = Modifier
            .fillMaxWidth()
            .auroraCascade(0)
            .gyroParallax3D(tilt = gyroTilt, intensity = 0.65f, withHoloSheen = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (cert != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WorkspacePremium,
                                contentDescription = null,
                                tint = StarGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Прогноз аттестата",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Text(
                            text = cert.medalLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Рассчитано по ${periodReport.totalSubjectsInForecast} предметам",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.88f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            OdometerNumberText(
                                text = fmtScore(cert.averageGrade),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = scoreColorFor(cert.averageGrade, palette),
                                modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
                            )
                            Text(
                                text = "ср. итог",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                val progress = ((cert.averageGrade - 2.0) / 3.0).toFloat().coerceIn(0f, 1f)
                ExpressiveWavyProgressBar(
                    progress = progress,
                    activeColor = scoreColorFor(cert.averageGrade, palette),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeWidth = 4.dp,
                    amplitude = 3.dp
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExpressiveMetricPill(
                        icon = Icons.Rounded.Star,
                        text = "«5» × ${cert.count5}",
                        bgColor = palette.greenBg,
                        fgColor = palette.greenFg
                    )
                    ExpressiveMetricPill(
                        icon = Icons.Rounded.School,
                        text = "«4» × ${cert.count4}",
                        bgColor = palette.blueBg,
                        fgColor = palette.blueFg
                    )
                    if (cert.count3 > 0) {
                        ExpressiveMetricPill(
                            icon = Icons.Rounded.WarningAmber,
                            text = "«3» × ${cert.count3}",
                            bgColor = palette.orangeBg,
                            fgColor = palette.orangeFg
                        )
                    }
                    if (cert.count2 > 0) {
                        ExpressiveMetricPill(
                            icon = Icons.Rounded.WarningAmber,
                            text = "«2» × ${cert.count2}",
                            bgColor = palette.redBg,
                            fgColor = palette.redFg
                        )
                    }
                }
            } else {
                Text(
                    text = "Прогноз аттестата появится после загрузки оценок за учебные периоды.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // 2. Сводка динамики между периодами
    if (periodReport.subjectComparisons.isNotEmpty()) {
        Surface(
            shape = ExpressiveSheetCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .auroraCascade(1)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Сдвиг к прошлому периоду",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    val deltaPositive = periodReport.overallPeriodDelta >= 0.0
                    Surface(
                        shape = PillShape,
                        color = if (deltaPositive) palette.greenBg else palette.redBg
                    ) {
                        Text(
                            text = fmtSignedDelta(periodReport.overallPeriodDelta),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (deltaPositive) palette.greenFg else palette.redFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExpressiveMetricPill(
                        icon = Icons.Rounded.ArrowUpward,
                        text = "Выросли: ${periodReport.improvedCount}",
                        bgColor = palette.greenBg,
                        fgColor = palette.greenFg
                    )
                    ExpressiveMetricPill(
                        icon = Icons.Rounded.ArrowDownward,
                        text = "Просели: ${periodReport.declinedCount}",
                        bgColor = if (periodReport.declinedCount > 0) palette.redBg else MaterialTheme.colorScheme.surfaceContainer,
                        fgColor = if (periodReport.declinedCount > 0) palette.redFg else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    periodReport.biggestGain?.let { gain ->
                        ExpressiveMetricPill(
                            icon = Icons.Rounded.AutoAwesome,
                            text = "Лидер роста: ${gain.subject} (${fmtSignedDelta(gain.periodDelta)})",
                            bgColor = MaterialTheme.colorScheme.primaryContainer,
                            fgColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // 3. Детальные карточки сравнения по предметам
        IntelligenceSectionHeader(
            icon = Icons.Rounded.CalendarMonth,
            title = "Сравнение периодов и план на год",
            subtitle = "Дельта между периодами и нужная оценка для годовой 5 / 4"
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .auroraCascade(2),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            periodReport.subjectComparisons.forEachIndexed { index, comparison ->
                SubjectPeriodComparisonCard(
                    comparison = comparison,
                    shape = expressiveSheetSegmentShape(index, periodReport.subjectComparisons.size),
                    palette = palette,
                    onClick = onSubjectClick?.let { cb -> { cb(comparison.subject) } }
                )
            }
        }
    } else {
        IntelligenceEmptyCard(
            icon = Icons.Rounded.CalendarMonth,
            title = "Пока доступен только один период",
            subtitle = "Сравнение периодов и расчёт нужной оценки для годовой появятся, когда в МЭШ загрузятся 2+ четверти, триместра или полугодия."
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubjectPeriodComparisonCard(
    comparison: SubjectPeriodComparison,
    shape: RoundedCornerShape,
    palette: IntelligencePalette,
    onClick: (() -> Unit)?
) {
    val deltaFg = when {
        comparison.periodDelta >= 0.05 -> palette.greenFg
        comparison.periodDelta <= -0.05 -> palette.redFg
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val deltaBg = when {
        comparison.periodDelta >= 0.05 -> palette.greenBg
        comparison.periodDelta <= -0.05 -> palette.redBg
        else -> MaterialTheme.colorScheme.surfaceContainer
    }

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = comparison.subject,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(shape = PillShape, color = deltaBg) {
                        Text(
                            text = fmtSignedDelta(comparison.periodDelta),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = deltaFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        shape = PillShape,
                        color = gradeBgColor(comparison.projectedYearlyGrade, palette)
                    ) {
                        Text(
                            text = "Год: ${comparison.projectedYearlyGrade}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = gradeFgColor(comparison.projectedYearlyGrade, palette),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Хронология периодов
            Text(
                text = comparison.periods.joinToString("  →  ") { p ->
                    val shortTitle = p.title.replace("четверть", "четв.").replace("триместр", "трим.").replace("полугодие", "полуг.")
                    "$shortTitle: ${fmtScore(p.average)}"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
            )

            // Цели на следующий / оставшиеся периоды
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (comparison.isYearCompleted) {
                    CompactTagPill(
                        text = "Год завершён · итог ${comparison.projectedYearlyGrade}",
                        bgColor = MaterialTheme.colorScheme.surfaceContainer,
                        fgColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val periodScopeText = if (comparison.remainingPeriods > 1) {
                        "в след. ${comparison.remainingPeriods} пер."
                    } else {
                        "в след. пер."
                    }
                    val req5 = comparison.requiredNextPeriodGradeFor5
                    if (req5 != null) {
                        CompactTagPill(
                            text = "На «5» ($periodScopeText): от «$req5»",
                            bgColor = palette.greenBg,
                            fgColor = palette.greenFg
                        )
                    } else {
                        CompactTagPill(
                            text = "Годовая «5» уже недостижима",
                            bgColor = MaterialTheme.colorScheme.surfaceContainer,
                            fgColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val req4 = comparison.requiredNextPeriodGradeFor4
                    if (req4 != null && (req5 == null || comparison.projectedYearlyGrade < 5)) {
                        CompactTagPill(
                            text = "На «4» ($periodScopeText): от «$req4»",
                            bgColor = palette.blueBg,
                            fgColor = palette.blueFg
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// TAB 3: «Радар класса»
// =====================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassRadarTab(
    rivals: ClassRivalsReport,
    useLast30Days: Boolean,
    onToggle30Days: (Boolean) -> Unit,
    gyroTilt: GyroTiltState,
    palette: IntelligencePalette
) {
    if (!rivals.hasUser) {
        IntelligenceEmptyCard(
            icon = Icons.Rounded.Groups,
            title = "Нет данных рейтинга класса",
            subtitle = rivals.insightText
        )
        return
    }

    if (rivals.has30DayData) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PeriodTogglePill(
                text = "Весь период",
                selected = !useLast30Days,
                onClick = { onToggle30Days(false) },
                modifier = Modifier.weight(1f)
            )
            PeriodTogglePill(
                text = "За 30 дней",
                selected = useLast30Days,
                onClick = { onToggle30Days(true) },
                modifier = Modifier.weight(1f)
            )
        }
    }

    // 1. Hero-карточка позиции в классе с 3D-гироскопом
    val leaderProgress = if (rivals.classLeaderAverage > 2.0) {
        ((rivals.userAverageMark - 2.0) / (rivals.classLeaderAverage - 2.0)).toFloat().coerceIn(0f, 1f)
    } else {
        1f
    }

    Surface(
        shape = ExpressiveHeroShape,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .auroraCascade(0)
            .gyroParallax3D(tilt = gyroTilt, intensity = 0.65f, withHoloSheen = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (rivals.isLeader) Icons.Rounded.EmojiEvents else Icons.Rounded.Leaderboard,
                            contentDescription = null,
                            tint = if (rivals.isLeader) StarGold else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Место #${rivals.userRankPlace} из ${rivals.totalStudents}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Text(
                        text = rivals.insightText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.88f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        OdometerNumberText(
                            text = fmtScore(rivals.userAverageMark),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = scoreColorFor(rivals.userAverageMark, palette),
                            modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
                        )
                        Text(
                            text = "ваш балл",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            ExpressiveWavyProgressBar(
                progress = leaderProgress,
                activeColor = if (rivals.isLeader) StarGold else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeWidth = 4.dp,
                amplitude = 3.dp
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExpressiveMetricPill(
                    icon = Icons.Rounded.AutoAwesome,
                    text = "Выше ${rivals.percentileBetterThan.roundToInt()}% класса",
                    bgColor = MaterialTheme.colorScheme.primaryContainer,
                    fgColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
                val vsClassPositive = rivals.deltaVsClassAverage >= 0.0
                ExpressiveMetricPill(
                    icon = if (vsClassPositive) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                    text = "К среднему (${fmtScore(rivals.classAverage)}): ${fmtSignedDelta(rivals.deltaVsClassAverage)}",
                    bgColor = if (vsClassPositive) palette.greenBg else palette.orangeBg,
                    fgColor = if (vsClassPositive) palette.greenFg else palette.orangeFg
                )
            }
        }
    }

    // 2. Карточка соперника выше (цель обгона) или лидерство
    val above = rivals.rivalAbove
    val gapAbove = rivals.gapToOvertake
    Surface(
        shape = ExpressiveSheetCardShape,
        color = if (rivals.isLeader) StarGoldContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (rivals.isLeader) BorderStroke(1.dp, StarGold.copy(alpha = 0.4f)) else null,
        modifier = Modifier
            .fillMaxWidth()
            .auroraCascade(1)
    ) {
        if (rivals.isLeader || above == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = StarGold.copy(alpha = 0.2f),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEvents,
                            contentDescription = null,
                            tint = StarGold,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Вы на 1-й строчке рейтинга",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Соперников выше нет — удерживайте отрыв!",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val closeness = (1.0 - (gapAbove ?: 0.0) / 0.50).toFloat().coerceIn(0.12f, 0.96f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = palette.orangeBg,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = null,
                                    tint = palette.orangeFg,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Цель обгона · #${above.rankPlace}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.orangeFg
                            )
                            Text(
                                text = above.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.NAME)
                            )
                        }
                    }

                    Surface(shape = PillShape, color = palette.orangeBg) {
                        Text(
                            text = "Разрыв ${fmtScore(gapAbove ?: 0.0)} б.",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = palette.orangeFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                ExpressiveWavyProgressBar(
                    progress = closeness,
                    activeColor = palette.orangeFg,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeWidth = 3.5.dp,
                    amplitude = 2.5.dp
                )

                val strictDelta = rivals.strictOvertakeDelta ?: 0.01
                Text(
                    text = "Балл соперника: ${fmtScore(above.averageMark)} · для чистого обгона нужно +${fmtScore(strictDelta)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
                )
            }
        }
    }

    // 3. Карточка соперника ниже (запас прочности)
    val below = rivals.rivalBelow
    val cushion = rivals.safetyCushion
    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .auroraCascade(2)
    ) {
        if (below == null || cushion == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Позади никого нет — отличная точка для рывка вверх!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val cushionStrong = cushion >= 0.12
            val fg = if (cushionStrong) palette.greenFg else palette.blueFg
            val bg = if (cushionStrong) palette.greenBg else palette.blueBg
            val cushionLabel = when {
                cushion >= 0.15 -> "Надёжный запас"
                cushion >= 0.06 -> "Рабочий отрыв"
                else -> "Почти вплотную"
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = bg,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = fg,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Запас прочности · #${below.rankPlace}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = fg
                            )
                            Text(
                                text = below.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.NAME)
                            )
                        }
                    }

                    Surface(shape = PillShape, color = bg) {
                        Text(
                            text = "+${fmtScore(cushion)} б.",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = fg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                Text(
                    text = "$cushionLabel · балл соперника ниже: ${fmtScore(below.averageMark)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
                )
            }
        }
    }

    // 4. Ближайшее окружение в рейтинге
    if (rivals.nearbyWindow.isNotEmpty()) {
        IntelligenceSectionHeader(
            icon = Icons.Rounded.Groups,
            title = "Соседи по таблице",
            subtitle = "Ближайшие строчки вокруг вашей позиции"
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .auroraCascade(3),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            rivals.nearbyWindow.forEachIndexed { index, neighbor ->
                NearbyRankRow(
                    neighbor = neighbor,
                    shape = expressiveSheetSegmentShape(index, rivals.nearbyWindow.size),
                    palette = palette
                )
            }
        }
    }
}

@Composable
private fun NearbyRankRow(
    neighbor: ClassRankNeighbor,
    shape: RoundedCornerShape,
    palette: IntelligencePalette
) {
    val containerColor = if (neighbor.isCurrentUser) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val nameModifier = if (neighbor.isCurrentUser) {
        Modifier
    } else {
        Modifier.privacyCategoryBlur(PrivacyMaskCategory.NAME)
    }

    Surface(
        shape = shape,
        color = containerColor,
        border = if (neighbor.isCurrentUser) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        } else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = PillShape,
                color = if (neighbor.isCurrentUser) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                modifier = Modifier.width(38.dp)
            ) {
                Text(
                    text = "#${neighbor.rankPlace}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (neighbor.isCurrentUser) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 3.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (neighbor.isCurrentUser) "${neighbor.displayName} (Вы)" else neighbor.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (neighbor.isCurrentUser) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = nameModifier
                )
                if (!neighbor.isCurrentUser) {
                    val relText = when {
                        neighbor.deltaFromUser > 0.005 -> "выше на +${fmtScore(neighbor.deltaFromUser)}"
                        neighbor.deltaFromUser < -0.005 -> "ниже на ${fmtScore(abs(neighbor.deltaFromUser))}"
                        else -> "равный балл"
                    }
                    Text(
                        text = relText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (neighbor.rankStatus.equals("up", ignoreCase = true)) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = null,
                    tint = palette.greenFg,
                    modifier = Modifier.size(16.dp)
                )
            } else if (neighbor.rankStatus.equals("down", ignoreCase = true)) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    tint = palette.redFg,
                    modifier = Modifier.size(16.dp)
                )
            }

            Text(
                text = fmtScore(neighbor.averageMark),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = scoreColorFor(neighbor.averageMark, palette),
                modifier = Modifier.privacyCategoryBlur(PrivacyMaskCategory.MARKS)
            )
        }
    }
}

// =====================================================================
// Общие Expressive-элементы
// =====================================================================

@Composable
private fun IntelligenceSectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = ExpressiveSheetInnerShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ExpressiveMetricPill(
    icon: ImageVector,
    text: String,
    bgColor: Color,
    fgColor: Color
) {
    Surface(shape = PillShape, color = bgColor) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactTagPill(
    text: String,
    bgColor: Color,
    fgColor: Color
) {
    Surface(shape = PillShape, color = bgColor) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun PeriodTogglePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = PillShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = modifier.height(36.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun IntelligenceEmptyCard(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun scoreColorFor(score: Double, palette: IntelligencePalette): Color = when {
    score >= 4.50 -> palette.greenFg
    score >= 3.50 -> palette.blueFg
    score >= 2.50 -> palette.orangeFg
    else -> palette.redFg
}

private fun gradeFgColor(grade: Int, palette: IntelligencePalette): Color = when {
    grade >= 5 -> palette.greenFg
    grade == 4 -> palette.blueFg
    grade == 3 -> palette.orangeFg
    else -> palette.redFg
}

private fun gradeBgColor(grade: Int, palette: IntelligencePalette): Color = when {
    grade >= 5 -> palette.greenBg
    grade == 4 -> palette.blueBg
    grade == 3 -> palette.orangeBg
    else -> palette.redBg
}

private fun fmtScore(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun fmtSignedDelta(delta: Double): String {
    val clean = if (abs(delta) < 0.005) 0.0 else delta
    val sign = if (clean >= 0.0) "+" else "−"
    return "$sign${String.format(Locale.US, "%.2f", abs(clean))}"
}
