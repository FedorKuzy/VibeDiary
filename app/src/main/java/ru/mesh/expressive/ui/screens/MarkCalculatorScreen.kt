package ru.mesh.expressive.ui.screens

import ru.mesh.expressive.ui.components.ExpressiveIconButton

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Scale
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.ui.components.M3ConnectedButtonGroup
import ru.mesh.expressive.ui.components.MarksWhatIfCalculator
import ru.mesh.expressive.ui.components.OdometerNumberText
import ru.mesh.expressive.ui.components.SafeMarginCard
import ru.mesh.expressive.ui.components.WhatIfRankSimulation
import ru.mesh.expressive.ui.components.formatWeightSuperscript
import ru.mesh.expressive.ui.components.rememberM3PressMorphShape
import ru.mesh.expressive.ui.theme.ExpressiveBadgeShape
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.ExpressiveHeroShape
import ru.mesh.expressive.ui.theme.LocalIsDarkTheme
import ru.mesh.expressive.ui.theme.M3Cookie7Shape
import ru.mesh.expressive.ui.theme.MeshExpressiveTheme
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
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.MarkCalculatorEngine
import ru.mesh.expressive.util.MarkCombinationHint
import ru.mesh.expressive.util.SimulatedExistingMark
import ru.mesh.expressive.util.SimulationResult
import ru.mesh.expressive.util.VirtualMark
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun MarkCalculatorScreen(
    subject: SubjectSummary,
    viewModel: MeshMainViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val roundingLimits by viewModel.roundingLimits.collectAsState()
    val defaultWeighted by viewModel.showWeightedGpa.collectAsState()
    val gpaTargetScore by viewModel.gpaTargetScore.collectAsState()
    val isAntiStressMode by viewModel.isAntiStressMode.collectAsState()
    val subjectClassStatsMap by viewModel.subjectClassStatsMap.collectAsState()

    val liveClassRanks = subjectClassStatsMap[subject.subjectId].orEmpty()
    val classmateAverages = remember(subject.subjectId, liveClassRanks) {
        MarksWhatIfCalculator.resolveClassmateAverages(
            context = context,
            subjectId = subject.subjectId,
            liveClassRanks = liveClassRanks
        )
    }

    MarkCalculatorContent(
        subject = subject,
        roundingLimits = roundingLimits,
        initialWeighted = defaultWeighted,
        gpaTargetScore = gpaTargetScore,
        isAntiStressMode = isAntiStressMode,
        classmateAverages = classmateAverages,
        onBack = onBack,
        onUpdateManualLimits = { t3, t4, t5 -> viewModel.updateManualRoundingLimits(t3, t4, t5) },
        onResetLimitsToServer = { viewModel.resetRoundingLimitsToServer() }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MarkCalculatorContent(
    subject: SubjectSummary,
    roundingLimits: RoundingLimits,
    initialWeighted: Boolean = true,
    gpaTargetScore: Float = roundingLimits.five.toFloat(),
    isAntiStressMode: Boolean = false,
    classmateAverages: List<Double> = emptyList(),
    onBack: () -> Unit = {},
    onUpdateManualLimits: (Double, Double, Double) -> Unit = { _, _, _ -> },
    onResetLimitsToServer: () -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    val isDark = LocalIsDarkTheme.current

    var showWeighted by remember(subject.subjectId, initialWeighted) {
        mutableStateOf(initialWeighted)
    }
    var selectedWeight by remember { mutableDoubleStateOf(1.0) }
    var nextVirtualId by remember { mutableLongStateOf(1L) }

    var existingMarks by remember(subject) {
        mutableStateOf(MarkCalculatorEngine.buildInitialExistingMarks(subject))
    }
    var virtualMarks by remember(subject) {
        mutableStateOf<List<VirtualMark>>(emptyList())
    }
    var editingExistingMark by remember { mutableStateOf<SimulatedExistingMark?>(null) }
    var showLimitsDialog by remember { mutableStateOf(false) }

    val simResult = remember(subject, existingMarks, virtualMarks, showWeighted, roundingLimits) {
        MarkCalculatorEngine.calculate(
            subject = subject,
            existingMarks = existingMarks,
            virtualMarks = virtualMarks,
            showWeighted = showWeighted,
            limits = roundingLimits
        )
    }

    val rankPreview = remember(simResult.baseAverage, simResult.simAverage, classmateAverages) {
        val validPeers = classmateAverages.filter { it.isFinite() && it > 0.0 }
        if (validPeers.isNotEmpty() &&
            simResult.baseAverage.isFinite() && simResult.baseAverage > 0.0 &&
            simResult.simAverage.isFinite() && simResult.simAverage > 0.0
        ) {
            WhatIfRankSimulation(
                currentRank = MarksWhatIfCalculator.simulateRank(simResult.baseAverage, validPeers),
                simulatedRank = MarksWhatIfCalculator.simulateRank(simResult.simAverage, validPeers),
                totalStudents = validPeers.size + 1
            )
        } else {
            null
        }
    }

    val hasChanges = virtualMarks.isNotEmpty() || existingMarks.any { it.isModified }

    val resetAll = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        existingMarks = MarkCalculatorEngine.buildInitialExistingMarks(subject)
        virtualMarks = emptyList()
    }

    val cardBorder = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                navigationIcon = {
                    ExpressiveIconButton(tooltipText = "Назад", onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = subject.subject,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val thresholdsText = "${formatScore(roundingLimits.three)} / ${formatScore(roundingLimits.four)} / ${formatScore(roundingLimits.five)}"
                        val limitsLabel = when {
                            roundingLimits.isManualOverride -> "Свои пороги ($thresholdsText)"
                            roundingLimits.isFromServer -> "Школьные пороги МЭШ ($thresholdsText)"
                            else -> "Стандарт МЭШ ($thresholdsText)"
                        }
                        Text(
                            text = limitsLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (hasChanges) {
                        ExpressiveIconButton(tooltipText = "Сбросить песочницу", onClick = resetAll) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Сбросить песочницу",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    ExpressiveIconButton(tooltipText = "Пороги округления", onClick = { showLimitsDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Пороги округления"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Hero Score Card
            HeroSimulationCard(
                simResult = simResult,
                limits = roundingLimits,
                gpaTargetScore = gpaTargetScore,
                showWeighted = showWeighted,
                onToggleWeighted = { showWeighted = it },
                rankPreview = rankPreview,
                isAntiStressMode = isAntiStressMode,
                isDark = isDark
            )

            // 2. Quick Add Sandbox
            Surface(
                shape = ExpressiveCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Добавить оценки в песочницу",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        if (virtualMarks.isNotEmpty()) {
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = "+${virtualMarks.size} шт.",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    if (showWeighted) {
                        val weights = listOf(1.0, 2.0, 3.0, 4.0, 5.0)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            weights.forEach { w ->
                                ExpressiveWeightChip(
                                    weight = w,
                                    selected = selectedWeight == w,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedWeight = w
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        listOf(5, 4, 3, 2).forEach { value ->
                            ExpressiveGradeAddButton(
                                grade = value,
                                showWeighted = showWeighted,
                                selectedWeight = selectedWeight,
                                isDark = isDark,
                                isAntiStressMode = isAntiStressMode,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val w = if (showWeighted) selectedWeight else 1.0
                                    virtualMarks = virtualMarks + VirtualMark(
                                        id = nextVirtualId++,
                                        value = value,
                                        weight = w
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = virtualMarks.isNotEmpty(),
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                virtualMarks.forEach { vm ->
                                    val (bg, fg) = gradeColors(vm.value, isDark, isAntiStressMode)
                                    val chipInteraction = remember { MutableInteractionSource() }
                                    val (chipMorphShape, chipPress) = rememberM3PressMorphShape(
                                        interactionSource = chipInteraction,
                                        baseShape = PillShape,
                                        pressedCornerRadius = 10.dp
                                    )
                                    Surface(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            virtualMarks = virtualMarks.filterNot { it.id == vm.id }
                                        },
                                        interactionSource = chipInteraction,
                                        shape = chipMorphShape,
                                        color = bg,
                                        border = BorderStroke(0.75.dp, fg.copy(alpha = 0.25f)),
                                        modifier = Modifier.graphicsLayer {
                                            val s = 1f - 0.04f * chipPress.value.coerceIn(0f, 1.15f)
                                            scaleX = s
                                            scaleY = s
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = if (showWeighted && vm.weight > 1.0) {
                                                    "${vm.value}${formatWeightSuperscript(vm.weight)}"
                                                } else {
                                                    vm.value.toString()
                                                },
                                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.Bold,
                                                color = fg
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Удалить",
                                                tint = fg.copy(alpha = 0.78f),
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Weight Strategy Comparison Card
            WeightStrategyCard(
                simResult = simResult,
                existingMarks = existingMarks,
                showWeighted = showWeighted,
                limits = roundingLimits,
                isDark = isDark,
                isAntiStressMode = isAntiStressMode,
                cardBorder = cardBorder,
                onApplyAction = { action ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    when (action) {
                        is WeightStrategyAction.AddVirtualMarks -> {
                            if (action.weight > 1.0 && !showWeighted) {
                                showWeighted = true
                            }
                            val added = List(action.count) {
                                VirtualMark(
                                    id = nextVirtualId++,
                                    value = action.value,
                                    weight = action.weight
                                )
                            }
                            virtualMarks = virtualMarks + added
                        }
                        is WeightStrategyAction.ReplaceExistingMark -> {
                            existingMarks = existingMarks.map {
                                if (it.index == action.index) {
                                    it.copy(overrideValue = action.newValue, isExcluded = false)
                                } else {
                                    it
                                }
                            }
                        }
                    }
                }
            )

            // 3b. Safe-Margin Cushion Meter
            SafeMarginCard(
                subject = subject,
                roundingLimits = roundingLimits,
                showWeightedGpa = showWeighted,
                isAntiStressMode = isAntiStressMode
            )

            // 4. Outcomes Matrix & Safety Margin
            if (simResult.goalHints.isNotEmpty() || simResult.safetyMargin != null) {
                Surface(
                    shape = ExpressiveCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = cardBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Матрица исходов",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        simResult.goalHints.forEach { (grade, hints) ->
                            val threshold = roundingLimits.thresholdFor(grade)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "До «$grade» (от ${formatScore(threshold)}) — нажми для добавления:",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    hints.forEach { hint ->
                                        HintActionChip(
                                            hint = hint,
                                            isDark = isDark,
                                            isAntiStressMode = isAntiStressMode,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                val added = mutableListOf<VirtualMark>()
                                                repeat(hint.fivesCount) {
                                                    added.add(VirtualMark(id = nextVirtualId++, value = 5, weight = hint.weight))
                                                }
                                                repeat(hint.foursCount) {
                                                    added.add(VirtualMark(id = nextVirtualId++, value = 4, weight = hint.weight))
                                                }
                                                virtualMarks = virtualMarks + added
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        simResult.safetyMargin?.let { margin ->
                            if (simResult.goalHints.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            }
                            Surface(
                                shape = ExpressiveBadgeShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = cardBorder,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "Запас прочности для «${margin.currentGrade}» (от ${formatScore(margin.threshold)})",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.Bold
                                        )
                                        val twosText = if (margin.safeTwosX1 == Int.MAX_VALUE) "сколько угодно" else "${margin.safeTwosX1} шт."
                                        val threesText = if (margin.safeThreesX1 == Int.MAX_VALUE) "сколько угодно" else "${margin.safeThreesX1} шт."
                                        Text(
                                            text = "Можно получить с весом ×1: двоек — $twosText, троек — $threesText",
                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Interactive Existing Marks
            Surface(
                shape = ExpressiveCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Текущие оценки (${existingMarks.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold
                        )
                        if (simResult.activePointsCount > 0 || simResult.expiredPointsCount > 0) {
                            Text(
                                text = buildString {
                                    if (simResult.activePointsCount > 0) append("Точек: ${simResult.activePointsCount}")
                                    if (simResult.expiredPointsCount > 0) {
                                        if (isNotEmpty()) append(" • ")
                                        append("Сгорело: ${simResult.expiredPointsCount}")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    if (existingMarks.isEmpty()) {
                        Text(
                            text = "Список отдельных оценок пуст — расчёт идёт от среднего балла.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Нажмите на оценку или точку, чтобы закрыть, заменить или временно исключить её.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            existingMarks.forEach { item ->
                                ExistingSimMarkPlaque(
                                    item = item,
                                    showWeighted = showWeighted,
                                    isDark = isDark,
                                    isAntiStressMode = isAntiStressMode,
                                    onClick = { editingExistingMark = item }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingExistingMark?.let { target ->
        ExistingMarkEditDialog(
            item = target,
            isAntiStressMode = isAntiStressMode,
            onDismiss = { editingExistingMark = null },
            onSelectOverride = { newVal ->
                existingMarks = existingMarks.map {
                    if (it.index == target.index) it.copy(overrideValue = newVal, isExcluded = false) else it
                }
                editingExistingMark = null
            },
            onToggleExclude = {
                existingMarks = existingMarks.map {
                    if (it.index == target.index) it.copy(isExcluded = !it.isExcluded, overrideValue = null) else it
                }
                editingExistingMark = null
            },
            onRestore = {
                existingMarks = existingMarks.map {
                    if (it.index == target.index) it.copy(overrideValue = null, isExcluded = false) else it
                }
                editingExistingMark = null
            }
        )
    }

    if (showLimitsDialog) {
        RoundingLimitsDialog(
            currentLimits = roundingLimits,
            onDismiss = { showLimitsDialog = false },
            onSave = { t3, t4, t5 ->
                onUpdateManualLimits(t3, t4, t5)
                showLimitsDialog = false
            },
            onResetToServer = {
                onResetLimitsToServer()
                showLimitsDialog = false
            }
        )
    }
}

@Composable
private fun ExpressiveWeightChip(
    weight: Double,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val (morphShape, pressProgress) = rememberM3PressMorphShape(
        interactionSource = interactionSource,
        baseShape = PillShape,
        pressedCornerRadius = 10.dp
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 650f),
        label = "weightChipBg"
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 650f),
        label = "weightChipFg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
        },
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 650f),
        label = "weightChipBorder"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = morphShape,
        color = bgColor,
        border = BorderStroke(if (selected) 1.dp else 0.75.dp, borderColor),
        modifier = modifier
            .height(38.dp)
            .graphicsLayer {
                val p = pressProgress.value.coerceIn(0f, 1.15f)
                val s = 1f - 0.04f * p
                scaleX = s
                scaleY = s
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = "×${weight.toInt()}",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = fgColor
            )
        }
    }
}

@Composable
private fun ExpressiveGradeAddButton(
    grade: Int,
    showWeighted: Boolean,
    selectedWeight: Double,
    isDark: Boolean,
    isAntiStressMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = gradeColors(grade, isDark, isAntiStressMode)
    val interactionSource = remember { MutableInteractionSource() }
    val (morphShape, pressProgress) = rememberM3PressMorphShape(
        interactionSource = interactionSource,
        baseShape = RoundedCornerShape(18.dp),
        pressedCornerRadius = 11.dp
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = morphShape,
        color = bg,
        border = BorderStroke(0.75.dp, fg.copy(alpha = 0.22f)),
        modifier = modifier
            .height(58.dp)
            .graphicsLayer {
                val p = pressProgress.value.coerceIn(0f, 1.15f)
                val s = 1f - 0.045f * p
                scaleX = s
                scaleY = s
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = fg.copy(alpha = 0.78f),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (showWeighted && selectedWeight > 1.0) {
                    "$grade${formatWeightSuperscript(selectedWeight)}"
                } else {
                    grade.toString()
                },
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    fontFeatureSettings = "tnum"
                ),
                color = fg
            )
        }
    }
}

@Composable
private fun HeroSimulationCard(
    simResult: SimulationResult,
    limits: RoundingLimits,
    gpaTargetScore: Float,
    showWeighted: Boolean,
    onToggleWeighted: (Boolean) -> Unit,
    rankPreview: WhatIfRankSimulation?,
    isAntiStressMode: Boolean,
    isDark: Boolean
) {
    val animatedAvg by animateFloatAsState(
        targetValue = simResult.simAverage.toFloat(),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 420f),
        label = "simAvg"
    )
    val finalMark = simResult.simFinalMark
    val (gradeBg, gradeFg) = if (finalMark in 2..5) {
        gradeColors(finalMark, isDark, isAntiStressMode)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurface
    }
    val animGradeBg by animateColorAsState(
        targetValue = gradeBg,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
        label = "gradeBg"
    )
    val animGradeFg by animateColorAsState(
        targetValue = gradeFg,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
        label = "gradeFg"
    )

    val cookieShape = remember { M3Cookie7Shape(points = 8) }
    val heroGradient = Brush.verticalGradient(
        colors = listOf(
            Color.Transparent,
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        )
    )

    Surface(
        shape = ExpressiveHeroShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroGradient)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Прогноз среднего балла",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OdometerNumberText(
                            text = if (simResult.simAverage.isFinite() && simResult.simAverage > 0.0) formatScore(simResult.simAverage) else "—",
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontSize = 48.sp,
                                lineHeight = 52.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = (-1.5).sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val showDelta = abs(simResult.delta) >= 0.005
                        val isPositive = simResult.delta > 0
                        val targetDeltaColor = when {
                            isAntiStressMode -> MaterialTheme.colorScheme.onSecondaryContainer
                            isPositive -> if (isDark) ScoreGreenDark else ScoreGreenLight
                            else -> MaterialTheme.colorScheme.error
                        }
                        val targetDeltaBg = when {
                            isAntiStressMode -> MaterialTheme.colorScheme.secondaryContainer
                            isPositive -> targetDeltaColor.copy(alpha = 0.16f)
                            else -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                        }
                        val animDeltaColor by animateColorAsState(targetValue = targetDeltaColor, label = "deltaFg")
                        val animDeltaBg by animateColorAsState(targetValue = targetDeltaBg, label = "deltaBg")

                        AnimatedVisibility(
                            visible = showDelta,
                            enter = fadeIn() + scaleIn(initialScale = 0.85f),
                            exit = fadeOut() + scaleOut(targetScale = 0.85f),
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            Surface(
                                shape = PillShape,
                                color = animDeltaBg,
                                border = BorderStroke(0.75.dp, animDeltaColor.copy(alpha = 0.28f))
                            ) {
                                Text(
                                    text = if (isPositive) {
                                        "+${formatScore(simResult.delta)} ↑"
                                    } else {
                                        "${formatScore(simResult.delta)} ↓"
                                    },
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = animDeltaColor
                                )
                            }
                        }
                    }
                    if (simResult.baseAverage > 0.0) {
                        Text(
                            text = "База: ${formatScore(simResult.baseAverage)} (итог ${simResult.baseFinalMark})",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (simResult.simAverage > 0.0) {
                        val goalStatusText = when {
                            simResult.simAverage >= limits.five ->
                                "Цель «5» (от ${formatScore(limits.five)}) выполнена"
                            simResult.simAverage >= limits.four ->
                                "До «5» (от ${formatScore(limits.five)}): +${formatScore((limits.five - simResult.simAverage).coerceAtLeast(0.0))}"
                            simResult.simAverage >= limits.three ->
                                "До «4» (от ${formatScore(limits.four)}): +${formatScore((limits.four - simResult.simAverage).coerceAtLeast(0.0))}"
                            else ->
                                "До «3» (от ${formatScore(limits.three)}): +${formatScore((limits.three - simResult.simAverage).coerceAtLeast(0.0))}"
                        }
                        Text(
                            text = goalStatusText,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = if (simResult.simAverage >= limits.five && !isAntiStressMode) {
                                if (isDark) ScoreGreenDark else ScoreGreenLight
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                }

                // Signature scalloped M3Cookie7Shape projected final grade badge
                Surface(
                    shape = cookieShape,
                    color = animGradeBg,
                    modifier = Modifier.size(80.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        AnimatedContent(
                            targetState = finalMark,
                            transitionSpec = {
                                (fadeIn() + scaleIn(initialScale = 0.78f)) togetherWith
                                    (fadeOut() + scaleOut(targetScale = 0.78f))
                            },
                            label = "projectedFinalGrade"
                        ) { mark ->
                            Text(
                                text = if (mark in 2..5) mark.toString() else "—",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontSize = 30.sp,
                                    lineHeight = 32.sp,
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = animGradeFg
                            )
                        }
                        Text(
                            text = "итог",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = animGradeFg.copy(alpha = 0.82f)
                        )
                    }
                }
            }

            // Simulated Class Rank Preview (gracefully omitted if unavailable)
            AnimatedVisibility(
                visible = rankPreview != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                rankPreview?.let { rank ->
                    val rankDelta = rank.rankDelta
                    val rankAccent = when {
                        isAntiStressMode -> MaterialTheme.colorScheme.primary
                        rankDelta > 0 -> if (isDark) ScoreGreenDark else ScoreGreenLight
                        rankDelta < 0 -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                    val rankBg = when {
                        isAntiStressMode -> MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
                        rankDelta > 0 -> rankAccent.copy(alpha = 0.12f)
                        rankDelta < 0 -> rankAccent.copy(alpha = 0.10f)
                        else -> MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
                    }
                    Surface(
                        shape = ExpressiveBadgeShape,
                        color = rankBg,
                        border = BorderStroke(0.75.dp, rankAccent.copy(alpha = 0.26f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EmojiEvents,
                                    contentDescription = null,
                                    tint = rankAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                val rankText = if (rank.currentRank != rank.simulatedRank) {
                                    "Рейтинг в классе: #${rank.currentRank} → #${rank.simulatedRank}"
                                } else {
                                    "Рейтинг в классе: #${rank.currentRank}"
                                }
                                Text(
                                    text = rankText,
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (rankDelta != 0) {
                                Surface(
                                    shape = PillShape,
                                    color = rankAccent.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = if (rankDelta > 0) "+$rankDelta ↑" else "$rankDelta ↓",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = rankAccent
                                    )
                                }
                            } else {
                                Text(
                                    text = "из ${rank.totalStudents}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Threshold track 2.00 .. 5.00
            ThresholdProgressTrack(
                average = animatedAvg.toDouble(),
                limits = limits,
                gpaTargetScore = gpaTargetScore,
                barColor = animGradeFg,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                isDark = isDark
            )

            // Weighted vs Simple toggle
            M3ConnectedButtonGroup(
                items = listOf(true, false),
                selectedItem = showWeighted,
                onItemSelected = onToggleWeighted,
                label = { if (it) "Взвешенный" else "Без весов" },
                showCheckmark = true,
                scrollable = false
            )
        }
    }
}

@Composable
private fun ThresholdProgressTrack(
    average: Double,
    limits: RoundingLimits,
    gpaTargetScore: Float,
    barColor: Color,
    trackColor: Color,
    isDark: Boolean
) {
    val targetColor = MaterialTheme.colorScheme.tertiary
    val markerColor = if (isDark) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
        ) {
            val h = 8.dp.toPx()
            val y = (size.height - h) / 2f
            val r = CornerRadius(h / 2f, h / 2f)

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, y),
                size = Size(size.width, h),
                cornerRadius = r
            )

            val norm = ((average - 2.0) / 3.0).coerceIn(0.0, 1.0).toFloat()
            if (norm > 0f) {
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(0f, y),
                    size = Size(size.width * norm, h),
                    cornerRadius = r
                )
            }

            listOf(limits.three, limits.four, limits.five).forEach { t ->
                val tx = (((t - 2.0) / 3.0).coerceIn(0.0, 1.0).toFloat()) * size.width
                drawLine(
                    color = markerColor,
                    start = Offset(tx, 0f),
                    end = Offset(tx, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }

            if (abs(gpaTargetScore.toDouble() - limits.five) >= 0.005) {
                val gx = (((gpaTargetScore.toDouble() - 2.0) / 3.0).coerceIn(0.0, 1.0).toFloat()) * size.width
                drawLine(
                    color = targetColor,
                    start = Offset(gx, 0f),
                    end = Offset(gx, size.height),
                    strokeWidth = 2.5.dp.toPx()
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("2.0", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("3: ${formatScore(limits.three)}", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("4: ${formatScore(limits.four)}", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("5: ${formatScore(limits.five)}", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            Text("5.0", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private sealed interface WeightStrategyAction {
    data class AddVirtualMarks(val value: Int, val count: Int, val weight: Double) : WeightStrategyAction
    data class ReplaceExistingMark(val index: Int, val newValue: Int) : WeightStrategyAction
}

private data class WeightStrategyOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val resultingAverage: Double,
    val isBest: Boolean,
    val reachesGoal: Boolean,
    val action: WeightStrategyAction
)

private fun exactMarksNeeded(
    sum: Double,
    weight: Double,
    markValue: Int,
    markWeight: Double,
    threshold: Double
): Int? {
    if (weight <= 0.0 || markValue <= threshold + 1e-9) return null
    val raw = (threshold * weight - sum) / (markWeight * (markValue - threshold))
    if (raw <= 1e-9) return 0
    var count = ceil(raw - 1e-9).toInt().coerceAtLeast(1)
    while (count <= 40 && (sum + markValue * markWeight * count) / (weight + markWeight * count) < threshold - 1e-9) {
        count++
    }
    return count.takeIf { it in 1..40 }
}

private fun buildWeightStrategies(
    simResult: SimulationResult,
    existingMarks: List<SimulatedExistingMark>,
    showWeighted: Boolean,
    limits: RoundingLimits,
    targetGrade: Int
): List<WeightStrategyOption> {
    val sum = simResult.weightedSum
    val weight = simResult.totalWeight
    if (weight <= 0.0) return emptyList()
    val threshold = limits.thresholdFor(targetGrade)
    if (simResult.simAverage >= threshold - 1e-6) return emptyList()

    val options = mutableListOf<WeightStrategyOption>()

    val nX1 = exactMarksNeeded(sum, weight, markValue = 5, markWeight = 1.0, threshold = threshold)
    if (nX1 != null) {
        val avg = (sum + 5.0 * nX1) / (weight + nX1)
        options += WeightStrategyOption(
            id = "x1_$targetGrade",
            title = "Обычные «5» (вес 1): $nX1 шт.",
            subtitle = "Итоговый балл станет ${formatScore(avg)}",
            resultingAverage = avg,
            isBest = false,
            reachesGoal = true,
            action = WeightStrategyAction.AddVirtualMarks(value = 5, count = nX1, weight = 1.0)
        )
    }

    val nX2 = exactMarksNeeded(sum, weight, markValue = 5, markWeight = 2.0, threshold = threshold)
    if (nX2 != null) {
        val avg = (sum + 5.0 * 2.0 * nX2) / (weight + 2.0 * nX2)
        val extraHint = if (showWeighted) {
            "В 2 раза меньше оценок · станет ${formatScore(avg)}"
        } else {
            "Включит учёт весов · станет ${formatScore(avg)}"
        }
        options += WeightStrategyOption(
            id = "x2_$targetGrade",
            title = "Важные работы «5» (вес 2): $nX2 шт.",
            subtitle = extraHint,
            resultingAverage = avg,
            isBest = false,
            reachesGoal = true,
            action = WeightStrategyAction.AddVirtualMarks(value = 5, count = nX2, weight = 2.0)
        )
    }

    if (showWeighted) {
        val nX3 = exactMarksNeeded(sum, weight, markValue = 5, markWeight = 3.0, threshold = threshold)
        if (nX3 != null && (nX2 == null || nX3 < nX2)) {
            val avg = (sum + 5.0 * 3.0 * nX3) / (weight + 3.0 * nX3)
            options += WeightStrategyOption(
                id = "x3_$targetGrade",
                title = "Контрольные «5» (вес 3): $nX3 шт.",
                subtitle = "Высокий вес · станет ${formatScore(avg)}",
                resultingAverage = avg,
                isBest = false,
                reachesGoal = true,
                action = WeightStrategyAction.AddVirtualMarks(value = 5, count = nX3, weight = 3.0)
            )
        }
    }

    val bestLowFix = existingMarks
        .filter { it.isIncludedInCalc && it.effectiveSimValue in 2..3 }
        .maxByOrNull { item ->
            val w = if (showWeighted) item.original.weight.coerceAtLeast(0.1) else 1.0
            (5.0 - item.effectiveSimValue) * w / weight
        }
    if (bestLowFix != null) {
        val w = if (showWeighted) bestLowFix.original.weight.coerceAtLeast(0.1) else 1.0
        val oldVal = bestLowFix.effectiveSimValue
        val newSum = sum + (5.0 - oldVal) * w
        val newAvg = newSum / weight
        val reaches = newAvg >= threshold - 1e-6
        val weightTag = if (showWeighted && w > 1.0) " (вес x${w.toInt()})" else ""
        val remaining = if (!reaches) exactMarksNeeded(newSum, weight, 5, 1.0, threshold) else 0
        val sub = when {
            reaches -> "Цель «$targetGrade» (от ${formatScore(threshold)}) сразу выполнена!"
            remaining != null && remaining > 0 -> "После исправления останется ещё ${remaining}× «5» (вес 1)"
            else -> "Прирост +${formatScore(newAvg - simResult.simAverage)} без новых оценок"
        }
        options += WeightStrategyOption(
            id = "fix_${bestLowFix.index}",
            title = "Исправить одну «$oldVal»$weightTag на «5» → сразу ${formatScore(newAvg)}!",
            subtitle = sub,
            resultingAverage = newAvg,
            isBest = reaches,
            reachesGoal = reaches,
            action = WeightStrategyAction.ReplaceExistingMark(index = bestLowFix.index, newValue = 5)
        )
    } else {
        val activePoint = existingMarks.firstOrNull {
            it.isPointLike && !it.isExcluded && it.overrideValue == null && !it.original.isPointExpired
        }
        if (activePoint != null) {
            val w = if (showWeighted) activePoint.original.weight.coerceAtLeast(0.1) else 1.0
            val newSum = sum + 5.0 * w
            val newWeight = weight + w
            val newAvg = newSum / newWeight
            val reaches = newAvg >= threshold - 1e-6
            val weightTag = if (showWeighted && w > 1.0) " (вес x${w.toInt()})" else ""
            val remaining = if (!reaches) exactMarksNeeded(newSum, newWeight, 5, 1.0, threshold) else 0
            val sub = when {
                reaches -> "Точка закрывается и сразу даёт «$targetGrade»!"
                remaining != null && remaining > 0 -> "После закрытия точки останется ${remaining}× «5» (вес 1)"
                else -> "Прирост +${formatScore(newAvg - simResult.simAverage)}"
            }
            options += WeightStrategyOption(
                id = "point_${activePoint.index}",
                title = "Закрыть точку$weightTag на «5» → сразу ${formatScore(newAvg)}!",
                subtitle = sub,
                resultingAverage = newAvg,
                isBest = reaches,
                reachesGoal = reaches,
                action = WeightStrategyAction.ReplaceExistingMark(index = activePoint.index, newValue = 5)
            )
        }
    }

    if (options.none { it.isBest }) {
        val bestIdx = options.indexOfFirst { it.id.startsWith("x2_") }
            .takeIf { it >= 0 }
            ?: options.indexOfFirst { it.reachesGoal }
                .takeIf { it >= 0 }
            ?: 0
        if (bestIdx in options.indices) {
            options[bestIdx] = options[bestIdx].copy(isBest = true)
        }
    }

    return options
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeightStrategyCard(
    simResult: SimulationResult,
    existingMarks: List<SimulatedExistingMark>,
    showWeighted: Boolean,
    limits: RoundingLimits,
    isDark: Boolean,
    isAntiStressMode: Boolean,
    cardBorder: BorderStroke,
    onApplyAction: (WeightStrategyAction) -> Unit
) {
    val availableTargets = remember(simResult.simAverage, limits) {
        buildList {
            if (simResult.simAverage < limits.three) add(3)
            if (simResult.simAverage < limits.four) add(4)
            add(5)
        }
    }
    var selectedTarget by remember(simResult.simFinalMark, limits) {
        mutableIntStateOf(
            when {
                simResult.simAverage < limits.four -> 4
                else -> 5
            }
        )
    }
    val effectiveTarget = if (selectedTarget in availableTargets) {
        selectedTarget
    } else {
        availableTargets.lastOrNull() ?: 5
    }

    val targetThreshold = limits.thresholdFor(effectiveTarget)
    val strategies = remember(simResult, existingMarks, showWeighted, limits, effectiveTarget) {
        buildWeightStrategies(
            simResult = simResult,
            existingMarks = existingMarks,
            showWeighted = showWeighted,
            limits = limits,
            targetGrade = effectiveTarget
        )
    }

    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = cardBorder,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Scale,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Стратегия весов",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Что выгоднее получить до «$effectiveTarget» (от ${formatScore(targetThreshold)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (availableTargets.size > 1) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableTargets.forEach { grade ->
                        FilterChip(
                            selected = effectiveTarget == grade,
                            onClick = { selectedTarget = grade },
                            label = {
                                Text(
                                    text = "Цель «$grade» (от ${formatScore(limits.thresholdFor(grade))})",
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            shape = PillShape
                        )
                    }
                }
            }

            if (simResult.totalWeight <= 0.0) {
                Text(
                    text = "Добавьте или выберите оценки, чтобы сравнить стратегии по весам.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (simResult.simAverage >= targetThreshold - 1e-6) {
                val achievedBg = when {
                    isAntiStressMode -> MaterialTheme.colorScheme.secondaryContainer
                    isDark -> ScoreGreenContainerDark.copy(alpha = 0.72f)
                    else -> ScoreGreenContainerLight
                }
                val achievedFg = when {
                    isAntiStressMode -> MaterialTheme.colorScheme.onSecondaryContainer
                    isDark -> ScoreGreenDark
                    else -> ScoreGreenLight
                }
                Surface(
                    shape = ExpressiveBadgeShape,
                    color = achievedBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = achievedFg
                        )
                        Text(
                            text = "Порог «$effectiveTarget» (${formatScore(targetThreshold)}) уже достигнут! Текущий прогноз: ${formatScore(simResult.simAverage)}.",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Medium,
                            color = achievedFg
                        )
                    }
                }
            } else if (strategies.isEmpty()) {
                Text(
                    text = "Для порога ${formatScore(targetThreshold)} требуется слишком много оценок — попробуйте снизить цель или исправить текущие оценки.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                strategies.forEach { opt ->
                    val cardBg = if (opt.isBest) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cardBg,
                        border = if (opt.isBest) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        } else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = opt.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = opt.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (opt.isBest) {
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.primary
                                    ) {
                                        Text(
                                            text = "Выгодно",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            FilledTonalButton(
                                onClick = { onApplyAction(opt.action) },
                                shape = PillShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Применить в калькулятор",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HintActionChip(
    hint: MarkCombinationHint,
    isDark: Boolean,
    isAntiStressMode: Boolean,
    onClick: () -> Unit
) {
    val label = buildString {
        if (hint.fivesCount > 0) append("${hint.fivesCount}× [5]")
        if (hint.foursCount > 0) {
            if (isNotEmpty()) append(" + ")
            append("${hint.foursCount}× [4]")
        }
        if (hint.weight > 1.0) append(" ×${hint.weight.toInt()}")
        append(" → ${formatScore(hint.resultingAverage)}")
    }
    val (bg, fg) = gradeColors(hint.targetGrade, isDark, isAntiStressMode)
    val interactionSource = remember { MutableInteractionSource() }
    val (morphShape, pressProgress) = rememberM3PressMorphShape(
        interactionSource = interactionSource,
        baseShape = ExpressiveBadgeShape,
        pressedCornerRadius = 9.dp
    )
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = morphShape,
        color = bg.copy(alpha = 0.9f),
        border = BorderStroke(0.75.dp, fg.copy(alpha = 0.22f)),
        modifier = Modifier.graphicsLayer {
            val s = 1f - 0.035f * pressProgress.value.coerceIn(0f, 1.15f)
            scaleX = s
            scaleY = s
        }
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = fg
        )
    }
}

@Composable
private fun ExistingSimMarkPlaque(
    item: SimulatedExistingMark,
    showWeighted: Boolean,
    isDark: Boolean,
    isAntiStressMode: Boolean,
    onClick: () -> Unit
) {
    val displayText = when {
        item.isExcluded -> item.original.rawValue.ifBlank { item.original.effectiveValue.toString() }
        item.overrideValue != null -> "${item.overrideValue}"
        item.isPointLike && item.original.isPointExpired -> "2"
        item.isPointLike -> "•"
        else -> item.original.rawValue.ifBlank { item.original.value.toString() }
    }

    val (bg, fg) = when {
        item.isExcluded -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
        item.overrideValue != null -> gradeColors(item.overrideValue, isDark, isAntiStressMode)
        item.isPointLike && item.original.isPointExpired -> gradeColors(2, isDark, isAntiStressMode)
        item.isPointLike -> {
            if (isAntiStressMode) {
                MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                val amberBg = if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                val amberFg = if (isDark) ScoreOrangeDark else ScoreOrangeLight
                amberBg to amberFg
            }
        }
        item.original.value in 2..5 -> gradeColors(item.original.value, isDark, isAntiStressMode)
        else -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurface
    }

    val border = when {
        item.overrideValue != null -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        item.isPointLike && !item.isExcluded -> BorderStroke(1.dp, fg.copy(alpha = 0.5f))
        else -> BorderStroke(0.75.dp, fg.copy(alpha = 0.16f))
    }

    val interactionSource = remember { MutableInteractionSource() }
    val (morphShape, pressProgress) = rememberM3PressMorphShape(
        interactionSource = interactionSource,
        baseShape = ExpressiveBadgeShape,
        pressedCornerRadius = 9.dp
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = morphShape,
        color = bg,
        border = border,
        modifier = Modifier
            .size(width = 48.dp, height = 44.dp)
            .alpha(if (item.isExcluded) 0.42f else 1f)
            .graphicsLayer {
                val s = 1f - 0.05f * pressProgress.value.coerceIn(0f, 1.15f)
                scaleX = s
                scaleY = s
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = if (showWeighted && item.original.weight > 1.0) {
                    "$displayText${formatWeightSuperscript(item.original.weight)}"
                } else {
                    displayText
                },
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = fg,
                textDecoration = if (item.isExcluded) TextDecoration.LineThrough else null
            )
            if (item.overrideValue != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        }
    }
}

@Composable
private fun ExistingMarkEditDialog(
    item: SimulatedExistingMark,
    isAntiStressMode: Boolean,
    onDismiss: () -> Unit,
    onSelectOverride: (Int) -> Unit,
    onToggleExclude: () -> Unit,
    onRestore: () -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val title = when {
        item.isPointLike && item.original.isPointExpired -> "Просроченная точка (вес ×${item.original.weight.toInt()})"
        item.isPointLike -> "Активная точка (вес ×${item.original.weight.toInt()})"
        else -> "Оценка «${item.original.rawValue}» (вес ×${item.original.weight.toInt()})"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (item.isPointLike) "Закрыть точку в симуляции как:" else "Временно заменить в симуляции на:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(5, 4, 3, 2).forEach { v ->
                        val (bg, fg) = gradeColors(v, isDark, isAntiStressMode)
                        val btnInteraction = remember { MutableInteractionSource() }
                        val (morphShape, pressProgress) = rememberM3PressMorphShape(
                            interactionSource = btnInteraction,
                            baseShape = ExpressiveBadgeShape,
                            pressedCornerRadius = 9.dp
                        )
                        Surface(
                            onClick = { onSelectOverride(v) },
                            interactionSource = btnInteraction,
                            shape = morphShape,
                            color = bg,
                            border = BorderStroke(0.75.dp, fg.copy(alpha = 0.22f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .graphicsLayer {
                                    val s = 1f - 0.045f * pressProgress.value.coerceIn(0f, 1.15f)
                                    scaleX = s
                                    scaleY = s
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = v.toString(),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Black,
                                        fontSize = 18.sp,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = fg
                                )
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onToggleExclude,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (item.isExcluded) "Вернуть в расчёт" else "Исключить из расчёта")
                }
                if (item.isModified) {
                    TextButton(
                        onClick = onRestore,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сбросить к исходной")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    )
}

@Composable
private fun RoundingLimitsDialog(
    currentLimits: RoundingLimits,
    onDismiss: () -> Unit,
    onSave: (Double, Double, Double) -> Unit,
    onResetToServer: () -> Unit
) {
    var l3 by remember { mutableFloatStateOf(currentLimits.three.toFloat()) }
    var l4 by remember { mutableFloatStateOf(currentLimits.four.toFloat()) }
    var l5 by remember { mutableFloatStateOf(currentLimits.five.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Пороги округления", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        Triple(2.51f, 3.51f, 4.51f) to "x.51",
                        Triple(2.60f, 3.60f, 4.60f) to "x.60",
                        Triple(2.50f, 3.50f, 4.50f) to "x.50"
                    ).forEach { (preset, label) ->
                        val selected = abs(l3 - preset.first) < 0.005f &&
                            abs(l4 - preset.second) < 0.005f &&
                            abs(l5 - preset.third) < 0.005f
                        FilterChip(
                            selected = selected,
                            onClick = {
                                l3 = preset.first
                                l4 = preset.second
                                l5 = preset.third
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            shape = PillShape,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                LimitSliderRow("Оценка «3» от", l3, 2.30f..2.90f) { l3 = it }
                LimitSliderRow("Оценка «4» от", l4, 3.30f..3.90f) { l4 = it }
                LimitSliderRow("Оценка «5» от", l5, 4.30f..4.90f) { l5 = it }
                if (currentLimits.isManualOverride) {
                    TextButton(onClick = onResetToServer, modifier = Modifier.fillMaxWidth()) {
                        Text("Сбросить к школьным порогам")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
        confirmButton = {
            Button(
                onClick = { onSave(l3.toDouble(), l4.toDouble(), l5.toDouble()) },
                shape = PillShape
            ) {
                Text("Применить")
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    )
}

@Composable
private fun LimitSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    var isEditing by remember { mutableStateOf(false) }
    var textInput by remember(value) { mutableStateOf(formatScore(value.toDouble())) }

    val commitInput = {
        val parsed = textInput.replace(',', '.').trim().toFloatOrNull()
        if (parsed != null) {
            val clamped = parsed.coerceIn(range.start, range.endInclusive)
            val rounded = kotlin.math.round(clamped * 100f) / 100f
            onChange(rounded)
        }
        isEditing = false
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (isEditing) {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { input ->
                        if (input.length <= 5 && input.all { it.isDigit() || it == '.' || it == ',' }) {
                            textInput = input
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    ),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onDone = { commitInput() }
                    ),
                    modifier = Modifier.width(84.dp)
                )
            } else {
                Text(
                    text = formatScore(value.toDouble()),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            textInput = formatScore(value.toDouble())
                            isEditing = true
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        Slider(
            value = value,
            onValueChange = { onChange((it * 100f).roundToInt() / 100f) },
            valueRange = range
        )
    }
}

@Composable
private fun gradeColors(
    value: Int,
    isDark: Boolean,
    isAntiStressMode: Boolean = false
): Pair<Color, Color> {
    if (isAntiStressMode) {
        return when (value) {
            5, 4 -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurface
        }
    }
    return when (value) {
        5 -> if (isDark) ScoreGreenContainerDark to ScoreGreenDark else ScoreGreenContainerLight to ScoreGreenLight
        4 -> if (isDark) ScoreBlueContainerDark to ScoreBlueDark else ScoreBlueContainerLight to ScoreBlueLight
        3 -> if (isDark) ScoreOrangeContainerDark to ScoreOrangeDark else ScoreOrangeContainerLight to ScoreOrangeLight
        else -> if (isDark) ScoreRedContainerDark to ScoreRedDark else ScoreRedContainerLight to ScoreRedLight
    }
}

private fun formatScore(value: Double): String = String.format(Locale.US, "%.2f", value)

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun MarkCalculatorPreviewLight() {
    MeshExpressiveTheme(darkTheme = false, dynamicColor = false) {
        MarkCalculatorContent(
            subject = SubjectSummary(
                subject = "Алгебра",
                averageMark = 4.25,
                marks = listOf(
                    MarkItem(id = "1", value = 5, rawValue = "5", weight = 1.0),
                    MarkItem(id = "2", value = 4, rawValue = "4", weight = 2.0),
                    MarkItem(id = "3", value = 0, rawValue = ".", isPoint = true, pointDate = "2099-01-01", weight = 2.0),
                    MarkItem(id = "4", value = 4, rawValue = "4", weight = 1.0)
                )
            ),
            roundingLimits = RoundingLimits(three = 2.60, four = 3.60, five = 4.60, isFromServer = true),
            classmateAverages = listOf(4.85, 4.70, 4.55, 4.40, 4.30, 4.28, 4.10, 3.90, 3.75)
        )
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun MarkCalculatorPreviewDark() {
    MeshExpressiveTheme(darkTheme = true, dynamicColor = false) {
        MarkCalculatorContent(
            subject = SubjectSummary(
                subject = "Физика",
                averageMark = 3.50,
                marks = listOf(
                    MarkItem(id = "1", value = 3, rawValue = "3", weight = 1.0),
                    MarkItem(id = "2", value = 4, rawValue = "4", weight = 1.0),
                    MarkItem(id = "3", value = 0, rawValue = ".", isPoint = true, pointDate = "2020-01-01", weight = 1.0)
                )
            ),
            roundingLimits = RoundingLimits(three = 2.60, four = 3.60, five = 4.60, isFromServer = false)
        )
    }
}
