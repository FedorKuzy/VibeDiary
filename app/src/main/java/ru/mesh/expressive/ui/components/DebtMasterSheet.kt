package ru.mesh.expressive.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveSheetCardShape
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
import ru.mesh.expressive.util.DebtFilterMode
import ru.mesh.expressive.util.DebtMasterHelper
import ru.mesh.expressive.util.DebtMasterSummary
import ru.mesh.expressive.util.SubjectRecoveryPlan
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DebtMasterSheet(
    summary: DebtMasterSummary,
    roundingLimits: RoundingLimits,
    periodTitle: String,
    isAntiStress: Boolean = false,
    initialFilter: DebtFilterMode = DebtFilterMode.ALL_PRIORITY,
    onOpenSubjectCalculator: (SubjectSummary) -> Unit,
    onOpenPointDetails: ((MarkItem) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    var selectedFilter by remember(initialFilter) { mutableStateOf(initialFilter) }

    val priorityPlans = remember(summary.plans) {
        DebtMasterHelper.filterPlans(summary.plans, DebtFilterMode.ALL_PRIORITY)
    }
    val burningPlans = remember(summary.plans) {
        DebtMasterHelper.filterPlans(summary.plans, DebtFilterMode.BURNING_POINTS)
    }
    val improvablePlans = remember(summary.plans) {
        DebtMasterHelper.filterPlans(summary.plans, DebtFilterMode.IMPROVABLE)
    }

    val displayedPlans = when (selectedFilter) {
        DebtFilterMode.ALL_PRIORITY -> priorityPlans
        DebtFilterMode.BURNING_POINTS -> burningPlans
        DebtFilterMode.IMPROVABLE -> improvablePlans
    }

    val hasUrgentDots = summary.expiredPointsTotal > 0 || summary.urgentPointsTotal > 0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 32.dp,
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
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val iconBg = when {
                    isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
                    hasUrgentDots -> if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
                val iconFg = when {
                    isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
                    hasUrgentDots -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
                    else -> MaterialTheme.colorScheme.onPrimaryContainer
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = iconBg,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = iconFg,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Мастер долгов и точек",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$periodTitle · пороги: 3 ≥ ${fmtScore(roundingLimits.three)} · 4 ≥ ${fmtScore(roundingLimits.four)} · 5 ≥ ${fmtScore(roundingLimits.five)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Summary Banner
            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val activePointsBg = when {
                        isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
                        summary.activePointsTotal > 0 -> if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                        else -> MaterialTheme.colorScheme.surfaceContainer
                    }
                    val activePointsFg = when {
                        isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
                        summary.activePointsTotal > 0 -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    SummaryMetricChip(
                        text = "Активных точек: ${summary.activePointsTotal}",
                        bgColor = activePointsBg,
                        fgColor = activePointsFg
                    )

                    if (summary.expiredPointsTotal > 0) {
                        SummaryMetricChip(
                            text = "Истекших: ${summary.expiredPointsTotal}",
                            bgColor = if (isAntiStress) MaterialTheme.colorScheme.secondaryContainer else if (isDark) ScoreRedContainerDark else ScoreRedContainerLight,
                            fgColor = if (isAntiStress) MaterialTheme.colorScheme.onSecondaryContainer else if (isDark) ScoreRedDark else ScoreRedLight
                        )
                    }

                    val lowMarksBg = when {
                        isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
                        summary.lowMarksTotal > 0 -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                        else -> MaterialTheme.colorScheme.surfaceContainer
                    }
                    val lowMarksFg = when {
                        isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
                        summary.lowMarksTotal > 0 -> if (isDark) ScoreRedDark else ScoreRedLight
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    SummaryMetricChip(
                        text = "Двоек/троек: ${summary.lowMarksTotal}",
                        bgColor = lowMarksBg,
                        fgColor = lowMarksFg
                    )

                    SummaryMetricChip(
                        text = "На грани следующего балла: ${summary.borderlineCount}",
                        bgColor = if (summary.borderlineCount > 0) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        fgColor = if (summary.borderlineCount > 0) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            // Filter Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val filterItems = listOf(
                    DebtFilterMode.ALL_PRIORITY to priorityPlans.size,
                    DebtFilterMode.BURNING_POINTS to burningPlans.size,
                    DebtFilterMode.IMPROVABLE to improvablePlans.size
                )
                items(filterItems, key = { it.first.name }) { (mode, count) ->
                    FilterChip(
                        selected = selectedFilter == mode,
                        onClick = { selectedFilter = mode },
                        label = {
                            Text(
                                text = if (count > 0) "${mode.title} · $count" else mode.title,
                                maxLines = 1
                            )
                        },
                        shape = PillShape
                    )
                }
            }

            // Recovery Cards List
            if (displayedPlans.isEmpty()) {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = if (isDark) ScoreGreenDark else ScoreGreenLight,
                            modifier = Modifier.size(28.dp)
                        )
                        Column {
                            Text(
                                text = when (selectedFilter) {
                                    DebtFilterMode.BURNING_POINTS -> "Активных или просроченных точек нет"
                                    DebtFilterMode.IMPROVABLE -> "Все доступные предметы уже на максимуме"
                                    DebtFilterMode.ALL_PRIORITY -> "Долгов и горящих точек нет"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "В выбранном периоде всё под контролем.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    displayedPlans.forEach { plan ->
                        SubjectRecoveryCard(
                            plan = plan,
                            isDark = isDark,
                            isAntiStress = isAntiStress,
                            onTapCard = {
                                onOpenSubjectCalculator(plan.subject)
                            },
                            onTapPointPill = plan.urgentPointMark?.let { pt ->
                                onOpenPointDetails?.let { openMark ->
                                    {
                                        val normalizedMark = if (pt.subject.isBlank()) {
                                            pt.copy(subject = plan.subjectName, subjectId = plan.subject.subjectId)
                                        } else pt
                                        openMark(normalizedMark)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricChip(
    text: String,
    bgColor: Color,
    fgColor: Color
) {
    Surface(
        shape = PillShape,
        color = bgColor
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fgColor
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubjectRecoveryCard(
    plan: SubjectRecoveryPlan,
    isDark: Boolean,
    isAntiStress: Boolean,
    onTapCard: () -> Unit,
    onTapPointPill: (() -> Unit)? = null
) {
    val borderStroke = when {
        isAntiStress -> null
        plan.expiredPointsCount > 0 -> BorderStroke(
            width = 1.dp,
            color = (if (isDark) ScoreRedDark else ScoreRedLight).copy(alpha = 0.45f)
        )
        plan.urgentPointsCount > 0 -> BorderStroke(
            width = 1.dp,
            color = (if (isDark) ScoreOrangeDark else ScoreOrangeLight).copy(alpha = 0.4f)
        )
        else -> null
    }

    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = borderStroke,
        modifier = Modifier
            .fillMaxWidth()
            .clip(ExpressiveSheetCardShape)
            .clickable(onClick = onTapCard)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                ) {
                    Text(
                        text = plan.subjectName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val avgSummary = when {
                        plan.currentAverage > 0.0 && plan.nextThreshold != null && plan.nextGradeTarget != null ->
                            "${fmtScore(plan.currentAverage)} → ${fmtScore(plan.nextThreshold)} (до «${plan.nextGradeTarget}»)"
                        plan.currentAverage > 0.0 ->
                            "Средний балл: ${fmtScore(plan.currentAverage)}"
                        else -> "Оценок для балла пока нет"
                    }
                    Text(
                        text = avgSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val (gradeBg, gradeFg) = resolveGradeColors(
                        grade = plan.predictedGrade,
                        isDark = isDark,
                        isAntiStress = isAntiStress
                    )
                    Surface(
                        shape = CircleShape,
                        color = gradeBg,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (plan.predictedGrade in 2..5) "${plan.predictedGrade}" else "•",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = gradeFg
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Открыть калькулятор",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Urgency, Recovery Action & Next Lesson Pills
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                plan.urgencyPillText?.let { urgency ->
                    val (pillBg, pillFg, pillIcon) = when {
                        isAntiStress -> Triple(
                            MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.colorScheme.onSecondaryContainer,
                            if (plan.hasAnyPoint) Icons.Rounded.Schedule else Icons.Rounded.TrendingUp
                        )
                        plan.expiredPointsCount > 0 -> Triple(
                            if (isDark) ScoreRedContainerDark else ScoreRedContainerLight,
                            if (isDark) ScoreRedDark else ScoreRedLight,
                            Icons.Rounded.WarningAmber
                        )
                        plan.hasAnyPoint -> Triple(
                            if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight,
                            if (isDark) ScoreOrangeDark else ScoreOrangeLight,
                            Icons.Rounded.Schedule
                        )
                        plan.isBorderline -> Triple(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer,
                            Icons.Rounded.TrendingUp
                        )
                        else -> Triple(
                            if (isDark) ScoreRedContainerDark else ScoreRedContainerLight,
                            if (isDark) ScoreRedDark else ScoreRedLight,
                            Icons.Rounded.WarningAmber
                        )
                    }
                    ActionInfoPill(
                        text = urgency,
                        icon = pillIcon,
                        bgColor = pillBg,
                        fgColor = pillFg,
                        onClick = if (plan.hasAnyPoint) onTapPointPill else null
                    )
                }

                plan.recoveryActionText?.let { recoveryText ->
                    ActionInfoPill(
                        text = recoveryText,
                        icon = Icons.Rounded.Calculate,
                        bgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        fgColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }

                if (plan.lowMarksCount > 0 && plan.urgencyPillText?.startsWith("Двоек/троек") != true) {
                    ActionInfoPill(
                        text = "Двоек/троек: ${plan.lowMarksCount}",
                        icon = null,
                        bgColor = if (isAntiStress) {
                            MaterialTheme.colorScheme.surfaceContainer
                        } else if (isDark) {
                            ScoreRedContainerDark.copy(alpha = 0.7f)
                        } else {
                            ScoreRedContainerLight.copy(alpha = 0.85f)
                        },
                        fgColor = if (isAntiStress) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else if (isDark) {
                            ScoreRedDark
                        } else {
                            ScoreRedLight
                        }
                    )
                }

                plan.nextLessonHint?.let { nextLesson ->
                    ActionInfoPill(
                        text = nextLesson,
                        icon = Icons.Rounded.Event,
                        bgColor = MaterialTheme.colorScheme.surfaceContainer,
                        fgColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionInfoPill(
    text: String,
    icon: ImageVector?,
    bgColor: Color,
    fgColor: Color,
    onClick: (() -> Unit)? = null
) {
    Surface(
        shape = PillShape,
        color = bgColor,
        modifier = if (onClick != null) {
            Modifier
                .clip(PillShape)
                .clickable(onClick = onClick)
        } else {
            Modifier
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fgColor
            )
        }
    }
}

@Composable
private fun resolveGradeColors(
    grade: Int,
    isDark: Boolean,
    isAntiStress: Boolean
): Pair<Color, Color> {
    if (isAntiStress || grade !in 2..5) {
        return MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    return when (grade) {
        5 -> (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to (if (isDark) ScoreGreenDark else ScoreGreenLight)
        4 -> (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to (if (isDark) ScoreBlueDark else ScoreBlueLight)
        3 -> (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
        else -> (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to (if (isDark) ScoreRedDark else ScoreRedLight)
    }
}

private fun fmtScore(value: Double): String = String.format(Locale.US, "%.2f", value)
