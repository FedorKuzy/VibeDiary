@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package ru.mesh.expressive.ui.screens

import ru.mesh.expressive.ui.components.ExpressiveIconButton
import ru.mesh.expressive.ui.components.cardBackdropBlur

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.automirrored.rounded.Subject
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.local.SubjectCustomizationState
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.PrivacyMaskCategory
import ru.mesh.expressive.data.model.StudyPeriodOption
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.notifications.HotPointsReminderManager
import ru.mesh.expressive.feature.marks.GradeRescueAndPointsHelper
import ru.mesh.expressive.feature.marks.GradeRescueItem
import ru.mesh.expressive.feature.marks.HotPointMarkItem
import ru.mesh.expressive.ui.components.DebtMasterSheet
import ru.mesh.expressive.ui.components.TeacherAndSkipAnalyticsSheet
import ru.mesh.expressive.ui.components.ExpressiveChipSegmentedToggle
import ru.mesh.expressive.ui.components.ExpressiveMarkPlaque
import ru.mesh.expressive.ui.components.ExpressivePullToRefreshBox
import ru.mesh.expressive.ui.components.M3ConnectedButtonGroup
import ru.mesh.expressive.ui.components.OdometerNumberText
import ru.mesh.expressive.ui.components.SubjectExpressiveIconBadge
import ru.mesh.expressive.ui.components.auroraCascade
import ru.mesh.expressive.ui.components.expressiveBounceClick
import ru.mesh.expressive.ui.components.privacyCategoryBlur
import ru.mesh.expressive.ui.components.searchHighlight
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MarksViewMode
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.DailyGpaPoint
import ru.mesh.expressive.util.DebtFilterMode
import ru.mesh.expressive.util.DebtMasterHelper
import ru.mesh.expressive.util.GradeGoalAndStreakHelper
import ru.mesh.expressive.util.GradeKeeperHelper
import ru.mesh.expressive.util.GradeSafetyReport
import ru.mesh.expressive.util.MarkJournalEvent
import ru.mesh.expressive.util.MarkJournalEventType
import ru.mesh.expressive.util.MarksChangeLogStore
import ru.mesh.expressive.util.TestWorkPrediction
import ru.mesh.expressive.util.TestWorkPredictor
import ru.mesh.expressive.util.TestWorkRiskLevel
import kotlin.math.ceil
import kotlin.math.roundToInt

private enum class GpaChartGranularity {
    DAILY, WEEKLY
}

private val EXPLICIT_ATTESTATION_TOKENS = setOf(
    "АЗ", "А/З", "АТТ", "АТТ.", "АТТЕСТОВАН", "АТТЕСТОВАНА"
)

private val ALL_ATTESTATION_TOKENS = EXPLICIT_ATTESTATION_TOKENS + setOf(
    "ЗАЧ", "ЗАЧ.", "ЗАЧЕТ", "ЗАЧЁТ", "З", "ОСВ", "ОСВ."
)

internal fun SubjectSummary.hasFinalAttestation(): Boolean {
    if (!finalMark.isNullOrBlank()) return true
    if (marks.isEmpty()) return false
    val rawTokens = marks.map { it.rawValue.trim().uppercase(java.util.Locale.ROOT) }.filter { it.isNotEmpty() }
    if (rawTokens.isEmpty()) return false
    if (rawTokens.any { it in EXPLICIT_ATTESTATION_TOKENS }) return true
    return rawTokens.all { it in ALL_ATTESTATION_TOKENS }
}

private fun formatMarksCountRu(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "оценок"
        mod10 == 1 -> "оценка"
        mod10 in 2..4 -> "оценки"
        else -> "оценок"
    }
    return "$count $word"
}

@Composable
fun MarksScreen(viewModel: MeshMainViewModel) {
    val subjectSummaries by viewModel.subjectSummaries.collectAsState()
    val homeworkList by viewModel.homeworkList.collectAsState()
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val attendance by viewModel.attendance.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val lastMarksSyncMs by viewModel.lastMarksSyncMs.collectAsState()
    val viewMode by viewModel.marksViewMode.collectAsState()
    val showWeightedGpa by viewModel.showWeightedGpa.collectAsState()

    val subjectClassStatsMap by viewModel.subjectClassStatsMap.collectAsState()
    val loadingSubjectStatsIds by viewModel.loadingSubjectStatsIds.collectAsState()
    val isAntiStress by viewModel.isAntiStressMode.collectAsState()
    val pendingMarkSubjectScroll by viewModel.pendingMarkSubjectScroll.collectAsState()
    val periodsSchedules by viewModel.periodsSchedules.collectAsState()
    val corePeriods by viewModel.corePeriods.collectAsState()
    val studyPeriodMode by viewModel.studyPeriodMode.collectAsState()
    val studentProfile by viewModel.studentProfile.collectAsState()

    val context = LocalContext.current
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val subjectCustomization by SubjectCustomizationStore.state.collectAsState()
    val spoilerState by ru.mesh.expressive.data.local.MarkSpoilerStore.state.collectAsState()
    var showWrappedDialog by remember { mutableStateOf(false) }
    var showRouletteSheet by remember { mutableStateOf(false) }
    var showMeshRadarSheet by remember { mutableStateOf(false) }
    var showMultiTablesSheet by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        ru.mesh.expressive.data.local.MarkSpoilerStore.load(context)
    }
    val markJournalEvents by MarksChangeLogStore.events.collectAsState()
    var showHiddenSubjects by remember { mutableStateOf(false) }
    var onlyWithoutAttestation by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        VibeAdvancedSettingsStore.load(context)
        SubjectCustomizationStore.ensureLoaded(context)
        MarksChangeLogStore.load(context)
    }

    LaunchedEffect(
        subjectSummaries,
        advSettings.hotPointsReminderEnabled,
        advSettings.hotPointsDaysBefore,
        advSettings.hotPointsReminderHour,
    ) {
        if (subjectSummaries.isNotEmpty()) {
            HotPointsReminderManager.schedule(context, subjectSummaries)
        }
    }

    // 1. Вычисляем список учебных периодов (четверти / триместры / полугодия / модули) из API или настройки
    val studyPeriods = remember(periodsSchedules, corePeriods, subjectSummaries, studyPeriodMode, studentProfile.className) {
        val resolved = ru.mesh.expressive.util.DateUtils.resolveStudyPeriods(
            periodsSchedules = periodsSchedules,
            subjectSummaries = subjectSummaries,
            periodMode = studyPeriodMode,
            className = studentProfile.className,
            corePeriods = corePeriods
        )
        if (studyPeriodMode != "AUTO") {
            resolved.filter { SubjectSummary.matchesStudyPeriodMode(it.title, studyPeriodMode) }.ifEmpty { resolved }
        } else {
            resolved
        }
    }

    val allPeriodsOption = remember {
        StudyPeriodOption(id = "all", title = "Весь год", shortTitle = "Все", startDate = "", endDate = "", isCurrent = false)
    }

    val periodOptions = remember(studyPeriods) {
        studyPeriods + allPeriodsOption
    }

    val todayDateStr = remember {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date())
    }
    val latestCompletedPeriod = remember(studyPeriods, todayDateStr) {
        studyPeriods.filter { it.endDate.isNotBlank() && it.endDate < todayDateStr }.maxByOrNull { it.endDate }
    }

    // Автоопределение активного периода при запуске или загрузке расписания:
    // если текущая четверть еще не началась (и в ней 0 оценок), открываем последнюю завершенную
    var selectedPeriod by remember(studyPeriods, subjectSummaries, studyPeriodMode) {
        val current = studyPeriods.firstOrNull { it.isCurrent }
        val isCurrentActiveToday = current != null &&
            current.startDate.isNotBlank() &&
            current.endDate.isNotBlank() &&
            todayDateStr in current.startDate..current.endDate
        val currentHasMarks = current != null && subjectSummaries.any { subj ->
            val modePeriods = SubjectSummary.filterPeriodsForStudyMode(subj.periods, studyPeriodMode)
            val hasPeriodData = modePeriods.any { p ->
                (p.title.contains(current.title, ignoreCase = true) ||
                    current.title.contains(p.title, ignoreCase = true)) &&
                    (p.marks.isNotEmpty() || p.average > 0.0 || !p.fixedValue.isNullOrBlank())
            }
            val hasDateMarks = current.startDate.isNotBlank() && current.endDate.isNotBlank() &&
                subj.marks.any { m ->
                    val d = m.date.substringBefore("T").trim()
                    d.isNotBlank() && d in current.startDate..current.endDate
                }
            hasPeriodData || hasDateMarks
        }
        val initial = if (current != null && (currentHasMarks || isCurrentActiveToday)) {
            current
        } else {
            latestCompletedPeriod ?: current ?: studyPeriods.firstOrNull() ?: allPeriodsOption
        }
        mutableStateOf(initial)
    }

    // Фильтрация предметов и пересчет среднего балла и итоговых оценок под выбранный период
    val displaySubjectSummaries = remember(subjectSummaries, selectedPeriod, showWeightedGpa, studyPeriodMode) {
        val today = todayDateStr

        if (selectedPeriod.id == "all") {
            if (studyPeriodMode != "AUTO") {
                subjectSummaries.map { subj ->
                    subj.copy(periods = SubjectSummary.filterPeriodsForStudyMode(subj.periods, studyPeriodMode))
                }
            } else {
                subjectSummaries
            }
        } else {
            subjectSummaries.map { subj ->
                val modePeriods = SubjectSummary.filterPeriodsForStudyMode(subj.periods, studyPeriodMode)
                val matchingPeriod = modePeriods.firstOrNull { p ->
                    ru.mesh.expressive.util.DateUtils.matchesPeriodTitle(p.title, selectedPeriod.title)
                }

                val periodMarksByDate = if (selectedPeriod.startDate.isNotBlank() && selectedPeriod.endDate.isNotBlank()) {
                    subj.marks.filter { m ->
                        val mDate = m.date.substringBefore("T").trim()
                        mDate.isNotBlank() && mDate in selectedPeriod.startDate..selectedPeriod.endDate
                    }
                } else {
                    emptyList()
                }
                val rawBasePeriodMarks = matchingPeriod?.marks.orEmpty()
                val basePeriodMarks = if (selectedPeriod.startDate.isNotBlank() && selectedPeriod.endDate.isNotBlank()) {
                    rawBasePeriodMarks.filter { m ->
                        val mDate = m.date.substringBefore("T").trim()
                        mDate.isBlank() || mDate in selectedPeriod.startDate..selectedPeriod.endDate
                    }
                } else {
                    rawBasePeriodMarks
                }
                val periodMarks = if (basePeriodMarks.isNotEmpty() && periodMarksByDate.isNotEmpty()) {
                    val baseIds = basePeriodMarks.mapNotNull { it.id.takeIf(String::isNotBlank) }.toHashSet()
                    val extraFromAll = periodMarksByDate.filter { it.id.isBlank() || it.id !in baseIds }
                    (extraFromAll + basePeriodMarks).sortedWith(
                        compareByDescending<MarkItem> { it.createdAt ?: it.date }
                            .thenByDescending { it.id.toLongOrNull() ?: 0L }
                    )
                } else if (basePeriodMarks.isNotEmpty()) {
                    basePeriodMarks
                } else {
                    periodMarksByDate
                }

                val hasExtraFromMarks = basePeriodMarks.isNotEmpty() && periodMarks.size > basePeriodMarks.size
                val weightedFallback = if (showWeightedGpa && !hasExtraFromMarks) {
                    matchingPeriod?.average?.takeIf { it > 0.0 } ?: 0.0
                } else 0.0
                val periodAvg = SubjectSummary.computeMarksAverage(
                    marksList = periodMarks,
                    showWeighted = showWeightedGpa,
                    fallback = weightedFallback
                )

                // Финальная аттестационная оценка:
                // 1) Из конкретного периода в API (matchingPeriod.fixedValue)
                // 2) Либо, если periods не возвращены API, финальная оценка принадлежит последней завершенной четверти
                val isCompletedPeriod = selectedPeriod.endDate.isNotBlank() && selectedPeriod.endDate < today
                val periodFinalMark = matchingPeriod?.fixedValue
                    ?: if (isCompletedPeriod && (latestCompletedPeriod == null || selectedPeriod.id == latestCompletedPeriod.id)) {
                        subj.finalMark
                    } else null

                subj.copy(
                    averageMark = periodAvg,
                    finalMark = periodFinalMark,
                    marks = periodMarks
                )
            }
        }
    }

    var selectedControlForm by remember { mutableStateOf<String?>(null) }

    val availableControlForms = remember(displaySubjectSummaries) {
        displaySubjectSummaries
            .flatMap { it.marks }
            .mapNotNull { it.controlFormName?.trim()?.takeIf(String::isNotBlank) }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    val activeControlForm = selectedControlForm?.takeIf { sel ->
        availableControlForms.any { it.first.equals(sel, ignoreCase = true) }
    }

    val hiddenSubjectsCount = remember(displaySubjectSummaries, subjectCustomization) {
        displaySubjectSummaries.count {
            SubjectCustomizationStore.isHidden(it.subject, subjectCustomization)
        }
    }

    val visibleSubjectSummaries = remember(displaySubjectSummaries, subjectCustomization, showHiddenSubjects) {
        if (showHiddenSubjects) {
            displaySubjectSummaries
        } else {
            displaySubjectSummaries.filterNot {
                SubjectCustomizationStore.isHidden(it.subject, subjectCustomization)
            }
        }
    }

    val unattestedSubjectsCount = remember(visibleSubjectSummaries) {
        visibleSubjectSummaries.count { !it.hasFinalAttestation() }
    }

    val filteredSubjectSummaries = remember(visibleSubjectSummaries, activeControlForm, onlyWithoutAttestation, showWeightedGpa) {
        val afterAttestation = if (onlyWithoutAttestation) {
            visibleSubjectSummaries.filterNot { it.hasFinalAttestation() }
        } else {
            visibleSubjectSummaries
        }
        val filterForm = activeControlForm ?: return@remember afterAttestation
        afterAttestation.mapNotNull { subj ->
            val matchedMarks = subj.marks.filter {
                it.controlFormName?.trim().equals(filterForm, ignoreCase = true)
            }
            if (matchedMarks.isEmpty()) return@mapNotNull null
            val avg = SubjectSummary.computeMarksAverage(
                marksList = matchedMarks,
                showWeighted = showWeightedGpa,
                fallback = 0.0
            )
            subj.copy(marks = matchedMarks, averageMark = avg)
        }
    }

    // Средневзвешенные баллы по каждому доступному учебному периоду для полосы сравнения
    val periodComparisonStats = remember(subjectSummaries, studyPeriods, subjectCustomization, showHiddenSubjects, showWeightedGpa, studyPeriodMode) {
        val baseSubjects = if (showHiddenSubjects) {
            subjectSummaries
        } else {
            subjectSummaries.filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
        }
        studyPeriods.map { period ->
            val averages = baseSubjects.mapNotNull { subj ->
                val modePeriods = SubjectSummary.filterPeriodsForStudyMode(subj.periods, studyPeriodMode)
                val matchingPeriod = modePeriods.firstOrNull { p ->
                    ru.mesh.expressive.util.DateUtils.matchesPeriodTitle(p.title, period.title)
                }
                val periodMarksByDate = if (period.startDate.isNotBlank() && period.endDate.isNotBlank()) {
                    subj.marks.filter { m ->
                        val mDate = m.date.substringBefore("T").trim()
                        mDate.isNotBlank() && mDate in period.startDate..period.endDate
                    }
                } else {
                    emptyList()
                }
                val rawBasePeriodMarks = matchingPeriod?.marks.orEmpty()
                val basePeriodMarks = if (period.startDate.isNotBlank() && period.endDate.isNotBlank()) {
                    rawBasePeriodMarks.filter { m ->
                        val mDate = m.date.substringBefore("T").trim()
                        mDate.isBlank() || mDate in period.startDate..period.endDate
                    }
                } else {
                    rawBasePeriodMarks
                }
                val periodMarks = if (basePeriodMarks.isNotEmpty() && periodMarksByDate.isNotEmpty()) {
                    val baseIds = basePeriodMarks.mapNotNull { it.id.takeIf(String::isNotBlank) }.toHashSet()
                    val extraFromAll = periodMarksByDate.filter { it.id.isBlank() || it.id !in baseIds }
                    extraFromAll + basePeriodMarks
                } else if (basePeriodMarks.isNotEmpty()) {
                    basePeriodMarks
                } else {
                    periodMarksByDate
                }
                val hasExtraFromMarks = basePeriodMarks.isNotEmpty() && periodMarks.size > basePeriodMarks.size
                val weightedFallback = if (showWeightedGpa && !hasExtraFromMarks) {
                    matchingPeriod?.average?.takeIf { it > 0.0 } ?: 0.0
                } else 0.0
                val avg = SubjectSummary.computeMarksAverage(
                    marksList = periodMarks,
                    showWeighted = showWeightedGpa,
                    fallback = weightedFallback
                )
                avg.takeIf { it > 0.0 }
            }
            val periodAvg = if (averages.isNotEmpty()) averages.average() else 0.0
            PeriodComparisonUiItem(
                period = period,
                average = periodAvg,
                subjectsWithMarks = averages.size
            )
        }
    }

    // Все оценки текущего выбранного периода (и фильтра формы контроля), сгруппированные по датам
    val allMarksGroupedByDate = remember(filteredSubjectSummaries) {
        filteredSubjectSummaries.flatMap { it.marks }
            .groupBy { it.date }
            .toList()
            .sortedByDescending { it.first }
    }

    // Оценки, требующие исправления (только активные точки с неистекшим сроком сдачи)
    val fixableMarks = remember(filteredSubjectSummaries) {
        filteredSubjectSummaries.flatMap { it.marks }
            .filter { mark ->
                val hasPoint = mark.isPoint || !mark.pointDate.isNullOrBlank() || mark.rawValue.endsWith(".") || mark.rawValue == "."
                hasPoint && !mark.isPointExpired
            }
            .distinctBy { if (it.id.isNotBlank()) it.id else "${it.subject}_${it.date}_${it.value}" }
            .sortedWith(
                compareBy<MarkItem> { it.pointDate ?: "9999-99-99" }
                    .thenByDescending { it.date }
            )
    }

    var showGpaInfoDialog by remember { mutableStateOf(false) }
    var miniQuizTargetSubject by remember { mutableStateOf<String?>(null) }
    var showForecastDialog by remember { mutableStateOf(false) }
    var showDebtMasterSheet by remember { mutableStateOf(false) }
    var showMarksJournalSheet by remember { mutableStateOf(false) }
    var showTeacherSkipSheet by remember { mutableStateOf(false) }
    var debtMasterInitialFilter by remember { mutableStateOf(DebtFilterMode.ALL_PRIORITY) }
    var showWeeklyChart by remember { mutableStateOf(false) }
    var chartGranularity by remember { mutableStateOf(GpaChartGranularity.DAILY) }
    val virtualWhatIfMarks = remember(selectedPeriod.id) { mutableStateListOf<Int>() }
    val activeGpa by viewModel.activeGpa.collectAsState()
    val roundingLimits by viewModel.roundingLimits.collectAsState()
    val forecastSummary = remember(displaySubjectSummaries, showWeightedGpa, roundingLimits) {
        ru.mesh.expressive.util.GradeForecastHelper.computeForecastSummary(
            summaries = displaySubjectSummaries,
            showWeightedGpa = showWeightedGpa,
            limits = roundingLimits
        )
    }

    val debtMasterSummary = remember(displaySubjectSummaries, roundingLimits, showWeightedGpa, weekSchedule) {
        DebtMasterHelper.analyzeSubjects(
            summaries = displaySubjectSummaries,
            roundingLimits = roundingLimits,
            showWeightedGpa = showWeightedGpa,
            weekSchedule = weekSchedule
        )
    }

    val testWorkPredictions = remember(displaySubjectSummaries, homeworkList, todayDateStr) {
        TestWorkPredictor.predictUpcomingWorks(
            subjects = displaySubjectSummaries,
            homeworks = homeworkList,
            todayIso = todayDateStr
        )
    }
    var expandTestPredictions by remember { mutableStateOf(false) }

    val studyStreakSummary = remember(displaySubjectSummaries, homeworkList, todayDateStr) {
        GradeGoalAndStreakHelper.computeStudyStreak(
            subjects = displaySubjectSummaries,
            homeworks = homeworkList,
            todayIso = todayDateStr
        )
    }
    var expandStreakCard by remember { mutableStateOf(false) }

    var gradeGoalTarget by remember { mutableIntStateOf(5) }
    var expandGradeGoalCard by remember { mutableStateOf(false) }
    val gradeGoalThreshold = remember(gradeGoalTarget, roundingLimits) {
        if (gradeGoalTarget == 5) roundingLimits.five else roundingLimits.four
    }
    val gradeGoalPlan = remember(displaySubjectSummaries, gradeGoalTarget, gradeGoalThreshold, showWeightedGpa) {
        GradeGoalAndStreakHelper.buildGradeGoalPlan(
            subjects = displaySubjectSummaries,
            targetGrade = gradeGoalTarget,
            threshold = gradeGoalThreshold,
            showWeighted = showWeightedGpa
        )
    }

    val urgentBurningDotsCount = remember(fixableMarks, todayDateStr) {
        fixableMarks.count { mark ->
            val target = mark.pointDate?.takeIf { it.isNotBlank() } ?: mark.date
            val daysLeft = ru.mesh.expressive.util.DateUtils.daysUntilIso(target, todayDateStr)
            daysLeft != null && daysLeft in 0..3
        }
    }

    val todayEpochDay = remember(todayDateStr) {
        GradeRescueAndPointsHelper.parseFlexibleEpochDay(todayDateStr)
            ?: java.time.LocalDate.now().toEpochDay()
    }
    val hotPoints = remember(displaySubjectSummaries, todayEpochDay, advSettings.hotPointsDaysBefore) {
        GradeRescueAndPointsHelper.collectHotPointMarks(
            subjects = displaySubjectSummaries,
            todayEpochDay = todayEpochDay,
            urgentWithinDays = advSettings.hotPointsDaysBefore,
        )
    }
    val gradeRescueTargetGpa = advSettings.gradeRescueTargetGpa
    val gradeRescuePlan = remember(displaySubjectSummaries, gradeRescueTargetGpa, showWeightedGpa) {
        GradeRescueAndPointsHelper.computeGradeRescuePlan(
            subjects = displaySubjectSummaries,
            targetGpa = gradeRescueTargetGpa,
            showWeighted = showWeightedGpa,
        )
    }
    var expandGradeRescueCard by remember { mutableStateOf(false) }

    val explainMarkWithAi: (MarkItem) -> Unit = { mark ->
        val effVal = mark.effectiveValue.takeIf { it in 1..5 } ?: mark.value
        val subjectName = mark.subject.trim().ifBlank { "Предмет" }
        val prompt = GradeRescueAndPointsHelper.buildLowMarkAiPrompt(
            subject = subjectName,
            markValue = effVal,
            rawValue = mark.rawValue,
            topic = mark.topic,
            comment = mark.comment,
            controlForm = mark.controlFormName,
        )
        viewModel.openExternalAiWithPrompt(prompt = prompt)
    }

    val weeklyTrendPoints = remember(displaySubjectSummaries, showWeightedGpa) {
        computeWeeklyGpaTrend(displaySubjectSummaries, showWeightedGpa)
    }

    val dailyGpaPoints = remember(displaySubjectSummaries, showWeightedGpa) {
        DebtMasterHelper.computeDailyGpaTrajectory(displaySubjectSummaries, showWeightedGpa)
    }

    val hasChartData = dailyGpaPoints.size >= 2 || weeklyTrendPoints.size >= 2

    // Единый локальный расчёт строго по оценкам/весам выбранного периода (без скрытых предметов)
    val localGpa = remember(visibleSubjectSummaries, showWeightedGpa) {
        val subjAverages = visibleSubjectSummaries.map { subj ->
            subj.getEffectiveAverage(showWeightedGpa)
        }.filter { it > 0.0 }
        if (subjAverages.isNotEmpty()) subjAverages.average() else 0.0
    }

    val displayedHeroGpa = remember(localGpa, activeGpa, virtualWhatIfMarks.size, visibleSubjectSummaries, hiddenSubjectsCount, showHiddenSubjects, showWeightedGpa) {
        if (visibleSubjectSummaries.isEmpty() && hiddenSubjectsCount > 0 && !showHiddenSubjects) {
            0.0
        } else if (virtualWhatIfMarks.isNotEmpty()) {
            val allMarks = visibleSubjectSummaries.flatMap { it.marks } + virtualWhatIfMarks.map { v ->
                MarkItem(value = v, rawValue = v.toString(), weight = 1.0)
            }
            SubjectSummary.computeMarksAverage(allMarks, showWeightedGpa, fallback = localGpa)
        } else if (localGpa > 0.0) {
            localGpa
        } else {
            activeGpa
        }
    }

    val serverPeriodGpa = displayedHeroGpa

    val periodSubtitle = remember(selectedPeriod) {
        if (selectedPeriod.id == "all") {
            "Все учебные периоды ${ru.mesh.expressive.util.DateUtils.getAcademicYearLabel()} учебного года"
        } else {
            val startFormatted = ru.mesh.expressive.util.DateUtils.formatPointDate(selectedPeriod.startDate)
            val endFormatted = ru.mesh.expressive.util.DateUtils.formatPointDate(selectedPeriod.endDate)
            if (startFormatted.isNotBlank() && endFormatted.isNotBlank()) {
                "${selectedPeriod.title} ($startFormatted — $endFormatted)"
            } else {
                selectedPeriod.title
            }
        }
    }

    val gpaLabel = if (showWeightedGpa) "Средневзвешенный балл" else "Средний балл (арифм.)"
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var highlightedSubject by remember { mutableStateOf<String?>(null) }
    var expandedSearchSubject by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pendingMarkSubjectScroll, filteredSubjectSummaries, viewMode, onlyWithoutAttestation, showHiddenSubjects) {
        val targetSubject = pendingMarkSubjectScroll ?: return@LaunchedEffect
        if (viewMode != MarksViewMode.BY_SUBJECT) {
            viewModel.setMarksViewMode(MarksViewMode.BY_SUBJECT)
            return@LaunchedEffect
        }
        val idx = filteredSubjectSummaries.indexOfFirst {
            it.subject.equals(targetSubject, ignoreCase = true)
        }
        if (idx >= 0) {
            expandedSearchSubject = filteredSubjectSummaries[idx].subject
            highlightedSubject = filteredSubjectSummaries[idx].subject
            val headerOffset = 2 +
                (if (availableControlForms.size >= 2) 1 else 0)
            listState.animateScrollToItem(headerOffset + idx)
            viewModel.clearPendingMarkSubjectScroll()
        } else if (onlyWithoutAttestation) {
            onlyWithoutAttestation = false
        } else if (activeControlForm != null) {
            selectedControlForm = null
        } else if (!showHiddenSubjects && hiddenSubjectsCount > 0 &&
            displaySubjectSummaries.any { it.subject.equals(targetSubject, ignoreCase = true) }
        ) {
            showHiddenSubjects = true
        } else if (selectedPeriod.id != "all") {
            selectedPeriod = allPeriodsOption
        } else {
            viewModel.clearPendingMarkSubjectScroll()
        }
    }

    LaunchedEffect(highlightedSubject) {
        if (highlightedSubject != null) {
            kotlinx.coroutines.delay(1600)
            highlightedSubject = null
        }
    }

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refreshData() },
        modifier = Modifier.fillMaxSize()
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(top = 16.dp, bottom = 104.dp + navBarBottom)
            ) {
                // 2. Плашка выбора четверти / семестра
                item(key = "study_period_selector") {
                    StudyPeriodSelectorRow(
                        periods = periodOptions,
                        selectedPeriod = selectedPeriod,
                        onPeriodSelected = { selectedPeriod = it }
                    )
                }

                // 3. Mode Header with Segmented Selector (Предметы / Даты) + compact quick filter chips («Без итоговой» & скрытые)
                item(key = "mode_header") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when {
                                    activeControlForm != null -> "${filteredSubjectSummaries.size} предм. • ${filteredSubjectSummaries.sumOf { it.marks.size }} оц."
                                    viewMode == MarksViewMode.BY_SUBJECT -> "Предметы: ${filteredSubjectSummaries.size}"
                                    else -> "Всего оценок: ${allMarksGroupedByDate.sumOf { it.second.size }}"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.weight(1f, fill = false)
                            )

                            Spacer(modifier = Modifier.width(12.dp))

                            // Expressive Chip Segmented Selector (Чипсины)
                            ExpressiveChipSegmentedToggle(
                                items = listOf(MarksViewMode.BY_SUBJECT, MarksViewMode.BY_DATE),
                                selectedItem = viewMode,
                                onItemSelected = { viewModel.setMarksViewMode(it) },
                                label = { when (it) { MarksViewMode.BY_SUBJECT -> "Предметы"; MarksViewMode.BY_DATE -> "Даты" } },
                                icon = { when (it) { MarksViewMode.BY_SUBJECT -> Icons.AutoMirrored.Rounded.Subject; MarksViewMode.BY_DATE -> Icons.Rounded.CalendarMonth } }
                            )
                        }

                        if (visibleSubjectSummaries.isNotEmpty() || hiddenSubjectsCount > 0) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (visibleSubjectSummaries.isNotEmpty()) {
                                    val filterLabel = if (unattestedSubjectsCount in 1 until visibleSubjectSummaries.size || onlyWithoutAttestation) {
                                        "Без итоговой · $unattestedSubjectsCount"
                                    } else {
                                        "Без итоговой"
                                    }
                                    FilterChip(
                                        selected = onlyWithoutAttestation,
                                        onClick = { onlyWithoutAttestation = !onlyWithoutAttestation },
                                        label = {
                                            Text(
                                                text = filterLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (onlyWithoutAttestation) FontWeight.Bold else FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.PendingActions,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        shape = PillShape
                                    )
                                }

                                val syncTimeText = remember(lastMarksSyncMs) {
                                    if (lastMarksSyncMs > 0L) {
                                        java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                                            .format(java.util.Date(lastMarksSyncMs))
                                    } else {
                                        null
                                    }
                                }
                                FilterChip(
                                    selected = false,
                                    onClick = { viewModel.refreshMarksSilentlyNow() },
                                    label = {
                                        Text(
                                            text = when {
                                                isRefreshing -> "Обновляем..."
                                                syncTimeText != null -> "Live · $syncTimeText"
                                                else -> "Обновить"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Sync,
                                            contentDescription = "Обновить оценки",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    shape = PillShape
                                )

                                FilterChip(
                                    selected = false,
                                    onClick = { showWrappedDialog = true },
                                    label = {
                                        Text(
                                            text = "Wrapped",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = "Итоги периода",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    shape = PillShape
                                )

                                FilterChip(
                                    selected = false,
                                    onClick = { showRouletteSheet = true },
                                    label = {
                                        Text(
                                            text = "Рулетка",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Casino,
                                            contentDescription = "Спойлер-рулетка оценок",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    shape = PillShape
                                )

                                FilterChip(
                                    selected = false,
                                    onClick = { showMeshRadarSheet = true },
                                    label = {
                                        Text(
                                            text = "Радар МЭШ",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Radar,
                                            contentDescription = "Аналитика из данных МЭШ",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    shape = PillShape
                                )

                                FilterChip(
                                    selected = false,
                                    onClick = { showMultiTablesSheet = true },
                                    label = {
                                        Text(
                                            text = "Таблицы",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.TableChart,
                                            contentDescription = "Сводные таблицы МЭШ",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    shape = PillShape
                                )

                                FilterChip(
                                    selected = spoilerState.enabled,
                                    onClick = {
                                        ru.mesh.expressive.data.local.MarkSpoilerStore.setEnabled(
                                            context,
                                            !spoilerState.enabled
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = if (spoilerState.enabled) "Спойлер: вкл" else "Спойлер",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (spoilerState.enabled) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            contentDescription = "Спойлер-режим оценок",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    shape = PillShape
                                )

                                if (hiddenSubjectsCount > 0) {
                                    FilterChip(
                                        selected = showHiddenSubjects,
                                        onClick = { showHiddenSubjects = !showHiddenSubjects },
                                        label = {
                                            Text(
                                                text = if (showHiddenSubjects) {
                                                    "Скрыть обратно ($hiddenSubjectsCount)"
                                                } else {
                                                    "Показать скрытые ($hiddenSubjectsCount)"
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (showHiddenSubjects) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        },
                                        shape = PillShape
                                    )
                                }
                            }
                        }
                    }
                }

                // 3.5. Control-form filter chips (Контрольная, Самостоятельная, Тест, Ответ на уроке и т.д.)
                if (availableControlForms.size >= 2) {
                    item(key = "control_form_filter") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item(key = "cf_all") {
                                FilterChip(
                                    selected = activeControlForm == null,
                                    onClick = { selectedControlForm = null },
                                    label = { Text("Все") },
                                    shape = PillShape
                                )
                            }
                            itemsIndexed(
                                items = availableControlForms,
                                key = { idx, it -> "cf_${idx}_${it.first}" }
                            ) { _, (formName, count) ->
                                val isSel = activeControlForm.equals(formName, ignoreCase = true)
                                FilterChip(
                                    selected = isSel,
                                    onClick = {
                                        selectedControlForm = if (isSel) null else formName
                                    },
                                    label = { Text("$formName • $count") },
                                    shape = PillShape
                                )
                            }
                        }
                    }
                }

                // 4. Content by Mode
                if (filteredSubjectSummaries.isEmpty()) {
                    item(key = "marks_empty") {
                        val emptyTitle = when {
                            hiddenSubjectsCount > 0 && !showHiddenSubjects && displaySubjectSummaries.isNotEmpty() ->
                                "Все предметы скрыты"
                            onlyWithoutAttestation && visibleSubjectSummaries.isNotEmpty() ->
                                "Все предметы аттестованы"
                            else -> "Здесь ничего нет"
                        }
                        val emptySubtitle = when {
                            hiddenSubjectsCount > 0 && !showHiddenSubjects && displaySubjectSummaries.isNotEmpty() ->
                                "Нажмите «Показать скрытые ($hiddenSubjectsCount)» выше, чтобы вернуть список"
                            onlyWithoutAttestation && visibleSubjectSummaries.isNotEmpty() ->
                                "По всем предметам в этом периоде уже выставлена итоговая оценка или зачёт"
                            activeControlForm != null ->
                                "Оценок с типом «$activeControlForm» в этом периоде нет"
                            else ->
                                "В выбранном учебном периоде выставленных оценок нет"
                        }
                        ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                            title = emptyTitle,
                            subtitle = emptySubtitle,
                            icon = if (onlyWithoutAttestation && visibleSubjectSummaries.isNotEmpty()) {
                                Icons.Rounded.Verified
                            } else {
                                Icons.Rounded.Inbox
                            }
                        )
                    }
                } else if (viewMode == MarksViewMode.BY_SUBJECT) {
                    itemsIndexed(
                        items = filteredSubjectSummaries,
                        key = { index, it -> "${index}_${it.subjectId}_${it.subject}" },
                        contentType = { _, _ -> "subject" }
                    ) { index, subject ->
                        SubjectMarksCard(
                            subjectSummary = subject,
                            subjectCustomization = subjectCustomization,
                            displaySubjectName = SubjectCustomizationStore.formatDisplayName(
                                subject.subject,
                                subjectCustomization
                            ),
                            selectedPeriod = selectedPeriod,
                            showWeightedGpa = showWeightedGpa,
                            antiStressMode = isAntiStress,
                            roundingLimits = roundingLimits,
                            classRanks = subjectClassStatsMap[subject.subjectId].orEmpty(),
                            isClassStatsLoading = subject.subjectId in loadingSubjectStatsIds,
                            onRequestClassStats = { sId, sName ->
                                viewModel.loadSubjectStatsForMarks(sId, sName)
                            },
                            forceExpanded = expandedSearchSubject == subject.subject,
                            isHighlighted = highlightedSubject == subject.subject,
                            onOpenCalculator = {
                                viewModel.openMarkCalculator(subject)
                            },
                            todayDateIso = todayDateStr,
                            weekSchedule = weekSchedule,
                            showRemainingLessonsHint = advSettings.remainingLessonsGoalHintEnabled,
                            onStartMiniQuiz = {
                                miniQuizTargetSubject = subject.subject
                            },
                            compactGrid = advSettings.marksCompactGrid,
                            onToggleCompactGrid = {
                                VibeAdvancedSettingsStore.update(context) {
                                    it.copy(marksCompactGrid = !it.marksCompactGrid)
                                }
                            },
                            onOpenSubjectRating = if (subject.subjectId > 0L) {
                                { viewModel.openRatingForSubject(subject.subjectId) }
                            } else {
                                null
                            },
                            onMarkClick = { viewModel.openMarkDetails(it) },
                            onExplainWithAi = explainMarkWithAi,
                            modifier = Modifier.auroraCascade(index)
                        )
                    }
                } else {
                    // 1. Сверху отображаем карточку оценок, которые можно исправить (точки и задолженности)
                    if (fixableMarks.isNotEmpty()) {
                        item(key = "fixable_marks_top") {
                            FixableMarksGroupCard(
                                fixableMarks = fixableMarks,
                                subjectCustomization = subjectCustomization,
                                onMarkClick = { viewModel.openMarkDetails(it) },
                                onExplainWithAi = explainMarkWithAi
                            )
                        }
                    }

                    // 2. Grouped by Date (по числу)
                    itemsIndexed(
                        items = allMarksGroupedByDate,
                        key = { idx, it -> "date_${idx}_${it.first}" },
                        contentType = { _, _ -> "dateGroup" }
                    ) { _, (date, marks) ->
                        // Внутри дня также поднимаем наверх оценки, требующие исправления
                        val sortedDayMarks = remember(marks) {
                            marks.sortedWith(
                                compareByDescending<MarkItem> { it.isPoint || !it.pointDate.isNullOrBlank() || it.rawValue.endsWith(".") }
                                    .thenByDescending { it.createdAt ?: it.id }
                            )
                        }
                        DateMarksGroupCard(
                            date = date,
                            marks = sortedDayMarks,
                            subjectCustomization = subjectCustomization,
                            onMarkClick = { viewModel.openMarkDetails(it) },
                            onExplainWithAi = explainMarkWithAi
                        )
                    }
                }
                // 1. GPA Hero Card (динамический средний балл за выбранный период)
                item(key = "gpa_hero_card") {
                    val heroGradient = Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.16f)
                        )
                    )
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .cardBackdropBlur(ExpressiveHeroShape),
                        shape = ExpressiveHeroShape,
                        border = BorderStroke(
                            0.75.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
                        ),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(heroGradient)
                                .padding(20.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    val periodTag = if (selectedPeriod.id == "all") "Весь год" else selectedPeriod.title
                                    Text(
                                        text = "$gpaLabel • $periodTag",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        OdometerNumberText(
                                            text = if (serverPeriodGpa > 0.0) String.format(java.util.Locale.US, "%.2f", serverPeriodGpa) else "—",
                                            style = MaterialTheme.typography.displayMedium.copy(
                                                fontSize = 48.sp,
                                                lineHeight = 52.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = (-1.5).sp,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = RoundedCornerShape(10.dp),
                                                blurRadius = 11.dp
                                            )
                                        )
                                        if (virtualWhatIfMarks.isNotEmpty()) {
                                            Surface(
                                                shape = PillShape,
                                                color = MaterialTheme.colorScheme.tertiaryContainer
                                            ) {
                                                Text(
                                                    text = "примерка (+${virtualWhatIfMarks.size})",
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                        ExpressiveIconButton(tooltipText = "Информация об обновлении балла", onClick = { showGpaInfoDialog = true },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Info,
                                                contentDescription = "Информация об обновлении балла",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            var showPeriodModeMenu by remember { mutableStateOf(false) }
                            val periodModeOptions = remember {
                                listOf(
                                    "AUTO" to "Авто",
                                    "SEMESTERS" to "Полугодия",
                                    "QUARTERS" to "Четверти",
                                    "TRIMESTERS" to "Триместры",
                                    "MODULES" to "Модули"
                                )
                            }
                            val currentModeLabel = periodModeOptions.firstOrNull { it.first == studyPeriodMode }?.second ?: "Авто"

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = periodSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Box {
                                    Surface(
                                        onClick = { showPeriodModeMenu = true },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Tune,
                                                contentDescription = "Система периодов",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = currentModeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    val popupItems = remember(periodModeOptions, studyPeriodMode) {
                                        periodModeOptions.map { (modeKey, modeLabel) ->
                                            val icon = when (modeKey) {
                                                "AUTO" -> Icons.Rounded.AutoAwesome
                                                "SEMESTERS" -> Icons.Rounded.ViewAgenda
                                                "QUARTERS" -> Icons.Rounded.GridView
                                                "TRIMESTERS" -> Icons.Rounded.ViewWeek
                                                else -> Icons.Rounded.ViewModule
                                            }
                                            ru.mesh.expressive.ui.components.ExpressivePopupMenuItem(
                                                key = modeKey,
                                                title = modeLabel,
                                                icon = icon,
                                                selected = modeKey == studyPeriodMode
                                            )
                                        }
                                    }
                                    ru.mesh.expressive.ui.components.ExpressiveContextMenuPopup(
                                        expanded = showPeriodModeMenu,
                                        onDismiss = { showPeriodModeMenu = false },
                                        items = popupItems,
                                        onItemClick = { item ->
                                            viewModel.setStudyPeriodMode(item.key)
                                            showPeriodModeMenu = false
                                        },
                                        alignment = Alignment.TopEnd,
                                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f),
                                        menuWidth = 228.dp
                                    )
                                }
                            }

                            if (forecastSummary.totalSubjects > 0) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(PillShape)
                                        .clickable { showForecastDialog = true }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoGraph,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            val borderlinePart = if (forecastSummary.borderlineCount > 0) {
                                                " • спорных ${forecastSummary.borderlineCount}"
                                            } else ""
                                            val lowPart = buildString {
                                                if (forecastSummary.count3 > 0) append(" · 3×${forecastSummary.count3}")
                                                if (forecastSummary.count2 > 0) append(" · 2×${forecastSummary.count2}")
                                            }
                                            Text(
                                                text = "Прогноз: 5×${forecastSummary.count5} · 4×${forecastSummary.count4}$lowPart$borderlinePart",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = "Открыть прогноз итогов",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Быстрая примерка «Что если» и горящие точки / динамика
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(5, 4, 3).forEach { simVal ->
                                    AssistChip(
                                        onClick = { virtualWhatIfMarks.add(simVal) },
                                        label = { Text("+$simVal", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")) },
                                        shape = PillShape,
                                        modifier = Modifier.defaultMinSize(minHeight = 34.dp)
                                    )
                                }
                                if (virtualWhatIfMarks.isNotEmpty()) {
                                    AssistChip(
                                        onClick = { virtualWhatIfMarks.clear() },
                                        label = { Text("Сброс") },
                                        shape = PillShape,
                                        modifier = Modifier.defaultMinSize(minHeight = 34.dp)
                                    )
                                }
                                if (hasChartData) {
                                    FilterChip(
                                        selected = showWeeklyChart,
                                        onClick = { showWeeklyChart = !showWeeklyChart },
                                        label = { Text("График") },
                                        leadingIcon = {
                                            Icon(Icons.AutoMirrored.Rounded.ShowChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        shape = PillShape,
                                        modifier = Modifier.defaultMinSize(minHeight = 34.dp)
                                    )
                                }
                                val calculatorFallbackSubject = remember(
                                    filteredSubjectSummaries,
                                    visibleSubjectSummaries,
                                    displaySubjectSummaries,
                                    subjectSummaries
                                ) {
                                    filteredSubjectSummaries.firstOrNull { it.marks.isNotEmpty() }
                                        ?: visibleSubjectSummaries.firstOrNull { it.marks.isNotEmpty() }
                                        ?: displaySubjectSummaries.firstOrNull { it.marks.isNotEmpty() }
                                        ?: displaySubjectSummaries.firstOrNull()
                                        ?: subjectSummaries.firstOrNull()
                                }
                                AssistChip(
                                    enabled = calculatorFallbackSubject != null,
                                    onClick = {
                                        calculatorFallbackSubject?.let { viewModel.openMarkCalculator(it) }
                                    },
                                    label = { Text("Калькулятор") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Calculate,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    shape = PillShape,
                                    modifier = Modifier.defaultMinSize(minHeight = 34.dp)
                                )
                                AssistChip(
                                    onClick = { showMarksJournalSheet = true },
                                    label = {
                                        val countSuffix = if (markJournalEvents.isNotEmpty()) " (${markJournalEvents.size})" else ""
                                        Text("История журнала$countSuffix")
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.History,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    shape = PillShape,
                                    modifier = Modifier.defaultMinSize(minHeight = 34.dp)
                                )
                                AssistChip(
                                    onClick = { showTeacherSkipSheet = true },
                                    label = { Text("Учителя и пропуски") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Insights,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    shape = PillShape,
                                    modifier = Modifier.defaultMinSize(minHeight = 34.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            val priorityCount = debtMasterSummary.priorityCount
                            val hasUrgentMasterDots = (debtMasterSummary.expiredPointsTotal > 0 || debtMasterSummary.urgentPointsTotal > 0) && !isAntiStress
                            val masterBg = when {
                                isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
                                hasUrgentMasterDots -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                                priorityCount > 0 -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerLow
                            }
                            val masterFg = when {
                                isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
                                hasUrgentMasterDots -> MaterialTheme.colorScheme.onErrorContainer
                                priorityCount > 0 -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            Surface(
                                onClick = {
                                    debtMasterInitialFilter = if (hasUrgentMasterDots) {
                                        DebtFilterMode.BURNING_POINTS
                                    } else {
                                        DebtFilterMode.ALL_PRIORITY
                                    }
                                    showDebtMasterSheet = true
                                },
                                shape = PillShape,
                                color = masterBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoFixHigh,
                                            contentDescription = null,
                                            tint = masterFg,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Text(
                                            text = "Мастер долгов",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = masterFg
                                        )
                                        if (priorityCount > 0) {
                                            Surface(
                                                shape = CircleShape,
                                                color = masterFg.copy(alpha = 0.16f)
                                            ) {
                                                Text(
                                                    text = "$priorityCount",
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = masterFg
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        val hintText = when {
                                            debtMasterSummary.activePointsTotal > 0 -> "Точек: ${debtMasterSummary.activePointsTotal}"
                                            debtMasterSummary.borderlineCount > 0 -> "На грани: ${debtMasterSummary.borderlineCount}"
                                            priorityCount > 0 -> "План на $priorityCount"
                                            else -> "Всё чисто"
                                        }
                                        Text(
                                            text = hintText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = masterFg.copy(alpha = 0.85f),
                                            maxLines = 1
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = "Открыть Мастер долгов",
                                            tint = masterFg,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            if (urgentBurningDotsCount > 0 && !isAntiStress) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Surface(
                                    onClick = {
                                        debtMasterInitialFilter = DebtFilterMode.BURNING_POINTS
                                        showDebtMasterSheet = true
                                    },
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = "Горящие точки (<= 3 дн.): $urgentBurningDotsCount",
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }

                            AnimatedVisibility(visible = showWeeklyChart && hasChartData) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        ExpressiveChipSegmentedToggle(
                                            items = listOf(GpaChartGranularity.DAILY, GpaChartGranularity.WEEKLY),
                                            selectedItem = chartGranularity,
                                            onItemSelected = { chartGranularity = it },
                                            label = {
                                                when (it) {
                                                    GpaChartGranularity.DAILY -> "По дням"
                                                    GpaChartGranularity.WEEKLY -> "По неделям"
                                                }
                                            }
                                        )
                                    }
                                    if (chartGranularity == GpaChartGranularity.DAILY) {
                                        if (dailyGpaPoints.size >= 2) {
                                            DailyGpaGrowthChart(
                                                points = dailyGpaPoints,
                                                targetThreshold = roundingLimits.five,
                                                isAntiStress = isAntiStress
                                            )
                                        } else {
                                            Surface(
                                                shape = RoundedCornerShape(16.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "Для дневного графика нужно минимум 2 дня с оценками",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(14.dp)
                                                )
                                            }
                                        }
                                    } else {
                                        if (weeklyTrendPoints.size >= 2) {
                                            WeeklyGpaTrendChart(points = weeklyTrendPoints)
                                        } else {
                                            Surface(
                                                shape = RoundedCornerShape(16.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "Для недельного графика нужно минимум 2 учебные недели",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(14.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 1.05. Сравнение периодов (средневзвешенный балл по периодам рядом)
                if (periodComparisonStats.size >= 2) {
                    item(key = "period_comparison_strip") {
                        PeriodComparisonStripCard(
                            items = periodComparisonStats,
                            selectedPeriodId = selectedPeriod.id,
                            showWeightedGpa = showWeightedGpa,
                            isAntiStress = isAntiStress,
                            roundingLimits = roundingLimits,
                            onSelectPeriod = { selectedPeriod = it }
                        )
                    }
                }

                // 1.1. Горящие точки (долги) (#3)
                if (hotPoints.isNotEmpty()) {
                    item(key = "hot_points_banner_card") {
                        HotPointsBannerCard(
                            hotPoints = hotPoints,
                            urgentWithinDays = advSettings.hotPointsDaysBefore,
                            isAntiStress = isAntiStress,
                            onMarkClick = { viewModel.openMarkDetails(it) },
                            onExplainWithAi = explainMarkWithAi,
                        )
                    }
                }

                // 1.15. План спасения оценок (#1)
                item(key = "grade_rescue_plan_card") {
                    GradeRescuePlanCard(
                        items = gradeRescuePlan,
                        targetGpa = gradeRescueTargetGpa,
                        expanded = expandGradeRescueCard,
                        onToggleExpand = { expandGradeRescueCard = !expandGradeRescueCard },
                        onSelectTargetGpa = { chosenGpa ->
                            VibeAdvancedSettingsStore.update(context) { cur ->
                                cur.copy(gradeRescueTargetGpa = chosenGpa)
                            }
                        },
                        onOpenSubjectCalculator = { rescueItem ->
                            val match = displaySubjectSummaries.firstOrNull {
                                (rescueItem.subjectId > 0L && it.subjectId == rescueItem.subjectId) ||
                                    it.subject.equals(rescueItem.subject, ignoreCase = true)
                            }
                            if (match != null) {
                                viewModel.openMarkCalculator(match)
                            }
                        },
                        onAskAiPlan = {
                            val primarySubj = gradeRescuePlan.firstOrNull()?.subject ?: "Учёба"
                            val prompt = GradeRescueAndPointsHelper.buildGradeRescueAiPrompt(
                                items = gradeRescuePlan.take(5),
                                targetGpa = gradeRescueTargetGpa,
                            )
                            viewModel.openExternalAiWithPrompt(prompt = prompt)
                        },
                    )
                }

                // 1.25. Стрик и достижения (сворачиваемая карточка)
                item(key = "study_streak_card") {
                    val unlockedCount = studyStreakSummary.badges.count { it.unlocked }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .cardBackdropBlur(ExpressiveCardShape),
                        shape = ExpressiveCardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandStreakCard = !expandStreakCard }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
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
                                    Icon(
                                        imageVector = Icons.Rounded.LocalFireDepartment,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Стрик и достижения",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${studyStreakSummary.daysWithoutTwos} дн. без «2» • ЦДЗ долгов: ${studyStreakSummary.pendingCdzDebtCount} • $unlockedCount/${studyStreakSummary.badges.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = if (expandStreakCard) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (expandStreakCard) "Свернуть" else "Развернуть",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            AnimatedVisibility(visible = expandStreakCard) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                                Text(
                                                    text = "${studyStreakSummary.daysWithoutTwos} дн.",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                                Text(
                                                    text = "Без двоек",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (studyStreakSummary.pendingCdzDebtCount == 0) {
                                                MaterialTheme.colorScheme.secondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                                Text(
                                                    text = "${studyStreakSummary.pendingCdzDebtCount}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (studyStreakSummary.pendingCdzDebtCount == 0) {
                                                        MaterialTheme.colorScheme.onSecondaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onTertiaryContainer
                                                    }
                                                )
                                                Text(
                                                    text = "Долгов ЦДЗ",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        itemsIndexed(
                                            studyStreakSummary.badges,
                                            key = { idx, badge -> "badge_${idx}_${badge.id}" }
                                        ) { _, badge ->
                                            val chipBg = if (badge.unlocked) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerLow
                                            }
                                            val chipFg = if (badge.unlocked) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                            Surface(
                                                shape = PillShape,
                                                color = chipBg
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (badge.unlocked) Icons.Rounded.Verified else Icons.Rounded.LockOpen,
                                                        contentDescription = null,
                                                        tint = chipFg,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                    Text(
                                                        text = badge.title,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = if (badge.unlocked) FontWeight.Bold else FontWeight.Medium,
                                                        color = chipFg
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 1.35. План на 5 / 4 (симулятор, сворачиваемая карточка)
                item(key = "grade_goal_plan_card") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .cardBackdropBlur(ExpressiveCardShape),
                        shape = ExpressiveCardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandGradeGoalCard = !expandGradeGoalCard }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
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
                                    Icon(
                                        imageVector = Icons.Rounded.Flag,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "План на 5 / 4 (симулятор)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (gradeGoalPlan.isEmpty()) {
                                                "Все предметы уже ≥ ${String.format(java.util.Locale.US, "%.2f", gradeGoalThreshold)}"
                                            } else {
                                                "Подтянуть на $gradeGoalTarget: ${gradeGoalPlan.size} предм. (от самых лёгких)"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = if (expandGradeGoalCard) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (expandGradeGoalCard) "Свернуть" else "Развернуть",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            AnimatedVisibility(visible = expandGradeGoalCard) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ExpressiveChipSegmentedToggle(
                                        items = listOf(5, 4),
                                        selectedItem = gradeGoalTarget,
                                        onItemSelected = { gradeGoalTarget = it },
                                        label = { target ->
                                            val thr = if (target == 5) roundingLimits.five else roundingLimits.four
                                            "Цель $target (≥ ${String.format(java.util.Locale.US, "%.2f", thr)})"
                                        }
                                    )

                                    if (gradeGoalPlan.isEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "Отлично! Все предметы уже соответствуют цели $gradeGoalTarget.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                            )
                                        }
                                    } else {
                                        gradeGoalPlan.take(8).forEach { item ->
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                        Text(
                                                            text = SubjectCustomizationStore.formatDisplayName(
                                                                item.subject,
                                                                subjectCustomization
                                                            ),
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = "${String.format(java.util.Locale.US, "%.2f", item.currentAverage)} → ${String.format(java.util.Locale.US, "%.2f", item.projectedAverage)}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    Surface(
                                                        shape = PillShape,
                                                        color = MaterialTheme.colorScheme.primaryContainer
                                                    ) {
                                                        Text(
                                                            text = "+${item.neededCount} × ${item.targetGrade}",
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 1.5. Компактный прогноз контрольных и проверочных работ
                if (testWorkPredictions.isNotEmpty() || displaySubjectSummaries.isNotEmpty() || homeworkList.isNotEmpty()) {
                    item(key = "test_work_predictor_card") {
                        val visiblePredictions = if (expandTestPredictions) {
                            testWorkPredictions.take(6)
                        } else {
                            testWorkPredictions.take(3)
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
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
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.EventNote,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Прогноз контрольных и проверочных",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (testWorkPredictions.size > 3) {
                                        TextButton(
                                            onClick = { expandTestPredictions = !expandTestPredictions },
                                            shape = PillShape,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Text(
                                                text = if (expandTestPredictions) "Свернуть" else "Ещё (${testWorkPredictions.size - 3})",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                if (visiblePredictions.isEmpty()) {
                                    Text(
                                        text = "По быстрым правилам явных контрольных не найдено — можно запустить глубокую проверку всех ДЗ и оценок через ИИ.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                visiblePredictions.forEach { pred ->
                                    val (badgeBg, badgeFg, riskLabel) = when (pred.riskLevel) {
                                        TestWorkRiskLevel.HIGH -> Triple(
                                            MaterialTheme.colorScheme.errorContainer,
                                            MaterialTheme.colorScheme.onErrorContainer,
                                            "Высокий · ${pred.probabilityPct}%"
                                        )
                                        TestWorkRiskLevel.MEDIUM -> Triple(
                                            MaterialTheme.colorScheme.tertiaryContainer,
                                            MaterialTheme.colorScheme.onTertiaryContainer,
                                            "Средний · ${pred.probabilityPct}%"
                                        )
                                        TestWorkRiskLevel.LOW -> Triple(
                                            MaterialTheme.colorScheme.secondaryContainer,
                                            MaterialTheme.colorScheme.onSecondaryContainer,
                                            "Низкий · ${pred.probabilityPct}%"
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = SubjectCustomizationStore.formatDisplayName(
                                                        pred.subjectName,
                                                        subjectCustomization
                                                    ),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = pred.reason,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Surface(
                                                shape = PillShape,
                                                color = badgeBg
                                            ) {
                                                Text(
                                                    text = riskLabel,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = badgeFg
                                                )
                                            }
                                        }
                                    }
                                }

                                FilledTonalButton(
                                    onClick = {
                                        val prompt = TestWorkPredictor.buildMaxCheckAiPrompt(
                                            subjects = displaySubjectSummaries,
                                            homeworks = homeworkList,
                                            todayIso = todayDateStr,
                                        )
                                        viewModel.openExternalAiWithPrompt(prompt = prompt)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = PillShape,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Скопировать промпт прогноза для внешнего ИИ",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

            }
        }
    }

    if (showForecastDialog) {
        val periodTag = if (selectedPeriod.id == "all") "Весь год" else selectedPeriod.title
        ru.mesh.expressive.ui.components.GradeForecastDialog(
            summary = forecastSummary,
            periodTitle = periodTag,
            onDismiss = { showForecastDialog = false }
        )
    }

    if (showDebtMasterSheet) {
        val periodTag = if (selectedPeriod.id == "all") "Весь год" else selectedPeriod.title
        DebtMasterSheet(
            summary = debtMasterSummary,
            roundingLimits = roundingLimits,
            periodTitle = periodTag,
            isAntiStress = isAntiStress,
            initialFilter = debtMasterInitialFilter,
            onOpenSubjectCalculator = { subject ->
                showDebtMasterSheet = false
                viewModel.openMarkCalculator(subject)
            },
            onOpenPointDetails = { mark ->
                showDebtMasterSheet = false
                viewModel.openMarkDetails(mark)
            },
            onDismiss = { showDebtMasterSheet = false }
        )
    }

    if (showMarksJournalSheet) {
        MarksJournalBottomSheet(
            events = markJournalEvents,
            isAntiStress = isAntiStress,
            onClear = { MarksChangeLogStore.clear(context) },
            onDismiss = { showMarksJournalSheet = false }
        )
    }

    if (showWrappedDialog) {
        ru.mesh.expressive.ui.components.VibeWrappedDialog(
            subjects = displaySubjectSummaries,
            periodLabel = selectedPeriod.title.ifBlank { "Текущий период" },
            onDismiss = { showWrappedDialog = false }
        )
    }

    if (showRouletteSheet) {
        val rouletteCards = remember(displaySubjectSummaries) {
            displaySubjectSummaries
                .flatMap { s -> s.marks.map { m -> ru.mesh.expressive.ui.components.RouletteMarkCard(s.subject, m) } }
                .sortedByDescending { it.mark.date }
        }
        ru.mesh.expressive.ui.components.SpoilerPackRouletteSheet(
            cards = rouletteCards,
            onRefresh = { viewModel.refreshData() },
            onDismiss = { showRouletteSheet = false }
        )
    }

    if (showMeshRadarSheet) {
        val academicClassRanks by viewModel.academicClassRanks.collectAsState()
        ru.mesh.expressive.ui.components.MeshDataIntelligenceSheet(
            subjects = displaySubjectSummaries,
            academicClassRanks = academicClassRanks,
            roundingLimits = roundingLimits,
            showWeightedGpa = showWeightedGpa,
            isAntiStress = isAntiStress,
            onDismiss = { showMeshRadarSheet = false }
        )
    }

    if (showMultiTablesSheet) {
        val academicClassRanks by viewModel.academicClassRanks.collectAsState()
        LaunchedEffect(showMultiTablesSheet) {
            if (academicClassRanks.isEmpty()) {
                viewModel.refreshRatingOnly(force = false)
            }
        }
        ru.mesh.expressive.ui.components.MultiTableAnalyticsSheet(
            subjects = displaySubjectSummaries,
            academicClassRanks = academicClassRanks,
            roundingLimits = roundingLimits,
            showWeightedGpa = showWeightedGpa,
            onLoadClassRanks = { viewModel.refreshRatingOnly(force = true) },
            onDismiss = { showMultiTablesSheet = false }
        )
    }

    if (showTeacherSkipSheet) {
        TeacherAndSkipAnalyticsSheet(
            subjectSummaries = displaySubjectSummaries,
            attendance = attendance,
            weekSchedule = weekSchedule,
            selectedPeriod = selectedPeriod,
            studyPeriodMode = studyPeriodMode,
            roundingLimits = roundingLimits,
            showWeightedGpa = showWeightedGpa,
            todayDateIso = todayDateStr,
            onDismiss = { showTeacherSkipSheet = false }
        )
    }

    if (showGpaInfoDialog) {
        AlertDialog(
            onDismissRequest = { showGpaInfoDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = "Обновление данных МЭШ",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Локальный расчёт",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (localGpa > 0.0) {
                            "Мелкий балл сверху (${String.format(java.util.Locale.US, "%.2f", localGpa)}) рассчитывается локально по выставленным оценкам за выбранный период в реальном времени."
                        } else {
                            "Мелкий балл сверху рассчитывается локально по выставленным оценкам за выбранный период в реальном времени."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Text(
                        text = "Основной средний балл и рейтинг учащегося подтягиваются напрямую с серверов МЭШ.\n\nИз-за особенностей инфраструктуры МЭШ эти данные обновляются централизованно достаточно редко и нестабильно (как правило, один раз в сутки ночью). Свежие оценки, выставленные учителями в течение дня, учитываются сервером с задержкой.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showGpaInfoDialog = false },
                    shape = PillShape
                ) {
                    Text("Понятно")
                }
            },
            shape = ExpressiveCardShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
        )
    }

    miniQuizTargetSubject?.let { targetSubj ->
        MiniQuizTopicDialog(
            subject = targetSubj,
            homeworkTopics = remember(homeworkList, targetSubj) {
                homeworkList
                    .filter { it.subject.equals(targetSubj, ignoreCase = true) }
                    .map { it.description.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(6)
            },
            onDismiss = { miniQuizTargetSubject = null },
            onStartQuiz = { chosenTopic ->
                miniQuizTargetSubject = null
                val prompt = ru.mesh.expressive.util.StudentToolsHelper.buildMiniQuizPrompt(
                    subject = targetSubj,
                    topic = chosenTopic
                )
                viewModel.openExternalAiWithPrompt(prompt = prompt)
            }
        )
    }
}



/**
 * Селектор учебных периодов (четвертей/семестров)
 * на базе официальной спецификации Material 3 Connected Button Groups (https://m3.material.io/components/button-groups/overview)
 */
@Composable
fun StudyPeriodSelectorRow(
    periods: List<StudyPeriodOption>,
    selectedPeriod: StudyPeriodOption,
    onPeriodSelected: (StudyPeriodOption) -> Unit,
    modifier: Modifier = Modifier
) {
    M3ConnectedButtonGroup(
        items = periods,
        selectedItem = selectedPeriod,
        onItemSelected = onPeriodSelected,
        label = { it.title },
        showCheckmark = true,
        showIndicatorDot = { it.isCurrent },
        scrollable = true,
        modifier = modifier
    )
}

private data class PeriodComparisonUiItem(
    val period: StudyPeriodOption,
    val average: Double,
    val subjectsWithMarks: Int
)

@Composable
private fun PeriodComparisonStripCard(
    items: List<PeriodComparisonUiItem>,
    selectedPeriodId: String,
    showWeightedGpa: Boolean,
    isAntiStress: Boolean,
    roundingLimits: ru.mesh.expressive.data.model.RoundingLimits,
    onSelectPeriod: (StudyPeriodOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        border = BorderStroke(
            0.75.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Сравнение периодов",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = if (showWeightedGpa) "Взвеш." else "Арифм.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(
                    items = items,
                    key = { index, item -> "period_cmp_${index}_${item.period.id}" }
                ) { index, item ->
                    val isSelected = item.period.id == selectedPeriodId
                    val prevWithAvg = items.take(index).lastOrNull { it.average > 0.0 }
                    val delta = if (item.average > 0.0 && prevWithAvg != null) {
                        item.average - prevWithAvg.average
                    } else {
                        null
                    }
                    val scoreColor = when {
                        item.average <= 0.0 -> MaterialTheme.colorScheme.onSurfaceVariant
                        isAntiStress -> MaterialTheme.colorScheme.onSurface
                        item.average >= roundingLimits.five -> if (isDark) ScoreGreenDark else ScoreGreenLight
                        item.average >= roundingLimits.four -> if (isDark) ScoreBlueDark else ScoreBlueLight
                        item.average >= roundingLimits.three -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
                        else -> if (isDark) ScoreRedDark else ScoreRedLight
                    }
                    val tileBg = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                    val tileBorder = if (isSelected) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                    } else {
                        BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    }

                    Surface(
                        onClick = { onSelectPeriod(item.period) },
                        shape = RoundedCornerShape(16.dp),
                        color = tileBg,
                        border = tileBorder,
                        modifier = Modifier.widthIn(min = 96.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = item.period.shortTitle.ifBlank { item.period.title },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (item.average > 0.0) {
                                    String.format(java.util.Locale.US, "%.2f", item.average)
                                } else {
                                    "—"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFeatureSettings = "tnum",
                                    letterSpacing = (-0.4).sp
                                ),
                                fontWeight = FontWeight.ExtraBold,
                                color = scoreColor,
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.MARKS,
                                    shape = RoundedCornerShape(6.dp),
                                    blurRadius = 8.dp
                                )
                            )
                            if (delta != null && kotlin.math.abs(delta) >= 0.005) {
                                val up = delta > 0.0
                                val deltaColor = when {
                                    isAntiStress -> MaterialTheme.colorScheme.onSurfaceVariant
                                    up -> if (isDark) ScoreGreenDark else ScoreGreenLight
                                    else -> MaterialTheme.colorScheme.error
                                }
                                Text(
                                    text = if (up) {
                                        "+${String.format(java.util.Locale.US, "%.2f", delta)} ↑"
                                    } else {
                                        "${String.format(java.util.Locale.US, "%.2f", delta)} ↓"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = deltaColor,
                                    maxLines = 1
                                )
                            } else {
                                Text(
                                    text = if (item.subjectsWithMarks > 0) {
                                        "${item.subjectsWithMarks} предм."
                                    } else {
                                        "Нет оц."
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                    maxLines = 1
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
fun FixableMarksGroupCard(
    fixableMarks: List<MarkItem>,
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    onMarkClick: ((MarkItem) -> Unit)? = null,
    onExplainWithAi: ((MarkItem) -> Unit)? = null
) {
    var isExpanded by remember { mutableStateOf(true) }
    val arrowRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 600f),
        label = "fixable_arrow_rotation"
    )

    val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current
    val cardBg = if (isDark) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val itemBg = if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface
    val redContent = if (isDark) Color(0xFFFF7C83) else Color(0xFFC62828)
    val redPillBg = if (isDark) Color(0xFFE94255).copy(alpha = 0.22f) else Color(0xFFFFEBEE)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = cardBg
        ),
        border = BorderStroke(1.dp, redContent.copy(alpha = if (isDark) 0.3f else 0.2f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { isExpanded = !isExpanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.PriorityHigh,
                        contentDescription = null,
                        tint = redContent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Можно исправить",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = PillShape,
                        color = redPillBg
                    ) {
                        Text(
                            text = formatMarksCountRu(fixableMarks.size),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = redContent
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    ExpressiveIconButton(tooltipText = if (isExpanded) "Свернуть подробности" else "Развернуть подробности", onClick = { isExpanded = !isExpanded },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (isExpanded) "Свернуть" else "Развернуть",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.rotate(arrowRotation)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    fixableMarks.forEach { mark ->
                        val formattedPointDate = if (!mark.pointDate.isNullOrBlank()) ru.mesh.expressive.util.DateUtils.formatPointDate(mark.pointDate) else null
                        val markRelativeDate = ru.mesh.expressive.util.DateUtils.formatRelativeDate(mark.date)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(itemBg)
                                .then(if (onMarkClick != null) Modifier.clickable { onMarkClick(mark) } else Modifier)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = SubjectCustomizationStore.formatDisplayName(
                                        mark.subject,
                                        subjectCustomization
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (mark.topic.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = mark.topic,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val pointBadgeBg = if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0)
                                    val pointBadgeFg = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
                                    val pointBadgeText = if (!formattedPointDate.isNullOrBlank()) "Точка до $formattedPointDate" else "Точка"
                                    Surface(
                                        shape = PillShape,
                                        color = pointBadgeBg
                                    ) {
                                        Text(
                                            text = pointBadgeText,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = pointBadgeFg
                                        )
                                    }
                                    if (markRelativeDate.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = markRelativeDate,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (mark.weight > 1.0 && mark.weight != 2.0) {
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        modifier = Modifier.padding(end = 8.dp)
                                    ) {
                                        Text(
                                            text = "×${mark.weight}",
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }

                                ExpressiveMarkPlaque(
                                    mark = mark,
                                    size = 40.dp,
                                    fontSize = 16.sp,
                                    cornerRadius = 12.dp,
                                    onClick = if (onMarkClick != null) { { onMarkClick(mark) } } else null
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
fun DateMarksGroupCard(
    date: String,
    marks: List<MarkItem>,
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    onMarkClick: ((MarkItem) -> Unit)? = null,
    onExplainWithAi: ((MarkItem) -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        border = BorderStroke(
            0.75.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = ru.mesh.expressive.util.DateUtils.formatRelativeDate(date),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = formatMarksCountRu(marks.size),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                marks.forEach { mark ->
                    val isPoint = mark.isPoint || !mark.pointDate.isNullOrBlank() || mark.rawValue.endsWith(".") || mark.rawValue == "."
                    val isExpired = mark.isPointExpired
                    val formattedPointDate = if (isPoint && !mark.pointDate.isNullOrBlank()) ru.mesh.expressive.util.DateUtils.formatPointDate(mark.pointDate) else null
                    val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .then(if (onMarkClick != null) Modifier.clickable { onMarkClick(mark) } else Modifier)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = SubjectCustomizationStore.formatDisplayName(
                                        mark.subject,
                                        subjectCustomization
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (mark.isExam) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            text = "КР",
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                            if (mark.topic.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = mark.topic,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                            if (isPoint) {
                                Spacer(modifier = Modifier.height(4.dp))
                                val badgeBg = if (isExpired) {
                                    if (isDark) Color(0xFF3E1E22) else Color(0xFFFFEBEE)
                                } else {
                                    if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0)
                                }
                                val badgeFg = if (isExpired) {
                                    if (isDark) Color(0xFFFF7C83) else Color(0xFFC62828)
                                } else {
                                    if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
                                }
                                val badgeText = when {
                                    isExpired -> "Точка истекла"
                                    !formattedPointDate.isNullOrBlank() -> "Точка до $formattedPointDate"
                                    else -> "Точка"
                                }
                                Surface(
                                    shape = PillShape,
                                    color = badgeBg
                                ) {
                                    Text(
                                        text = badgeText,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = badgeFg
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!mark.comment.isNullOrBlank()) {
                                MarkCommentIndicator(modifier = Modifier.padding(end = 8.dp))
                            }
                            if (mark.weight > 1.0 && mark.weight != 2.0) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    modifier = Modifier.padding(end = 8.dp)
                                ) {
                                    Text(
                                        text = "×${mark.weight}",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }

                            // Expressive M3 Plaque с пружинным откликом и суперскриптом веса
                            ExpressiveMarkPlaque(
                                mark = mark,
                                size = 40.dp,
                                fontSize = 16.sp,
                                cornerRadius = 12.dp,
                                onClick = if (onMarkClick != null) { { onMarkClick(mark) } } else null
                            )
                        }
                    }
                }
            }
        }
    }
}

fun getAttestationColors(value: String?, isDark: Boolean): Pair<Color, Color> {
    val clean = value?.trim()?.uppercase()?.replace('Ё', 'Е') ?: return (Color.Transparent to Color.Unspecified)
    val num = clean.toIntOrNull()
    return when {
        clean in listOf("5", "А", "З", "ЗАЧ", "ЗАЧ.", "ЗАЧЕТ", "ЗАЧТЕНО", "АТТЕСТОВАН", "АТТЕСТОВАНА", "АТТ", "АТТ.") || (num != null && num >= 5) ->
            (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to (if (isDark) ScoreGreenDark else ScoreGreenLight)
        clean == "4" || (num == 4) ->
            (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to (if (isDark) ScoreBlueDark else ScoreBlueLight)
        clean == "3" || (num == 3) ->
            (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
        clean in listOf("2", "1", "Н/А", "Н/З", "НЗ", "НЕЗАЧ", "НЕЗАЧ.", "НЕАТТЕСТОВАН", "НЕЗАЧЕТ", "НЕ ЗАЧЕТ", "НЕ АТТЕСТОВАН", "НЕ ЗАЧТЕНО") || (num != null && num <= 2) ->
            (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to (if (isDark) ScoreRedDark else ScoreRedLight)
        clean in listOf("ОСВ", "ОСВОБОЖДЕН", "ОСВОБОЖДЕНА", "ОСВ.") ->
            (if (isDark) Color(0xFF33383F) else Color(0xFFE0E3E8)) to (if (isDark) Color(0xFFB0B8C4) else Color(0xFF5A606A))
        else ->
            (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to (if (isDark) ScoreBlueDark else ScoreBlueLight)
    }
}

@Composable
fun SubjectMarksCard(
    subjectSummary: SubjectSummary,
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    displaySubjectName: String = subjectSummary.subject,
    selectedPeriod: StudyPeriodOption? = null,
    showWeightedGpa: Boolean = true,
    antiStressMode: Boolean = false,
    roundingLimits: ru.mesh.expressive.data.model.RoundingLimits = ru.mesh.expressive.data.model.RoundingLimits(),
    classRanks: List<ru.mesh.expressive.data.model.AcademicClassRankItem> = emptyList(),
    isClassStatsLoading: Boolean = false,
    onRequestClassStats: ((Long, String) -> Unit)? = null,
    forceExpanded: Boolean = false,
    isHighlighted: Boolean = false,
    todayDateIso: String = java.time.LocalDate.now().toString(),
    weekSchedule: Map<String, List<ru.mesh.expressive.data.model.LessonScheduleItem>> = emptyMap(),
    showRemainingLessonsHint: Boolean = false,
    onStartMiniQuiz: (() -> Unit)? = null,
    compactGrid: Boolean = true,
    onToggleCompactGrid: (() -> Unit)? = null,
    onOpenSubjectRating: (() -> Unit)? = null,
    onOpenCalculator: () -> Unit,
    onMarkClick: ((MarkItem) -> Unit)? = null,
    onExplainWithAi: ((MarkItem) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var isExpanded by remember { mutableStateOf(forceExpanded) }
    val noteContext = LocalContext.current
    val studyNotesMap by ru.mesh.expressive.util.StudyNotesStore.state.collectAsState()
    LaunchedEffect(noteContext) {
        ru.mesh.expressive.util.StudyNotesStore.ensureLoaded(noteContext)
    }
    val subjectNoteText = ru.mesh.expressive.util.StudyNotesStore.getNoteFromMap(
        studyNotesMap,
        ru.mesh.expressive.util.StudyNoteScope.SUBJECT,
        subjectSummary.subject
    )
    val hasSubjectNote = subjectNoteText.isNotBlank()
    var showSubjectNoteDialog by remember { mutableStateOf(false) }
    var subjectNoteDraft by remember { mutableStateOf("") }
    LaunchedEffect(forceExpanded) {
        if (forceExpanded) {
            isExpanded = true
        }
    }
    LaunchedEffect(isExpanded, subjectSummary.subjectId) {
        if (isExpanded && subjectSummary.subjectId > 0L) {
            onRequestClassStats?.invoke(subjectSummary.subjectId, subjectSummary.subject)
        }
    }

    val effAvg = subjectSummary.getEffectiveAverage(showWeightedGpa)
    val validMarks = subjectSummary.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
    val localAvg = if (validMarks.isNotEmpty()) {
        if (showWeightedGpa) {
            val wSum = validMarks.sumOf { it.effectiveValue * it.weight }
            val wTotal = validMarks.sumOf { it.weight }
            if (wTotal > 0.0) wSum / wTotal else 0.0
        } else {
            validMarks.map { it.effectiveValue }.average()
        }
    } else 0.0
    val hasFinalMark = !subjectSummary.finalMark.isNullOrBlank()
    val finalVal = subjectSummary.finalMark.orEmpty()

    val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current

                    val markColor = when {
                        antiStressMode -> MaterialTheme.colorScheme.onSecondaryContainer
                        effAvg <= 0.0 -> MaterialTheme.colorScheme.onSurfaceVariant
                        effAvg >= roundingLimits.five -> if (isDark) ScoreGreenDark else ScoreGreenLight
                        effAvg >= roundingLimits.four -> if (isDark) ScoreBlueDark else ScoreBlueLight
                        effAvg >= roundingLimits.three -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
                        else -> if (isDark) ScoreRedDark else ScoreRedLight
                    }

                    val markBgColor = when {
                        antiStressMode -> MaterialTheme.colorScheme.secondaryContainer
                        effAvg <= 0.0 -> MaterialTheme.colorScheme.surfaceVariant
                        effAvg >= roundingLimits.five -> if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
                        effAvg >= roundingLimits.four -> if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight
                        effAvg >= roundingLimits.three -> if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                        else -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                    }

    val (finalBgColor, finalFgColor) = getAttestationColors(finalVal, isDark)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .searchHighlight(isHighlighted, cornerRadius = 20.dp)
            .cardBackdropBlur(ExpressiveCardShape)
            .clip(ExpressiveCardShape)
            .clickable { isExpanded = !isExpanded },
        shape = ExpressiveCardShape,
        border = BorderStroke(
            0.75.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SubjectExpressiveIconBadge(
                        subjectName = subjectSummary.subject,
                        state = subjectCustomization,
                        size = 36.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        val badgeShowsEmojiOnly = remember(subjectSummary.subject, subjectCustomization) {
                            val key = SubjectCustomizationStore.normalizeKey(subjectSummary.subject)
                            !subjectCustomization.customEmojis[key].isNullOrBlank() &&
                                subjectCustomization.customIconIds[key].isNullOrBlank()
                        }
                        val cardTitle = if (badgeShowsEmojiOnly) {
                            SubjectCustomizationStore.formatNameWithoutEmoji(
                                subjectSummary.subject,
                                subjectCustomization
                            )
                        } else {
                            displaySubjectName
                        }
                        Text(
                            text = cardTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val predictedMark = ru.mesh.expressive.util.GradeForecastHelper.predictedGradeForAverage(effAvg, roundingLimits)
                        val nextThreshold = ru.mesh.expressive.util.GradeForecastHelper.nextGradeThreshold(predictedMark, roundingLimits)
                        val gapToNext = nextThreshold?.let { (it - effAvg).coerceAtLeast(0.0) }
                        val finalMarkLabel = remember(selectedPeriod) {
                            val t = selectedPeriod?.title?.lowercase().orEmpty()
                            val id = selectedPeriod?.id?.lowercase().orEmpty()
                            when {
                                id == "all" || t.contains("год") || t.contains("весь") -> "Годовая оценка выставлена"
                                t.contains("па") || t.contains("аттест") || t.contains("итог") || t.contains("экз") -> "Итоговая оценка выставлена"
                                t.contains("полугод") || t.contains("семестр") -> "Полугодовая оценка выставлена"
                                t.contains("триместр") -> "Триместровая оценка выставлена"
                                t.contains("модул") -> "Модульная оценка выставлена"
                                t.contains("четверт") -> "Четвертная оценка выставлена"
                                else -> "Итоговая оценка выставлена"
                            }
                        }
                        val subtitleText = when {
                            hasFinalMark -> "${subjectSummary.marks.size} оценок • $finalMarkLabel"
                            effAvg > 0.0 && gapToNext != null && gapToNext <= 0.15 -> {
                                val gapStr = String.format(java.util.Locale.US, "+%.2f", gapToNext)
                                "${subjectSummary.marks.size} оценок • Прогноз: $predictedMark ($gapStr до ${predictedMark + 1})"
                            }
                            effAvg > 0.0 -> "${subjectSummary.marks.size} оценок • Прогноз: $predictedMark"
                            subjectSummary.marks.isNotEmpty() -> "${subjectSummary.marks.size} оценок • Без ср. балла"
                            else -> "Оценок пока нет"
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.MARKS,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 8.dp
                            )
                        )
                        val uiMotionStyle by ru.mesh.expressive.data.local.UiMotionStyleStore.state.collectAsState()
                        val daysSinceLastMark = remember(subjectSummary.marks, todayDateIso) {
                            ru.mesh.expressive.util.StudentToolsHelper.computeDaysSinceLastMark(subjectSummary, todayDateIso)
                        }
                        val sniperBadge = remember(
                            subjectSummary.marks,
                            showWeightedGpa,
                            roundingLimits,
                            hasFinalMark,
                            uiMotionStyle.showMarkSniperBadges
                        ) {
                            if (hasFinalMark || !uiMotionStyle.showMarkSniperBadges) {
                                null
                            } else {
                                ru.mesh.expressive.feature.marks.MarkSniperHelper.compute(
                                    marks = subjectSummary.marks,
                                    showWeighted = showWeightedGpa,
                                    limit5 = roundingLimits.five,
                                    limit4 = roundingLimits.four,
                                    limit3 = roundingLimits.three
                                )
                            }
                        }
                        if ((daysSinceLastMark != null && daysSinceLastMark >= 14) || sniperBadge != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (sniperBadge != null) {
                                    val (sniperBg, sniperFg) = when (sniperBadge.kind) {
                                        ru.mesh.expressive.feature.marks.MarkSniperKind.UPGRADE_CLOSE ->
                                            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                                        ru.mesh.expressive.feature.marks.MarkSniperKind.RISK_DROP ->
                                            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                                        ru.mesh.expressive.feature.marks.MarkSniperKind.SAFE_MARGIN ->
                                            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                    Surface(
                                        shape = PillShape,
                                        color = sniperBg
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.TrackChanges,
                                                contentDescription = null,
                                                tint = sniperFg,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = sniperBadge.text,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = sniperFg,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (daysSinceLastMark != null && daysSinceLastMark >= 14) {
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.tertiaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Schedule,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = "Давно не спрашивали (${daysSinceLastMark} дн.)",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = {
                            subjectNoteDraft = subjectNoteText
                            showSubjectNoteDialog = true
                        },
                        shape = CircleShape,
                        color = if (hasSubjectNote) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
                        },
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (hasSubjectNote) Icons.AutoMirrored.Rounded.StickyNote2 else Icons.Rounded.EditNote,
                                contentDescription = "Заметка к предмету",
                                tint = if (hasSubjectNote) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    if (hasFinalMark) {
                        // Механика итоговой аттестационной оценки с иконкой Verified
                        Surface(
                            shape = PillShape,
                            color = finalBgColor,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .privacyCategoryBlur(
                                    category = PrivacyMaskCategory.MARKS,
                                    shape = PillShape,
                                    blurRadius = 9.dp
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = finalFgColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Итог: $finalVal",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = finalFgColor
                                )
                            }
                        }

                        if (effAvg > 0.0) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .privacyCategoryBlur(
                                        category = PrivacyMaskCategory.MARKS,
                                        shape = PillShape,
                                        blurRadius = 9.dp
                                    )
                            ) {
                                if (localAvg > 0.0) {
                                    Text(
                                        text = String.format(java.util.Locale.US, "%.2f", localAvg),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    )
                                }
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = String.format(java.util.Locale.US, "%.2f", effAvg),
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        // Текущий средний балл + локально рассчитанный балл сверху
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .privacyCategoryBlur(
                                    category = PrivacyMaskCategory.MARKS,
                                    shape = PillShape,
                                    blurRadius = 9.dp
                                )
                        ) {
                            if (localAvg > 0.0) {
                                Text(
                                    text = String.format(java.util.Locale.US, "%.2f", localAvg),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            }
                            Surface(
                                shape = PillShape,
                                color = markBgColor
                            ) {
                                Text(
                                    text = if (effAvg > 0.0) String.format(java.util.Locale.US, "%.2f", effAvg) else "—",
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFeatureSettings = "tnum",
                                        letterSpacing = (-0.3).sp
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = markColor
                                )
                            }
                        }
                    }

                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = onOpenCalculator,
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Calculate,
                                contentDescription = "Калькулятор оценок",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Калькулятор",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (onOpenSubjectRating != null) {
                        Surface(
                            onClick = onOpenSubjectRating,
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EmojiEvents,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Рейтинг по предмету",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (onToggleCompactGrid != null) {
                    Surface(
                        onClick = onToggleCompactGrid,
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (compactGrid) Icons.Rounded.GridView else Icons.Rounded.ViewAgenda,
                                contentDescription = "Переключить вид оценок",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (compactGrid) "Компактно" else "Плитки",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Симулятор итоговой контрольной (Power Planner style, v5.7.0)
            if (!hasFinalMark && subjectSummary.marks.isNotEmpty()) {
                var simWeight by remember(subjectSummary.subject) { mutableDoubleStateOf(2.0) }
                val simOutcomes = remember(subjectSummary.marks, simWeight, showWeightedGpa, roundingLimits) {
                    ru.mesh.expressive.feature.marks.ExamImpactSimulator.simulate(
                        marks = subjectSummary.marks,
                        weight = simWeight,
                        showWeighted = showWeightedGpa,
                        limit5 = roundingLimits.five,
                        limit4 = roundingLimits.four,
                        limit3 = roundingLimits.three
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Симулятор контрольной",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(1.0, 2.0, 3.0).forEach { w ->
                                    val selected = simWeight == w
                                    Surface(
                                        onClick = { simWeight = w },
                                        shape = PillShape,
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHighest
                                    ) {
                                        Text(
                                            text = "×${w.toInt()}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            simOutcomes.forEach { out ->
                                val chipBg = when (out.predictedGrade) {
                                    5 -> if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
                                    4 -> if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight
                                    3 -> if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                                    else -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                                }
                                val chipFg = when (out.predictedGrade) {
                                    5 -> if (isDark) ScoreGreenDark else ScoreGreenLight
                                    4 -> if (isDark) ScoreBlueDark else ScoreBlueLight
                                    3 -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
                                    else -> if (isDark) ScoreRedDark else ScoreRedLight
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = chipBg,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = "Если ${out.hypotheticalMark}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = chipFg
                                        )
                                        Text(
                                            text = String.format(java.util.Locale.US, "%.2f", out.newAverage),
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.ExtraBold,
                                            color = chipFg
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // #9: Цена оценки (5 / 4 / 3 / 2)
            val priceDeltas = remember(subjectSummary.marks, showWeightedGpa) {
                ru.mesh.expressive.util.StudentToolsHelper.computeMarkPriceDeltas(
                    marks = subjectSummary.marks,
                    showWeighted = showWeightedGpa
                )
            }
            if (priceDeltas != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Цена оценки:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val pairs = listOf(
                                Triple("5", priceDeltas.formatDelta(priceDeltas.delta5), if (isDark) ScoreGreenDark else ScoreGreenLight),
                                Triple("4", priceDeltas.formatDelta(priceDeltas.delta4), if (isDark) ScoreBlueDark else ScoreBlueLight),
                                Triple("3", priceDeltas.formatDelta(priceDeltas.delta3), if (isDark) ScoreOrangeDark else ScoreOrangeLight),
                                Triple("2", priceDeltas.formatDelta(priceDeltas.delta2), if (isDark) ScoreRedDark else ScoreRedLight)
                            )
                            pairs.forEach { (gradeLabel, deltaStr, tintColor) ->
                                Text(
                                    text = "$gradeLabel:$deltaStr",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = if (antiStressMode) MaterialTheme.colorScheme.onSurface else tintColor
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(12.dp))

                    // #2: Умный «Удержитель оценки» (запас прочности + симулятор контрольной ×2)
                    val gradeSafety = remember(subjectSummary, showWeightedGpa, roundingLimits) {
                        GradeKeeperHelper.computeGradeSafety(
                            subject = subjectSummary,
                            showWeighted = showWeightedGpa,
                            thresholdFive = roundingLimits.five,
                            thresholdFour = roundingLimits.four,
                            thresholdThree = roundingLimits.three
                        )
                    }
                    if (gradeSafety != null) {
                        GradeKeeperCompactCard(
                            report = gradeSafety,
                            showWeighted = showWeightedGpa,
                            antiStressMode = antiStressMode,
                            isDark = isDark
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    if (showRemainingLessonsHint && selectedPeriod != null && selectedPeriod.endDate.isNotBlank()) {
                        val remainingHint = remember(
                            subjectSummary,
                            showWeightedGpa,
                            weekSchedule,
                            todayDateIso,
                            selectedPeriod.endDate,
                            roundingLimits,
                        ) {
                            GradeKeeperHelper.computeRemainingLessonsGoalHint(
                                subject = subjectSummary,
                                showWeighted = showWeightedGpa,
                                weekSchedule = weekSchedule,
                                todayIso = todayDateIso,
                                periodEndIso = selectedPeriod.endDate,
                                thresholdFive = roundingLimits.five,
                                thresholdFour = roundingLimits.four,
                                thresholdThree = roundingLimits.three,
                            )
                        }
                        if (remainingHint != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.EventAvailable,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        text = remainingHint.summaryText,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "История оценок",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(end = 8.dp)
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (onStartMiniQuiz != null) {
                                TextButton(
                                    onClick = onStartMiniQuiz,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "Мини-тест 3 мин",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            TextButton(
                                onClick = onOpenCalculator,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Калькулятор",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val sortedSubjectMarks = remember(subjectSummary.marks) {
                            subjectSummary.marks.sortedWith(
                                compareByDescending<MarkItem> { it.isPoint || !it.pointDate.isNullOrBlank() || it.rawValue.endsWith(".") }
                                    .thenByDescending { it.createdAt ?: it.date }
                            )
                        }
                        if (compactGrid) {
                            sortedSubjectMarks.chunked(5).forEach { rowMarks ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    rowMarks.forEach { mark ->
                                        Box(
                                            modifier = Modifier.weight(1f),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box {
                                                val ctxSpoiler = LocalContext.current
                                                val spState by ru.mesh.expressive.data.local.MarkSpoilerStore.state.collectAsState()
                                                val isHiddenSpoiler = ru.mesh.expressive.data.local.MarkSpoilerStore.shouldHideMark(spState, mark)
                                                ru.mesh.expressive.ui.components.MarkSpoilerWrapper(
                                                    hidden = isHiddenSpoiler,
                                                    animation = spState.animation,
                                                    markValue = mark.effectiveValue,
                                                    badgeSize = 46.dp,
                                                    onReveal = {
                                                        ru.mesh.expressive.data.local.MarkSpoilerStore.reveal(
                                                            ctxSpoiler,
                                                            ru.mesh.expressive.data.local.MarkSpoilerStore.canonicalKey(mark)
                                                        )
                                                    }
                                                ) {
                                                    ExpressiveMarkPlaque(
                                                        mark = mark,
                                                        size = 46.dp,
                                                        fontSize = 16.sp,
                                                        cornerRadius = 13.dp,
                                                        onClick = if (onMarkClick != null) { { onMarkClick(mark) } } else null
                                                    )
                                                }
                                                if (!mark.comment.isNullOrBlank()) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .offset(x = 2.dp, y = (-2).dp)
                                                            .size(8.dp)
                                                            .clip(CircleShape)
                                                            .background(MaterialTheme.colorScheme.primary)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    repeat(5 - rowMarks.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            sortedSubjectMarks.forEach { mark ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .then(if (onMarkClick != null) Modifier.clickable { onMarkClick(mark) } else Modifier)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                val isPoint = mark.isPoint || !mark.pointDate.isNullOrBlank() || mark.rawValue.endsWith(".") || mark.rawValue == "."
                                val isExpired = mark.isPointExpired
                                val formattedPointDate = if (isPoint && !mark.pointDate.isNullOrBlank()) ru.mesh.expressive.util.DateUtils.formatPointDate(mark.pointDate) else null

                                val redPillBg = if (isDark) Color(0xFFE94255).copy(alpha = 0.22f) else Color(0xFFFFEBEE)
                                val redContent = if (isDark) Color(0xFFFF7C83) else Color(0xFFC62828)

                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = mark.topic.ifBlank { if (mark.isExam) "Контрольная работа" else "Оценка за урок" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    val markTimeStr = if (!mark.createdAt.isNullOrBlank()) ru.mesh.expressive.util.DateUtils.formatRelativeDateTime(mark.createdAt) else ru.mesh.expressive.util.DateUtils.formatRelativeDate(mark.date)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isPoint) {
                                            val ptBg = if (isExpired) redPillBg else (if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0))
                                            val ptFg = if (isExpired) redContent else (if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100))
                                            val ptText = when {
                                                isExpired -> "Точка истекла"
                                                !formattedPointDate.isNullOrBlank() -> "Точка до $formattedPointDate"
                                                else -> "Точка"
                                            }
                                            Surface(
                                                shape = PillShape,
                                                color = ptBg,
                                                modifier = Modifier.padding(end = 6.dp)
                                            ) {
                                                Text(
                                                    text = ptText,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ptFg
                                                )
                                            }
                                        }
                                        Text(
                                            text = "$markTimeStr${if (mark.weight > 1.0) " • Вес ${mark.weight}" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!mark.comment.isNullOrBlank()) {
                                        MarkCommentIndicator(modifier = Modifier.padding(end = 8.dp))
                                    }
                                    val ctxSpoilerRow = LocalContext.current
                                    val spStateRow by ru.mesh.expressive.data.local.MarkSpoilerStore.state.collectAsState()
                                    val isHiddenRow = ru.mesh.expressive.data.local.MarkSpoilerStore.shouldHideMark(spStateRow, mark)
                                    ru.mesh.expressive.ui.components.MarkSpoilerWrapper(
                                        hidden = isHiddenRow,
                                        animation = spStateRow.animation,
                                        markValue = mark.effectiveValue,
                                        badgeSize = 36.dp,
                                        onReveal = {
                                            ru.mesh.expressive.data.local.MarkSpoilerStore.reveal(
                                                ctxSpoilerRow,
                                                ru.mesh.expressive.data.local.MarkSpoilerStore.canonicalKey(mark)
                                            )
                                        }
                                    ) {
                                        ExpressiveMarkPlaque(
                                            mark = mark,
                                            size = 36.dp,
                                            fontSize = 15.sp,
                                            cornerRadius = 10.dp,
                                            onClick = if (onMarkClick != null) { { onMarkClick(mark) } } else null
                                        )
                                    }
                                }
                            }
                        }
                        }
                    }

                    // Диаграмма статистики класса по предмету (как в МЭШ)
                    if (isClassStatsLoading) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Загружаем статистику класса по предмету...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (classRanks.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        SubjectClassDistributionDiagram(
                            ranks = classRanks,
                            mySubjectAverage = effAvg,
                            roundingLimits = roundingLimits,
                            isDark = isDark
                        )
                    }
                }
            }
        }
    }

    if (showSubjectNoteDialog) {
        AlertDialog(
            onDismissRequest = { showSubjectNoteDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.StickyNote2,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = "Заметка: ${subjectSummary.subject}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Офлайн-шпаргалка по предмету: формулы, требования учителя, график пересдач.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = subjectNoteDraft,
                        onValueChange = { subjectNoteDraft = it },
                        placeholder = { Text("Например: пересдача по четвергам в 15:00, каб. 204...") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        ru.mesh.expressive.util.StudyNotesStore.saveNote(
                            context = noteContext,
                            scope = ru.mesh.expressive.util.StudyNoteScope.SUBJECT,
                            identifier = subjectSummary.subject,
                            text = subjectNoteDraft
                        )
                        showSubjectNoteDialog = false
                    }
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasSubjectNote) {
                        TextButton(
                            onClick = {
                                ru.mesh.expressive.util.StudyNotesStore.deleteNote(
                                    context = noteContext,
                                    scope = ru.mesh.expressive.util.StudyNoteScope.SUBJECT,
                                    identifier = subjectSummary.subject
                                )
                                showSubjectNoteDialog = false
                            }
                        ) {
                            Text("Удалить", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { showSubjectNoteDialog = false }) {
                        Text("Отмена")
                    }
                }
            }
        )
    }
}

@Composable
private fun SubjectClassDistributionDiagram(
    ranks: List<ru.mesh.expressive.data.model.AcademicClassRankItem>,
    mySubjectAverage: Double,
    roundingLimits: ru.mesh.expressive.data.model.RoundingLimits = ru.mesh.expressive.data.model.RoundingLimits(),
    isDark: Boolean
) {
    val rated = remember(ranks) {
        ranks.filter { it.averageMark > 0.0 }.sortedByDescending { it.averageMark }
    }
    if (rated.isEmpty()) return
    val classAvg = remember(rated) { rated.map { it.averageMark }.average() }
    val me = remember(ranks) { ranks.find { it.isCurrentUser } }
    val groupedByGrade = remember(rated, roundingLimits) {
        val m = linkedMapOf(
            5 to mutableListOf<ru.mesh.expressive.data.model.AcademicClassRankItem>(),
            4 to mutableListOf(),
            3 to mutableListOf(),
            2 to mutableListOf()
        )
        rated.forEach { r ->
            val g = roundingLimits.resolveFinalMark(r.averageMark).takeIf { it in 2..5 } ?: 2
            m[g]?.add(r)
        }
        m
    }
    val bucketCounts = remember(groupedByGrade) {
        groupedByGrade.mapValues { it.value.size }
    }
    val maxCnt = (bucketCounts.values.maxOrNull() ?: 1).coerceAtLeast(1)
    var expanded by remember(ranks) { mutableStateOf(false) }
    var selectedGrade by remember(ranks) { mutableStateOf<Int?>(null) }

    Surface(
        onClick = {
            if (expanded && selectedGrade != null) {
                selectedGrade = null
            } else {
                expanded = !expanded
                if (!expanded) selectedGrade = null
            }
        },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = if (expanded) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Статистика по классу (МЭШ)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (expanded) "Нажми на столбец оценки для фильтра"
                        else "Нажми на гистограмму — кто на 5 / 4 / 3 / 2",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "Ср. класса: ${String.format(java.util.Locale.US, "%.2f", classAvg)}",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            if (me != null || mySubjectAverage > 0.0) {
                val placeText = me?.rankPlace?.takeIf { it > 0 }?.let { " • $it место из ${rated.size}" }.orEmpty()
                val displayMeAvg = me?.averageMark?.takeIf { it > 0.0 } ?: mySubjectAverage
                Text(
                    text = "Ваш балл: ${String.format(java.util.Locale.US, "%.2f", displayMeAvg)}$placeText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }

            bucketCounts.forEach { (grade, count) ->
                val fraction = count.toFloat() / maxCnt.toFloat()
                val pct = ((count * 100.0) / rated.size).toInt()
                val isSelected = expanded && selectedGrade == grade
                val barColor = when (grade) {
                    5 -> if (isDark) ScoreGreenDark else ScoreGreenLight
                    4 -> if (isDark) ScoreBlueDark else ScoreBlueLight
                    3 -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
                    else -> if (isDark) ScoreRedDark else ScoreRedLight
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) barColor.copy(alpha = 0.14f) else Color.Transparent
                        )
                        .clickable {
                            if (expanded && selectedGrade == grade) {
                                expanded = false
                                selectedGrade = null
                            } else {
                                expanded = true
                                selectedGrade = grade
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = grade.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = barColor,
                        modifier = Modifier.width(14.dp)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp)
                            .clip(PillShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        if (fraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction.coerceIn(0.06f, 1f))
                                    .fillMaxHeight()
                                    .clip(PillShape)
                                    .background(barColor)
                            )
                        }
                    }
                    Text(
                        text = "$count ($pct%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(58.dp)
                    )
                }
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = selectedGrade == null,
                        onClick = { selectedGrade = null },
                        label = { Text("Все (${rated.size})") }
                    )
                    listOf(5, 4, 3, 2).forEach { g ->
                        val cnt = bucketCounts[g] ?: 0
                        if (cnt > 0) {
                            FilterChip(
                                selected = selectedGrade == g,
                                onClick = { selectedGrade = if (selectedGrade == g) null else g },
                                label = { Text("На «$g» ($cnt)") }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                val visibleList = if (selectedGrade == null) rated else groupedByGrade[selectedGrade].orEmpty()
                visibleList.forEach { r ->
                    val g = roundingLimits.resolveFinalMark(r.averageMark).takeIf { it in 2..5 } ?: 2
                    val gCol = when (g) {
                        5 -> if (isDark) ScoreGreenDark else ScoreGreenLight
                        4 -> if (isDark) ScoreBlueDark else ScoreBlueLight
                        3 -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
                        else -> if (isDark) ScoreRedDark else ScoreRedLight
                    }
                    val name = r.displayName.ifBlank { "Ученик #${r.rankPlace}" }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (r.isCurrentUser) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else Color.Transparent
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${if (r.rankPlace > 0) "#${r.rankPlace} " else ""}${if (r.isCurrentUser) "$name (Вы)" else name}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (r.isCurrentUser) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${String.format(java.util.Locale.US, "%.2f", r.averageMark)} → «$g»",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.ExtraBold,
                            color = gCol
                        )
                    }
                }
            }
        }
    }
}

private data class WeeklyGpaPoint(val label: String, val gpa: Double)

private fun computeWeeklyGpaTrend(
    summaries: List<SubjectSummary>,
    showWeighted: Boolean
): List<WeeklyGpaPoint> {
    val allValid = summaries.flatMap { it.marks }
        .filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 && it.date.length >= 10 }
    if (allValid.size < 2) return emptyList()
    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
    val labelFmt = java.text.SimpleDateFormat("dd.MM", java.util.Locale.getDefault())
    val byWeek = sortedMapOf<Long, MutableList<MarkItem>>()
    allValid.forEach { m ->
        val dStr = m.date.substringBefore("T").trim()
        val d = runCatching { sdf.parse(dStr) }.getOrNull() ?: return@forEach
        val cal = java.util.Calendar.getInstance().apply {
            time = d
            firstDayOfWeek = java.util.Calendar.MONDAY
            set(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.MONDAY)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        byWeek.getOrPut(cal.timeInMillis) { mutableListOf() }.add(m)
    }
    return byWeek.entries.toList().takeLast(8).map { (wkMs, list) ->
        val avg = SubjectSummary.computeMarksAverage(list, showWeighted)
        WeeklyGpaPoint(label = labelFmt.format(java.util.Date(wkMs)), gpa = avg)
    }.filter { it.gpa > 0.0 }
}

@Composable
private fun WeeklyGpaTrendChart(points: List<WeeklyGpaPoint>) {
    if (points.size < 2) return
    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Динамика по неделям",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${String.format(java.util.Locale.US, "%.2f", points.first().gpa)} → ${String.format(java.util.Locale.US, "%.2f", points.last().gpa)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = lineColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            androidx.compose.foundation.Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
                val minY = (points.minOf { it.gpa } - 0.3).coerceIn(2.0, 4.5)
                val maxY = (points.maxOf { it.gpa } + 0.2).coerceIn(minY + 0.5, 5.1)
                val span = (maxY - minY).coerceAtLeast(0.4)
                val stepX = size.width / (points.size - 1).coerceAtLeast(1)
                val coords = points.mapIndexed { idx, pt ->
                    val x = idx * stepX
                    val y = size.height - ((pt.gpa - minY) / span).toFloat() * (size.height - 12f) - 6f
                    androidx.compose.ui.geometry.Offset(x, y)
                }
                val path = androidx.compose.ui.graphics.Path().apply {
                    coords.forEachIndexed { idx, p ->
                        if (idx == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                    }
                }
                val area = androidx.compose.ui.graphics.Path().apply {
                    addPath(path)
                    lineTo(coords.last().x, size.height)
                    lineTo(coords.first().x, size.height)
                    close()
                }
                drawPath(path = area, color = fillColor)
                drawPath(path = path, color = lineColor, style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                coords.forEach { c ->
                    drawCircle(color = lineColor, radius = 6f, center = c)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(points.first().label, style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(points.last().label, style = MaterialTheme.typography.labelSmall, color = labelColor)
            }
        }
    }
}

@Composable
fun DailyGpaGrowthChart(
    points: List<DailyGpaPoint>,
    targetThreshold: Double,
    isAntiStress: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (points.size < 2) return
    val isDark = LocalIsDarkTheme.current
    val haptic = LocalHapticFeedback.current
    val lineColor = MaterialTheme.colorScheme.primary
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val targetLineColor = if (isAntiStress) {
        MaterialTheme.colorScheme.outline
    } else if (isDark) {
        ScoreGreenDark
    } else {
        ScoreGreenLight
    }

    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }

    val startGpa = points.first().cumulativeGpa
    val endGpa = points.last().cumulativeGpa
    val totalDelta = endGpa - startGpa
    val deltaText = when {
        totalDelta > 0.004 -> String.format(java.util.Locale.US, "+%.2f", totalDelta)
        totalDelta < -0.004 -> String.format(java.util.Locale.US, "%.2f", totalDelta)
        else -> "0.00"
    }
    val deltaBg = when {
        isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
        totalDelta > 0.004 -> if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
        totalDelta < -0.004 -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val deltaFg = when {
        isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
        totalDelta > 0.004 -> if (isDark) ScoreGreenDark else ScoreGreenLight
        totalDelta < -0.004 -> if (isDark) ScoreRedDark else ScoreRedLight
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val dataMin = points.minOf { it.cumulativeGpa }
    val dataMax = points.maxOf { it.cumulativeGpa }
    val showTargetInRange = targetThreshold in 2.0..5.0 && (targetThreshold - dataMin) <= 1.25
    val minY = if (showTargetInRange) {
        (minOf(dataMin, targetThreshold) - 0.15).coerceIn(1.8, 4.7)
    } else {
        (dataMin - 0.20).coerceIn(1.8, 4.7)
    }
    val maxY = if (showTargetInRange) {
        (maxOf(dataMax, targetThreshold) + 0.12).coerceIn(minY + 0.35, 5.15)
    } else {
        (dataMax + 0.20).coerceIn(minY + 0.35, 5.15)
    }
    val span = (maxY - minY).coerceAtLeast(0.35)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Рост балла по дням",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Цель: ${String.format(java.util.Locale.US, "%.2f", targetThreshold)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = targetLineColor
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${String.format(java.util.Locale.US, "%.2f", startGpa)} → ${String.format(java.util.Locale.US, "%.2f", endGpa)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = lineColor,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        shape = PillShape,
                        color = deltaBg
                    ) {
                        Text(
                            text = deltaText,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = deltaFg
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            androidx.compose.foundation.Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .pointerInput(points) {
                        detectTapGestures { tapOffset ->
                            val horizontalPad = 14f
                            val usableW = (size.width.toFloat() - horizontalPad * 2f).coerceAtLeast(1f)
                            val stepX = usableW / (points.size - 1).coerceAtLeast(1)
                            val idx = ((tapOffset.x - horizontalPad) / stepX)
                                .roundToInt()
                                .coerceIn(0, points.lastIndex)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedIndex = if (selectedIndex == idx) null else idx
                        }
                    }
            ) {
                val horizontalPad = 14f
                val topPad = 12f
                val bottomPad = 12f
                val usableW = (size.width - horizontalPad * 2f).coerceAtLeast(1f)
                val usableH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val stepX = usableW / (points.size - 1).coerceAtLeast(1)

                fun yFor(value: Double): Float {
                    val norm = ((value - minY) / span).toFloat().coerceIn(0f, 1f)
                    return size.height - bottomPad - norm * usableH
                }

                // Target GPA dashed reference line
                if (targetThreshold in minY..maxY) {
                    val targetY = yFor(targetThreshold)
                    drawLine(
                        color = targetLineColor.copy(alpha = 0.65f),
                        start = Offset(horizontalPad, targetY),
                        end = Offset(size.width - horizontalPad, targetY),
                        strokeWidth = 2.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }

                val coords = points.mapIndexed { idx, pt ->
                    val x = horizontalPad + idx * stepX
                    val y = yFor(pt.cumulativeGpa)
                    Offset(x, y)
                }

                val splinePath = Path().apply {
                    coords.forEachIndexed { idx, p ->
                        if (idx == 0) {
                            moveTo(p.x, p.y)
                        } else {
                            val prev = coords[idx - 1]
                            val midX = (prev.x + p.x) * 0.5f
                            cubicTo(midX, prev.y, midX, p.y, p.x, p.y)
                        }
                    }
                }

                val fillPath = Path().apply {
                    addPath(splinePath)
                    lineTo(coords.last().x, size.height)
                    lineTo(coords.first().x, size.height)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            lineColor.copy(alpha = 0.24f),
                            lineColor.copy(alpha = 0.01f)
                        )
                    )
                )

                drawPath(
                    path = splinePath,
                    color = lineColor,
                    style = Stroke(width = 5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                if (coords.size <= 24) {
                    coords.forEach { c ->
                        drawCircle(color = lineColor.copy(alpha = 0.75f), radius = 4f, center = c)
                    }
                } else {
                    drawCircle(color = lineColor, radius = 4.5f, center = coords.first())
                    drawCircle(color = lineColor, radius = 5f, center = coords.last())
                }

                selectedIndex?.takeIf { it in coords.indices }?.let { selIdx ->
                    val sel = coords[selIdx]
                    drawLine(
                        color = lineColor.copy(alpha = 0.45f),
                        start = Offset(sel.x, topPad / 2f),
                        end = Offset(sel.x, size.height - bottomPad / 2f),
                        strokeWidth = 2.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    )
                    drawCircle(color = lineColor.copy(alpha = 0.22f), radius = 14f, center = sel)
                    drawCircle(color = lineColor, radius = 7f, center = sel)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            val tappedPoint = selectedIndex?.takeIf { it in points.indices }?.let { idx -> idx to points[idx] }
            if (tappedPoint != null) {
                val (idx, pt) = tappedPoint
                val dayDelta = if (idx > 0) pt.cumulativeGpa - points[idx - 1].cumulativeGpa else 0.0
                val dayDeltaStr = when {
                    idx == 0 -> "старт"
                    dayDelta > 0.004 -> String.format(java.util.Locale.US, "+%.2f за день", dayDelta)
                    dayDelta < -0.004 -> String.format(java.util.Locale.US, "%.2f за день", dayDelta)
                    else -> "без изм."
                }
                val formattedDate = ru.mesh.expressive.util.DateUtils.formatPointDate(pt.dateIso).ifBlank { pt.label }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "$formattedDate · ${String.format(java.util.Locale.US, "%.2f", pt.cumulativeGpa)} ($dayDeltaStr)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Оценки: ${pt.marksOnDay.joinToString(", ")} · предметов: ${pt.subjectsCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Скрыть подсказку",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { selectedIndex = null }
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(points.first().label, style = MaterialTheme.typography.labelSmall, color = labelColor)
                    Text(
                        text = "Нажмите на график для деталей дня",
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor.copy(alpha = 0.75f)
                    )
                    Text(points.last().label, style = MaterialTheme.typography.labelSmall, color = labelColor)
                }
            }
        }
    }
}

@Composable
private fun MarkCommentIndicator(modifier: Modifier = Modifier) {
    val iconColor = MaterialTheme.colorScheme.onSecondaryContainer
    Surface(
        modifier = modifier.size(28.dp),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Material Symbols Rounded "comment" (контурное облачко со скруглёнными линиями)
            androidx.compose.foundation.Canvas(modifier = Modifier.size(16.dp)) {
                val w = size.width
                val h = size.height
                val strokeWidth = w * 0.115f
                val stroke = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val path = androidx.compose.ui.graphics.Path().apply {
                    val left = w * 0.10f
                    val top = h * 0.12f
                    val right = w * 0.90f
                    val bottom = h * 0.74f
                    val r = w * 0.12f
                    moveTo(left + r, top)
                    lineTo(right - r, top)
                    quadraticBezierTo(right, top, right, top + r)
                    lineTo(right, h * 0.87f)
                    lineTo(w * 0.75f, bottom)
                    lineTo(left + r, bottom)
                    quadraticBezierTo(left, bottom, left, bottom - r)
                    lineTo(left, top + r)
                    quadraticBezierTo(left, top, left + r, top)
                    close()
                }
                drawPath(path = path, color = iconColor, style = stroke)
                // Три скруглённые линии комментария
                drawLine(
                    color = iconColor,
                    start = androidx.compose.ui.geometry.Offset(w * 0.28f, h * 0.33f),
                    end = androidx.compose.ui.geometry.Offset(w * 0.72f, h * 0.33f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = iconColor,
                    start = androidx.compose.ui.geometry.Offset(w * 0.28f, h * 0.50f),
                    end = androidx.compose.ui.geometry.Offset(w * 0.60f, h * 0.50f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun MarksCommentPreviewContent() {
    val sampleMarks = listOf(
        MarkItem(
            id = "m1",
            subject = "История",
            value = 4,
            rawValue = "4",
            weight = 1.0,
            date = "2026-11-27",
            topic = "Тест",
            comment = "Хорошая работа, но пересмотри даты."
        ),
        MarkItem(
            id = "m2",
            subject = "Обществознание",
            value = 3,
            rawValue = "3",
            weight = 1.0,
            date = "2026-11-27",
            topic = "Практическая работа",
            comment = "Не дописан второй пункт."
        ),
        MarkItem(
            id = "m3",
            subject = "Физическая культура",
            value = 5,
            rawValue = "5",
            weight = 1.0,
            date = "2026-11-27",
            topic = "Зачет"
        ),
        MarkItem(
            id = "m4",
            subject = "Алгебра",
            value = 0,
            rawValue = ".",
            isPoint = true,
            pointDate = "2026-12-03",
            weight = 2.0,
            date = "2026-11-27",
            topic = "Контрольная работа",
            comment = "Сдать пересдачу до четверга"
        )
    )
    Surface(color = MaterialTheme.colorScheme.surface) {
        Box(modifier = Modifier.padding(16.dp)) {
            DateMarksGroupCard(
                date = "2026-11-27",
                marks = sampleMarks,
                onMarkClick = {}
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_NO)
@Composable
fun MarksCommentIndicatorLightPreview() {
    MeshExpressiveTheme(darkTheme = false, accentId = "MONOCHROME") {
        MarksCommentPreviewContent()
    }
}

@Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun MarksCommentIndicatorDarkPreview() {
    MeshExpressiveTheme(darkTheme = true, accentId = "MONOCHROME") {
        MarksCommentPreviewContent()
    }
}


@Composable
private fun MiniQuizTopicDialog(
    subject: String,
    homeworkTopics: List<String>,
    onDismiss: () -> Unit,
    onStartQuiz: (String) -> Unit
) {
    var selectedHwTopic by remember(homeworkTopics) {
        mutableStateOf(homeworkTopics.firstOrNull().orEmpty())
    }
    var customTopic by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ExpressiveCardShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        icon = {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Мини-тест за 3 мин",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Предмет: $subject • 5 быстрых вопросов во внешнем ИИ. Выберите тему из ДЗ или введите свою:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (homeworkTopics.isNotEmpty()) {
                    Text(
                        text = "Из ваших домашних заданий:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        homeworkTopics.forEach { hw ->
                            val isChosen = customTopic.isBlank() && selectedHwTopic == hw
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isChosen) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                border = if (isChosen) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                } else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        selectedHwTopic = hw
                                        customTopic = ""
                                    }
                            ) {
                                Text(
                                    text = hw,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isChosen) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = customTopic,
                    onValueChange = { customTopic = it },
                    label = { Text("Или введите свою тему") },
                    placeholder = { Text("Например: Квадратные уравнения") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalTopic = customTopic.trim().ifBlank { selectedHwTopic.trim() }
                    onStartQuiz(finalTopic)
                },
                shape = PillShape
            ) {
                Text("Начать тест")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = PillShape) {
                Text("Отмена")
            }
        }
    )
}

@Composable
private fun HotPointsBannerCard(
    hotPoints: List<HotPointMarkItem>,
    urgentWithinDays: Int,
    isAntiStress: Boolean,
    onMarkClick: (MarkItem) -> Unit,
    onExplainWithAi: (MarkItem) -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    val urgentCount = remember(hotPoints) { hotPoints.count { it.isUrgent } }
    var expanded by remember(urgentCount > 0) { mutableStateOf(urgentCount > 0 || hotPoints.size <= 3) }

    val accentFg = when {
        isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
        urgentCount > 0 -> if (isDark) ScoreRedDark else ScoreRedLight
        else -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
    }
    val accentBg = when {
        isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
        urgentCount > 0 -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
        else -> if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
    }
    val cardBg = when {
        isAntiStress -> MaterialTheme.colorScheme.surfaceContainerHigh
        urgentCount > 0 -> MaterialTheme.colorScheme.errorContainer.copy(alpha = if (isDark) 0.42f else 0.55f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, accentFg.copy(alpha = if (isDark) 0.35f else 0.25f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = accentFg,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Горящие точки (долги)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (urgentCount > 0) {
                                "Срочно (≤ $urgentWithinDays дн.): $urgentCount из ${hotPoints.size}"
                            } else {
                                "Активных точек: ${hotPoints.size} • ближайшая ${GradeRescueAndPointsHelper.formatDaysLeftRu(hotPoints.first().daysLeft).lowercase()}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = PillShape,
                        color = accentBg,
                    ) {
                        Text(
                            text = if (urgentCount > 0) "Срочно: $urgentCount" else "${hotPoints.size}",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accentFg,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Свернуть" else "Развернуть",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    hotPoints.take(6).forEach { item ->
                        val daysLabel = GradeRescueAndPointsHelper.formatDaysLeftRu(item.daysLeft)
                        val badgeBg = when {
                            isAntiStress -> MaterialTheme.colorScheme.secondaryContainer
                            item.isUrgent -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                            else -> if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                        }
                        val badgeFg = when {
                            isAntiStress -> MaterialTheme.colorScheme.onSecondaryContainer
                            item.isUrgent -> if (isDark) ScoreRedDark else ScoreRedLight
                            else -> if (isDark) ScoreOrangeDark else ScoreOrangeLight
                        }
                        Surface(
                            onClick = { onMarkClick(item.mark) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = item.subject,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (item.topic.isNotBlank()) {
                                        Text(
                                            text = item.topic,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Surface(
                                            shape = PillShape,
                                            color = badgeBg,
                                        ) {
                                            Text(
                                                text = if (item.isUrgent && !isAntiStress) "Срочно · $daysLabel" else daysLabel,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = badgeFg,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                        if (item.pointDateDisplay.isNotBlank()) {
                                            Text(
                                                text = "до ${item.pointDateDisplay}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = badgeBg,
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = item.displayMark,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = badgeFg,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeRescuePlanCard(
    items: List<GradeRescueItem>,
    targetGpa: Double,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectTargetGpa: (Double) -> Unit,
    onOpenSubjectCalculator: (GradeRescueItem) -> Unit,
    onAskAiPlan: () -> Unit,
) {
    val targetPresets = remember { listOf(3.5, 4.0, 4.5, 4.75) }
    val targetLabel = String.format(java.util.Locale.US, "%.2f", targetGpa)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "План спасения оценок",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (items.isEmpty()) {
                                "Цель $targetLabel достигнута по всем предметам!"
                            } else {
                                "Цель $targetLabel • подтянуть ${items.size} предм. (топ-5 самых быстрых)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Свернуть" else "Развернуть",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        targetPresets.forEach { preset ->
                            val isSelected = kotlin.math.abs(targetGpa - preset) < 0.01
                            val presetText = if (preset == 4.75) "4.75" else String.format(java.util.Locale.US, "%.1f", preset)
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSelectTargetGpa(preset) },
                                label = {
                                    Text(
                                        text = "Цель $presetText",
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                },
                                shape = PillShape,
                            )
                        }
                    }

                    if (items.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Отличный результат! Все предметы уже не ниже $targetLabel.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    } else {
                        items.take(5).forEach { item ->
                            Surface(
                                onClick = { onOpenSubjectCalculator(item) },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = item.subject,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${String.format(java.util.Locale.US, "%.2f", item.currentAvg)} → ${String.format(java.util.Locale.US, "%.2f", item.projectedAvgWeight1)}" +
                                                if (item.minMarksWeight2 < item.minMarksWeight1) {
                                                    " • или +${item.minMarksWeight2}×${item.recommendedGrade} (вес 2)"
                                                } else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            text = "+${item.minMarksWeight1} × ${item.recommendedGrade}",
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = onAskAiPlan,
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Составить план у ИИ",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeKeeperCompactCard(
    report: GradeSafetyReport,
    showWeighted: Boolean,
    antiStressMode: Boolean,
    isDark: Boolean
) {
    val hasRisk = report.dangerGrade != null || report.currentGradeInt <= 2
    val badgeBg = when {
        antiStressMode -> MaterialTheme.colorScheme.secondaryContainer
        hasRisk -> if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
        else -> if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
    }
    val badgeFg = when {
        antiStressMode -> MaterialTheme.colorScheme.onSecondaryContainer
        hasRisk -> if (isDark) ScoreRedDark else ScoreRedLight
        else -> if (isDark) ScoreGreenDark else ScoreGreenLight
    }
    val badgeLabel = when {
        report.currentGradeInt <= 2 -> "Ниже порога"
        report.dangerGrade != null -> "Риск от «${report.dangerGrade}»"
        else -> "Есть запас"
    }
    val controlLine = remember(report.controlWeight2Scenarios, showWeighted) {
        GradeKeeperHelper.formatControlScenariosLine(
            scenarios = report.controlWeight2Scenarios,
            showWeighted = showWeighted
        )
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = badgeFg,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Удержитель оценки",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = PillShape,
                    color = badgeBg,
                    modifier = Modifier.privacyCategoryBlur(
                        category = PrivacyMaskCategory.MARKS,
                        shape = PillShape,
                        blurRadius = 7.dp
                    )
                ) {
                    Text(
                        text = badgeLabel,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeFg
                    )
                }
            }

            Text(
                text = report.warningText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.privacyCategoryBlur(
                    category = PrivacyMaskCategory.MARKS,
                    shape = RoundedCornerShape(6.dp),
                    blurRadius = 8.dp
                )
            )

            if (controlLine.isNotBlank()) {
                Text(
                    text = controlLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.privacyCategoryBlur(
                        category = PrivacyMaskCategory.MARKS,
                        shape = RoundedCornerShape(6.dp),
                        blurRadius = 8.dp
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarksJournalBottomSheet(
    events: List<MarkJournalEvent>,
    isAntiStress: Boolean,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = LocalIsDarkTheme.current
    val timeFormatter = remember {
        java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "История журнала",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Куда делись оценки и что изменилось",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (events.isNotEmpty()) {
                    TextButton(
                        onClick = onClear,
                        shape = PillShape
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Очистить")
                    }
                }
            }

            if (events.isEmpty()) {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "История пока пуста",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "При обновлении дневника здесь автоматически сохранятся добавленные, удалённые учителем и исправленные оценки, а также смена веса и точек.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(events, key = { idx, event -> "journal_${idx}_${event.id}" }) { _, event ->
                        val (badgeBg, badgeFg, badgeText, badgeIcon) = when (event.type) {
                            MarkJournalEventType.ADDED -> QuadJournalStyle(
                                bg = if (isAntiStress) MaterialTheme.colorScheme.secondaryContainer else if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight,
                                fg = if (isAntiStress) MaterialTheme.colorScheme.onSecondaryContainer else if (isDark) ScoreGreenDark else ScoreGreenLight,
                                label = "Добавлена",
                                icon = Icons.Rounded.Add
                            )
                            MarkJournalEventType.REMOVED -> QuadJournalStyle(
                                bg = if (isAntiStress) MaterialTheme.colorScheme.secondaryContainer else if (isDark) ScoreRedContainerDark else ScoreRedContainerLight,
                                fg = if (isAntiStress) MaterialTheme.colorScheme.onSecondaryContainer else if (isDark) ScoreRedDark else ScoreRedLight,
                                label = "Удалена",
                                icon = Icons.Rounded.DeleteOutline
                            )
                            MarkJournalEventType.VALUE_CHANGED -> QuadJournalStyle(
                                bg = if (isAntiStress) MaterialTheme.colorScheme.secondaryContainer else if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight,
                                fg = if (isAntiStress) MaterialTheme.colorScheme.onSecondaryContainer else if (isDark) ScoreBlueDark else ScoreBlueLight,
                                label = "Изменена",
                                icon = Icons.Rounded.Edit
                            )
                            MarkJournalEventType.WEIGHT_CHANGED -> QuadJournalStyle(
                                bg = MaterialTheme.colorScheme.tertiaryContainer,
                                fg = MaterialTheme.colorScheme.onTertiaryContainer,
                                label = "Вес",
                                icon = Icons.Rounded.Tune
                            )
                            MarkJournalEventType.POINT_CHANGED -> QuadJournalStyle(
                                bg = if (isAntiStress) MaterialTheme.colorScheme.secondaryContainer else if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight,
                                fg = if (isAntiStress) MaterialTheme.colorScheme.onSecondaryContainer else if (isDark) ScoreOrangeDark else ScoreOrangeLight,
                                label = "Точка",
                                icon = Icons.Rounded.FiberManualRecord
                            )
                        }

                        Surface(
                            shape = ExpressiveSheetCardShape,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = event.subject,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Surface(
                                        shape = PillShape,
                                        color = badgeBg
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                imageVector = badgeIcon,
                                                contentDescription = null,
                                                tint = badgeFg,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = badgeText,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = badgeFg
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = event.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.MARKS,
                                        shape = RoundedCornerShape(6.dp),
                                        blurRadius = 8.dp
                                    )
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = event.details.ifBlank { "Без подробностей" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                            .privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = RoundedCornerShape(6.dp),
                                                blurRadius = 8.dp
                                            )
                                    )
                                    Text(
                                        text = timeFormatter.format(java.util.Date(event.timestampMs)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class QuadJournalStyle(
    val bg: Color,
    val fg: Color,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)
