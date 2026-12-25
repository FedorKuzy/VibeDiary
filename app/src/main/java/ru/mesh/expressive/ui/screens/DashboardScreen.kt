package ru.mesh.expressive.ui.screens

import android.Manifest
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.data.local.PeriodComparisonEntry
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.SubjectCustomizationState
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.*
import ru.mesh.expressive.data.notifications.EveningBackpackReminderManager
import ru.mesh.expressive.ui.components.AddDashboardBlockMenu
import ru.mesh.expressive.ui.components.DashboardEditorDock
import ru.mesh.expressive.ui.components.DraggedBlockFloatingOverlay
import ru.mesh.expressive.ui.components.EditableDashboardBlockWrapper
import ru.mesh.expressive.ui.components.ExpressiveChipSegmentedToggle
import ru.mesh.expressive.ui.components.ExpressiveHomeworkCheckToggle
import ru.mesh.expressive.ui.components.ExpressiveHomeworkSegmentCard
import ru.mesh.expressive.ui.components.ExpressivePullToRefreshBox
import ru.mesh.expressive.ui.components.FlashcardsSheet
import ru.mesh.expressive.ui.components.HiddenSubjectsBannerPill
import ru.mesh.expressive.ui.components.OnDeskFocusSheet
import ru.mesh.expressive.ui.components.RecentMarksDashboardSection
import ru.mesh.expressive.ui.components.SubjectCustomizationSheet
import ru.mesh.expressive.ui.components.SubjectExpressiveIconBadge
import ru.mesh.expressive.ui.components.rememberExpressiveHaptics
import ru.mesh.expressive.ui.components.computeDashboardSpans
import ru.mesh.expressive.ui.components.computeNextSchoolDayInfo
import ru.mesh.expressive.ui.components.expressiveBounceClick
import ru.mesh.expressive.ui.components.formatRussianTasksRemaining
import ru.mesh.expressive.ui.components.formatWeightSuperscript
import ru.mesh.expressive.ui.components.matchesNextSchoolDay
import ru.mesh.expressive.ui.components.matchesToday
import ru.mesh.expressive.ui.components.LocalOpenPrivacyModeSheet
import ru.mesh.expressive.ui.components.privacyCategoryBlur
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.DashboardDay
import ru.mesh.expressive.ui.viewmodel.MainTab
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.CdzSourceKind
import ru.mesh.expressive.util.ClassChatDigestDialog
import ru.mesh.expressive.util.DateUtils
import ru.mesh.expressive.util.FocusTimerManager
import ru.mesh.expressive.util.FocusTimerState
import ru.mesh.expressive.util.MarksNotificationManager
import ru.mesh.expressive.util.MealsCycleStore
import ru.mesh.expressive.util.MealsSmartAnalyzer
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import ru.mesh.expressive.util.ScheduleChangeDetector
import ru.mesh.expressive.util.ScheduleExportHelper
import ru.mesh.expressive.util.classifyHomeworkCdz
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    viewModel: MeshMainViewModel,
    onNavigate: (MainTab) -> Unit,
    onOpenQr: (() -> Unit)? = null
) {
    val profile by viewModel.studentProfile.collectAsState()
    val scheduleToday by viewModel.scheduleToday.collectAsState()
    val scheduleTomorrow by viewModel.scheduleTomorrow.collectAsState()
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val homeworkList by viewModel.homeworkList.collectAsState()
    val meals by viewModel.mealsBalance.collectAsState()
    val dashboardDay by viewModel.dashboardDay.collectAsState()
    val isCompactSchedule by viewModel.isCompactSchedule.collectAsState()
    val hideExtraActivities by viewModel.hideExtraActivities.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val activeGpa by viewModel.activeGpa.collectAsState()
    val epguSyncError by viewModel.epguSyncError.collectAsState()
    val isCollegeRegion by viewModel.isCollegeRegion.collectAsState()
    val customClubs by viewModel.customClubs.collectAsState()
    val dashboardBlocks by viewModel.dashboardBlocks.collectAsState()
    val isEditMode by viewModel.isDashboardEditMode.collectAsState()
    val isLayoutModified by viewModel.isDashboardLayoutModified.collectAsState()
    val recentMarks by viewModel.recentMarks.collectAsState()
    val isAntiStressMode by viewModel.isAntiStressMode.collectAsState()
    val subjectSummaries by viewModel.subjectSummaries.collectAsState()
    val roundingLimits by viewModel.roundingLimits.collectAsState()
    val showWeightedGpa by viewModel.showWeightedGpa.collectAsState()
    val studyPeriodMode by viewModel.studyPeriodMode.collectAsState()
    val lessonNotesVersion by viewModel.lessonNotesVersion.collectAsState()
    val vacationPeriods by viewModel.vacationPeriods.collectAsState()
    val dashboardContext = LocalContext.current
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()

    LaunchedEffect(dashboardContext) {
        VibeAdvancedSettingsStore.load(dashboardContext)
        SubjectCustomizationStore.ensureLoaded(dashboardContext)
    }

    val todayIso = remember { java.time.LocalDate.now().toString() }
    val tomorrowIso = remember { java.time.LocalDate.now().plusDays(1).toString() }
    val urgentDotsCount = remember(subjectSummaries, todayIso) {
        subjectSummaries.sumOf { subj ->
            subj.marks.count { m ->
                val isPt = m.isPoint || !m.pointDate.isNullOrBlank() || m.rawValue.endsWith(".") || m.rawValue == "."
                val target = m.pointDate?.takeIf { it.isNotBlank() } ?: m.date
                isPt && ru.mesh.expressive.util.DateUtils.daysUntilIso(target, todayIso) in 0..3
            }
        }
    }

    val filteredToday = remember(scheduleToday, hideExtraActivities, customClubs, todayIso) {
        val base = if (hideExtraActivities) scheduleToday.filterNot { it.isExtraActivity } else scheduleToday
        ru.mesh.expressive.util.CollegeScheduleUtils.mergeScheduleWithCustomClubs(base, todayIso, customClubs)
    }
    val filteredTomorrow = remember(scheduleTomorrow, hideExtraActivities, customClubs, tomorrowIso) {
        val base = if (hideExtraActivities) scheduleTomorrow.filterNot { it.isExtraActivity } else scheduleTomorrow
        ru.mesh.expressive.util.CollegeScheduleUtils.mergeScheduleWithCustomClubs(base, tomorrowIso, customClubs)
    }

    LaunchedEffect(filteredToday, subjectSummaries) {
        if (filteredToday.isNotEmpty()) {
            ru.mesh.expressive.util.PreLessonAlertManager.scheduleForToday(
                context = dashboardContext,
                lessons = filteredToday,
                subjectSummaries = subjectSummaries
            )
        }
    }

    val nextSchoolDayForBackpack = remember { computeNextSchoolDayInfo() }
    LaunchedEffect(
        filteredTomorrow,
        homeworkList,
        subjectSummaries,
        advSettings.eveningBackpackEnabled,
        advSettings.eveningBackpackHour,
        advSettings.eveningBackpackMinute
    ) {
        val tomorrowHw = homeworkList.filter { it.matchesNextSchoolDay(nextSchoolDayForBackpack) }
        val predictedTestsSummary = EveningBackpackReminderManager.buildPredictedTestsSummary(
            subjects = subjectSummaries,
            homeworks = homeworkList,
            tomorrowLessons = filteredTomorrow,
            todayIso = todayIso
        )
        EveningBackpackReminderManager.scheduleFromSettings(
            context = dashboardContext,
            tomorrowLessons = filteredTomorrow,
            tomorrowHomework = tomorrowHw,
            predictedTestsSummary = predictedTestsSummary
        )
    }

    DashboardContent(
        profile = profile,
        scheduleToday = filteredToday,
        scheduleTomorrow = filteredTomorrow,
        weekSchedule = weekSchedule,
        homeworkList = homeworkList,
        meals = meals,
        dashboardDay = dashboardDay,
        isCompactSchedule = isCompactSchedule,
        isRefreshing = isRefreshing,
        activeGpa = activeGpa,
        epguSyncError = epguSyncError,
        isCollegeRegion = isCollegeRegion,
        isLoggedIn = viewModel.isLoggedIn,
        dashboardBlocks = dashboardBlocks,
        recentMarks = recentMarks,
        subjectSummaries = subjectSummaries,
        roundingLimits = roundingLimits,
        showWeightedGpa = showWeightedGpa,
        studyPeriodMode = studyPeriodMode,
        sessionManager = viewModel.sessionManager,
        lessonNotesVersion = lessonNotesVersion,
        vacationPeriods = vacationPeriods,
        isAntiStressMode = isAntiStressMode,
        urgentDotsCount = urgentDotsCount,
        isEditMode = isEditMode,
        isLayoutModified = isLayoutModified,
        advSettings = advSettings,
        onOpenQr = onOpenQr,
        onRefresh = { viewModel.refreshData() },
        onNavigate = onNavigate,
        onSelectDashboardDay = { viewModel.selectDashboardDay(it) },
        onOpenLessonDetails = { l ->
            val fallbackDay = if (dashboardDay == DashboardDay.TOMORROW) tomorrowIso else todayIso
            viewModel.openLessonDetails(if (l.date.isBlank()) l.copy(date = fallbackDay) else l)
        },
        onOpenHomeworkDetails = { viewModel.openHomeworkDetails(it) },
        onToggleHomework = { viewModel.toggleHomework(it) },
        onOpenMarkDetails = { viewModel.openMarkDetails(it) },
        onOpenMarkCalculator = { viewModel.openMarkCalculator(it) },
        onOpenTestExecution = { url, title, hwEntryId, materialUuid, lessonId ->
            viewModel.openTestExecution(
                url = url,
                title = title,
                homeworkEntryId = hwEntryId,
                materialUuid = materialUuid,
                lessonId = lessonId
            )
        },
        onToggleAntiStressMode = { viewModel.toggleAntiStressMode(it) },
        onMoveBlock = { from, to -> viewModel.moveDashboardBlock(from, to) },
        onRemoveBlock = { viewModel.removeDashboardBlock(it) },
        onAddBlock = { viewModel.addDashboardBlock(it) },
        onResetBlocks = { viewModel.resetDashboardBlocks() },
        onExitEditMode = { viewModel.exitDashboardEditMode() },
        vacationsCard = { editMode ->
            ru.mesh.expressive.ui.components.VacationsCard(
                viewModel = viewModel,
                showPlaceholderWhenEmpty = editMode
            )
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DashboardContent(
    profile: StudentProfile,
    scheduleToday: List<LessonScheduleItem>,
    scheduleTomorrow: List<LessonScheduleItem>,
    weekSchedule: Map<String, List<LessonScheduleItem>> = emptyMap(),
    homeworkList: List<HomeworkItem>,
    meals: MealsBalance,
    dashboardDay: DashboardDay,
    isCompactSchedule: Boolean,
    isRefreshing: Boolean,
    activeGpa: Double,
    epguSyncError: String? = null,
    isCollegeRegion: Boolean = false,
    isLoggedIn: Boolean,
    dashboardBlocks: List<DashboardBlockType> = DashboardBlockType.defaultOrder(isCollegeRegion),
    recentMarks: List<MarkItem> = emptyList(),
    subjectSummaries: List<SubjectSummary> = emptyList(),
    roundingLimits: RoundingLimits = RoundingLimits(),
    showWeightedGpa: Boolean = true,
    studyPeriodMode: String = "AUTO",
    sessionManager: SessionManager? = null,
    lessonNotesVersion: Int = 0,
    vacationPeriods: List<VacationPeriodInfo> = emptyList(),
    isAntiStressMode: Boolean = false,
    urgentDotsCount: Int = 0,
    isEditMode: Boolean = false,
    isLayoutModified: Boolean = false,
    advSettings: VibeAdvancedSettings = VibeAdvancedSettings(),
    onOpenQr: (() -> Unit)? = null,
    onRefresh: () -> Unit,
    onNavigate: (MainTab) -> Unit,
    onSelectDashboardDay: (DashboardDay) -> Unit,
    onOpenLessonDetails: (LessonScheduleItem) -> Unit,
    onOpenHomeworkDetails: (HomeworkItem) -> Unit,
    onToggleHomework: (String) -> Unit,
    onOpenMarkDetails: (MarkItem) -> Unit = {},
    onOpenMarkCalculator: (SubjectSummary) -> Unit = {},
    onOpenTestExecution: (url: String, title: String, homeworkEntryId: Long?, materialUuid: String?, lessonId: Long?) -> Unit = { _, _, _, _, _ -> },
    onToggleAntiStressMode: (Boolean) -> Unit = {},
    onMoveBlock: (Int, Int) -> Unit = { _, _ -> },
    onRemoveBlock: (DashboardBlockType) -> Unit = {},
    onAddBlock: (DashboardBlockType) -> Unit = {},
    onResetBlocks: () -> Unit = {},
    onExitEditMode: () -> Unit = {},
    vacationsCard: @Composable (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val todayIso = remember { java.time.LocalDate.now().toString() }
    val isInspectionMode = LocalInspectionMode.current
    val subjectCustomization by SubjectCustomizationStore.state.collectAsState()
    LaunchedEffect(context, isInspectionMode) {
        if (!isInspectionMode) {
            SubjectCustomizationStore.ensureLoaded(context)
        }
    }
    var showFlashcardsSheet by remember { mutableStateOf(false) }
    var showSubjectsSheet by remember { mutableStateOf(false) }
    var showTomorrowBackpackSheet by remember { mutableStateOf(false) }
    var showOnDeskFocusSheet by remember { mutableStateOf(false) }
    var showClassChatDigestDialog by remember { mutableStateOf(false) }
    val expressiveHaptics = rememberExpressiveHaptics()
    var isPrivacyCurtainVisible by rememberSaveable { mutableStateOf(false) }
    var isBriefingExpanded by rememberSaveable { mutableStateOf(true) }
    var briefingNowTime by remember { mutableStateOf(LocalTime.now()) }

    val visibleScheduleToday = remember(scheduleToday, subjectCustomization) {
        scheduleToday.filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
    }
    val visibleScheduleTomorrow = remember(scheduleTomorrow, subjectCustomization) {
        scheduleTomorrow.filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
    }
    val visibleHomeworkList = remember(homeworkList, subjectCustomization) {
        homeworkList.filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
    }
    val visibleRecentMarks = remember(recentMarks, subjectCustomization) {
        recentMarks.filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
    }
    val periodComparisons = remember(subjectSummaries, subjectCustomization, showWeightedGpa, studyPeriodMode) {
        val modeFilteredSummaries = if (studyPeriodMode != "AUTO") {
            subjectSummaries.map { s ->
                s.copy(periods = SubjectSummary.filterPeriodsForStudyMode(s.periods, studyPeriodMode))
            }
        } else {
            subjectSummaries
        }
        val raw = SubjectCustomizationStore.computePeriodComparison(
            subjectSummaries = modeFilteredSummaries,
            state = subjectCustomization,
            showWeighted = showWeightedGpa
        )
        if (studyPeriodMode != "AUTO") {
            raw.filter { SubjectSummary.matchesStudyPeriodMode(it.title, studyPeriodMode) }
        } else {
            raw
        }
    }
    LaunchedEffect(isInspectionMode) {
        if (!isInspectionMode) {
            while (true) {
                briefingNowTime = LocalTime.now()
                delay(15_000L)
            }
        }
    }
    val offlineBunkerSyncMs = remember(context, isRefreshing, briefingNowTime, isInspectionMode) {
        if (isInspectionMode) 0L
        else runCatching {
            context.getSharedPreferences("mesh_expressive_prefs", android.content.Context.MODE_PRIVATE)
                .getLong("last_offline_bunker_sync_ms", 0L)
        }.getOrDefault(0L)
    }
    val offlineCacheLabel = remember(offlineBunkerSyncMs) {
        if (offlineBunkerSyncMs <= 0L) null
        else runCatching {
            val timeStr = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                .format(java.util.Date(offlineBunkerSyncMs))
            "Кэш · $timeStr"
        }.getOrNull()
    }
    val showMorningBriefing = !isEditMode &&
        advSettings.morningBriefingEnabled &&
        briefingNowTime.hour <= advSettings.morningBriefingUntilHour

    val briefingNextLesson = remember(visibleScheduleToday, briefingNowTime, isInspectionMode) {
        resolveSmartNextLesson(
            lessons = visibleScheduleToday,
            nowTime = briefingNowTime,
            allowOngoingFlagFallback = isInspectionMode
        )?.lesson ?: visibleScheduleToday
            .filterNot { it.isCanceled }
            .sortedWith(
                compareBy<LessonScheduleItem> { parseLessonTime(it.startTime)?.toSecondOfDay() ?: Int.MAX_VALUE }
                    .thenBy { it.lessonNumber }
            )
            .firstOrNull()
    }
    val briefingUnfinishedHwCount = remember(visibleHomeworkList) {
        visibleHomeworkList.count { !it.isDone }
    }
    val briefingUnfinishedCdzCount = remember(visibleHomeworkList) {
        visibleHomeworkList.count { !it.isDone && classifyHomeworkCdz(it) == CdzSourceKind.MESH_CDZ }
    }
    val briefingTodayMealSummary = remember(meals.menuItems, todayIso, isInspectionMode) {
        val liveMenu = MealsSmartAnalyzer.extractBreakfastAndLunch(meals.menuItems.orEmpty(), todayIso)
        val cachedMenu = if (liveMenu.isEmpty && !isInspectionMode) {
            MealsCycleStore.loadHistory(context)[todayIso]
        } else {
            null
        }
        val effective = if (!liveMenu.isEmpty) liveMenu else cachedMenu
        if (effective == null || effective.isEmpty) {
            null
        } else {
            val parts = mutableListOf<String>()
            if (effective.breakfast.isNotEmpty()) {
                val grouped = MealsSmartAnalyzer.groupMealDishes(effective.breakfast)
                val text = grouped.mainCourses.ifEmpty { effective.breakfast }.take(2).joinToString(", ")
                if (text.isNotBlank()) parts += "Завтрак: $text"
            }
            if (effective.lunch.isNotEmpty()) {
                val grouped = MealsSmartAnalyzer.groupMealDishes(effective.lunch)
                val text = grouped.mainCourses.ifEmpty { effective.lunch }.take(2).joinToString(", ")
                if (text.isNotBlank()) parts += "Обед: $text"
            }
            parts.joinToString(" · ").takeIf { it.isNotBlank() }
        }
    }
    val triggerQuickQr: () -> Unit = {
        when {
            onOpenQr != null -> onOpenQr()
            isCollegeRegion -> onNavigate(MainTab.STUDENT_CARD)
            isLoggedIn -> {
                val launched = runCatching {
                    val qrIntent = Intent(context, MainActivity::class.java).apply {
                        action = MoskvenokQrScheduleStore.ACTION_OPEN_MOSKVENOK_QR
                        addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    context.startActivity(qrIntent)
                }.isSuccess
                if (!launched) {
                    onNavigate(MainTab.MOSKVENOK)
                }
            }
            else -> onNavigate(MainTab.MOSKVENOK)
        }
    }

    val focusState by FocusTimerManager.state.collectAsState()
    var pendingFocusRequest by remember { mutableStateOf<Triple<String, String, Int>?>(null) }
    val focusNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val req = pendingFocusRequest
        pendingFocusRequest = null
        if (req != null) {
            FocusTimerManager.start(context, req.first, req.second, req.third)
            val msg = if (granted) {
                "Фокус запущен на ${req.third} мин"
            } else {
                "Таймер запущен. Для показа в статус-баре разрешите уведомления"
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }
    val togglePomodoro25m: () -> Unit = {
        if (focusState.isActive) {
            FocusTimerManager.stop(context)
            Toast.makeText(context, "Таймер фокуса остановлен", Toast.LENGTH_SHORT).show()
        } else {
            val subj = "Помодоро 25м"
            val desc = "Фокус-сессия 25 мин"
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                MarksNotificationManager.hasNotificationPermission(context)
            ) {
                FocusTimerManager.start(context, subj, desc, 25)
                Toast.makeText(context, "Помодоро запущен на 25 мин", Toast.LENGTH_SHORT).show()
            } else {
                pendingFocusRequest = Triple(subj, desc, 25)
                focusNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    val nextSchoolDayInfo = remember { computeNextSchoolDayInfo() }
    val dayTitle = nextSchoolDayInfo.dayTitle

    val tomorrowAllHw = remember(visibleHomeworkList, nextSchoolDayInfo) {
        visibleHomeworkList.filter { it.matchesNextSchoolDay(nextSchoolDayInfo) }
    }
    val tomorrowPendingHw = remember(tomorrowAllHw) {
        tomorrowAllHw.filter { !it.isDone }
    }
    val allPendingHw = remember(visibleHomeworkList) {
        visibleHomeworkList.filter { !it.isDone }
    }

    val hasTomorrowSection = tomorrowAllHw.isNotEmpty()
    val sectionTitle = if (hasTomorrowSection) "Домашка $dayTitle" else "Ближайшие задания"
    val displayedHw = remember(hasTomorrowSection, tomorrowPendingHw, allPendingHw) {
        if (hasTomorrowSection) tomorrowPendingHw.take(3) else allPendingHw.take(3)
    }
    val totalInSectionPool = if (hasTomorrowSection) tomorrowPendingHw.size else allPendingHw.size
    val remainingCount = (totalInSectionPool - displayedHw.size).coerceAtLeast(0)

    val gridState = rememberLazyGridState()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    val spans = remember(dashboardBlocks) { computeDashboardSpans(dashboardBlocks) }
    val availableToAdd = remember(dashboardBlocks, isCollegeRegion) {
        DashboardBlockType.entries.filter { (isCollegeRegion || !it.collegeOnly) && it !in dashboardBlocks }
    }

    var isAddMenuOpen by remember { mutableStateOf(false) }
    var pendingScrollToBlock by remember { mutableStateOf<DashboardBlockType?>(null) }

    var rootOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var gridBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
    var trashBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
    val blockBounds = remember { mutableStateMapOf<DashboardBlockType, Rect>() }

    var draggedBlock by remember { mutableStateOf<DashboardBlockType?>(null) }
    var dragInitialBounds by remember { mutableStateOf(Rect.Zero) }
    var dragStartRootPos by remember { mutableStateOf(Offset.Zero) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }
    var isOverTrash by remember { mutableStateOf(false) }
    var lastSwapAtMs by remember { mutableLongStateOf(0L) }
    var lastSwappedWith by remember { mutableStateOf<DashboardBlockType?>(null) }

    val currentBlocks by rememberUpdatedState(dashboardBlocks)

    LaunchedEffect(isEditMode) {
        if (!isEditMode) {
            isAddMenuOpen = false
            draggedBlock = null
            dragDelta = Offset.Zero
            isOverTrash = false
        }
    }

    LaunchedEffect(pendingScrollToBlock, dashboardBlocks) {
        val target = pendingScrollToBlock ?: return@LaunchedEffect
        val idx = dashboardBlocks.indexOf(target)
        if (idx >= 0) {
            val itemOffset = if (!epguSyncError.isNullOrBlank()) 1 else 0
            val demoOffset = if (!isLoggedIn) 1 else 0
            gridState.animateScrollToItem(idx + itemOffset + demoOffset)
            pendingScrollToBlock = null
        }
    }

    // Плавный симметричный автоскролл сетки при поднесении элемента к верхнему или нижнему краю
    LaunchedEffect(draggedBlock) {
        val activeBlock = draggedBlock ?: return@LaunchedEffect
        val edgeZonePx = density.run { 96.dp.toPx() }
        val bottomDockClearancePx = density.run { 152.dp.toPx() }
        val minStepPx = density.run { 3.5.dp.toPx() }
        val maxStepPx = density.run { 9.dp.toPx() }
        while (draggedBlock == activeBlock) {
            if (!isOverTrash && gridBoundsInRoot != Rect.Zero) {
                val pointerY = dragStartRootPos.y + dragDelta.y
                val topTriggerY = gridBoundsInRoot.top + edgeZonePx
                val bottomTriggerY = gridBoundsInRoot.bottom - bottomDockClearancePx
                when {
                    pointerY < topTriggerY -> {
                        val fraction = ((topTriggerY - pointerY) / edgeZonePx).coerceIn(0.2f, 1f)
                        val step = minStepPx + (maxStepPx - minStepPx) * fraction
                        gridState.scrollBy(-step)
                    }
                    pointerY > bottomTriggerY -> {
                        val fraction = ((pointerY - bottomTriggerY) / edgeZonePx).coerceIn(0.2f, 1f)
                        val step = minStepPx + (maxStepPx - minStepPx) * fraction
                        gridState.scrollBy(step)
                    }
                }
            }
            delay(16L)
        }
    }

    BackHandler(enabled = isEditMode) {
        if (isAddMenuOpen) {
            isAddMenuOpen = false
        } else {
            onExitEditMode()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootOriginInRoot = coords.boundsInRoot().topLeft
            }
    ) {
        ExpressivePullToRefreshBox(
            isRefreshing = isRefreshing && !isEditMode,
            onRefresh = onRefresh,
            enabled = !isEditMode,
            modifier = Modifier.fillMaxSize()
        ) {
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(2),
                userScrollEnabled = draggedBlock == null,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .onGloballyPositioned { coords ->
                        gridBoundsInRoot = coords.boundsInRoot()
                    },
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 16.dp, bottom = 104.dp + navBarBottom)
            ) {
                if (!epguSyncError.isNullOrBlank()) {
                    item(key = "epgu_sync_error", span = { GridItemSpan(2) }) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = epguSyncError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onRefresh) {
                                    Text("Повторить")
                                }
                            }
                        }
                    }
                }

                if (!isLoggedIn) {
                    item(key = "demo_banner", span = { GridItemSpan(2) }) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ExpressiveCardShape)
                                .clickable(enabled = !isEditMode) { onNavigate(MainTab.AUTH) },
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "Демонстрационный режим",
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        Text(
                                            text = "Данные вымышлены. Нажмите для входа через mos.ru",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }

                if (!isEditMode && visibleScheduleToday.isNotEmpty()) {
                    item(key = "v44_lesson_line_card", span = { GridItemSpan(2) }) {
                        LessonLineHeroCard(
                            lessonsToday = visibleScheduleToday,
                            nowTime = briefingNowTime,
                            advSettings = advSettings,
                            subjectCustomization = subjectCustomization,
                            offlineCacheLabel = offlineCacheLabel,
                            onOpenSchedule = { onNavigate(MainTab.SCHEDULE) },
                            onOpenLessonDetails = onOpenLessonDetails
                        )
                    }
                } else if (!isEditMode && offlineCacheLabel != null) {
                    item(key = "v44_offline_cache_chip", span = { GridItemSpan(2) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.OfflinePin,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = offlineCacheLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                if (!isEditMode) {
                    item(key = "v53_desk_and_chat_chips", span = { GridItemSpan(2) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = {
                                    expressiveHaptics.tap()
                                    showOnDeskFocusSheet = true
                                },
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Timer,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "На парте",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Surface(
                                onClick = {
                                    expressiveHaptics.tap()
                                    showClassChatDigestDialog = true
                                },
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Forum,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Сводка в чат",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                if (showMorningBriefing) {
                    item(key = "v41_morning_briefing_card", span = { GridItemSpan(2) }) {
                        SmartMorningBriefingCard(
                            nextLesson = briefingNextLesson,
                            unfinishedHwCount = briefingUnfinishedHwCount,
                            unfinishedCdzCount = briefingUnfinishedCdzCount,
                            todayMealSummary = briefingTodayMealSummary,
                            subjectCustomization = subjectCustomization,
                            isExpanded = isBriefingExpanded,
                            onToggleExpanded = { isBriefingExpanded = !isBriefingExpanded },
                            onOpenQr = triggerQuickQr,
                            onOpenFlashcards = { showFlashcardsSheet = true },
                            onOpenHomework = { onNavigate(MainTab.HOMEWORK) },
                            onOpenMeals = { onNavigate(MainTab.MEALS) }
                        )
                    }
                }

                if (!isEditMode && subjectCustomization.hiddenSubjects.isNotEmpty()) {
                    item(key = "v51_hidden_subjects_pill", span = { GridItemSpan(2) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start
                        ) {
                            HiddenSubjectsBannerPill(
                                hiddenCount = subjectCustomization.hiddenSubjects.size,
                                onClick = { showSubjectsSheet = true }
                            )
                        }
                    }
                }

                if (!isEditMode) {
                    item(key = "v39_student_hub_card", span = { GridItemSpan(2) }) {
                        StudentDayHubCard(
                            todayIso = todayIso,
                            className = profile.className,
                            vacations = vacationPeriods,
                            scheduleToday = visibleScheduleToday,
                            onOpenMeals = { onNavigate(MainTab.MEALS) },
                            onOpenTournaments = { onNavigate(MainTab.TOURNAMENTS) }
                        )
                    }
                }

                if (!isEditMode && periodComparisons.size >= 2) {
                    item(key = "v51_period_comparison_card", span = { GridItemSpan(2) }) {
                        PeriodComparisonCard(
                            entries = periodComparisons,
                            onOpenMarks = { onNavigate(MainTab.MARKS) }
                        )
                    }
                }

                if (dashboardBlocks.isEmpty()) {
                    item(key = "dashboard_empty_blocks", span = { GridItemSpan(2) }) {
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
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DashboardCustomize,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "На главном экране нет блоков",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isEditMode) {
                                        "Нажмите «+ Элемент» внизу, чтобы добавить нужные карточки"
                                    } else {
                                        "Откройте «Настройки → Внешний вид → Редактор главной», чтобы настроить экран"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = dashboardBlocks,
                    key = { _, block -> block.name },
                    span = { index, _ -> GridItemSpan(spans.getOrElse(index) { 2 }) }
                ) { index, block ->
                    val spanCount = spans.getOrElse(index) { 2 }
                    val partnerBlock = when {
                        spanCount != 1 -> null
                        index > 0 && spans.getOrElse(index - 1) { 2 } == 1 && (index == 1 || spans.getOrElse(index - 2) { 2 } == 2) ->
                            dashboardBlocks.getOrNull(index - 1)
                        else -> dashboardBlocks.getOrNull(index + 1)
                    }
                    val pairedCompactHeight: Dp? = when {
                        spanCount != 1 -> null
                        block == DashboardBlockType.GPA_CARD || block == DashboardBlockType.MEALS_CARD -> 140.dp
                        partnerBlock == DashboardBlockType.GPA_CARD || partnerBlock == DashboardBlockType.MEALS_CARD -> 140.dp
                        else -> 86.dp
                    }

                    val outlineShape = when (block) {
                        DashboardBlockType.PROFILE_HEADER -> ExpressiveHeroShape
                        DashboardBlockType.SCHEDULE, DashboardBlockType.HOMEWORK -> RoundedCornerShape(20.dp)
                        else -> ExpressiveCardShape
                    }

                    EditableDashboardBlockWrapper(
                        block = block,
                        isEditMode = isEditMode,
                        isBeingDragged = draggedBlock == block,
                        outlineShape = outlineShape,
                        modifier = Modifier.animateItemPlacement(
                            animationSpec = spring(dampingRatio = 0.9f, stiffness = 700f)
                        ),
                        onBoundsChanged = { rect ->
                            blockBounds[block] = rect
                        },
                        onDragStart = { startRootPos, cardBounds ->
                            isAddMenuOpen = false
                            draggedBlock = block
                            dragStartRootPos = startRootPos
                            dragInitialBounds = cardBounds
                            dragDelta = Offset.Zero
                            isOverTrash = false
                            lastSwappedWith = null
                        },
                        onDragDelta = { delta ->
                            dragDelta += delta
                            val pointerRoot = dragStartRootPos + dragDelta
                            val maxGhostPx = density.run { 340.dp.toPx() }
                            val ghostTopLeft = dragInitialBounds.topLeft + dragDelta
                            val ghostCenter = Offset(
                                ghostTopLeft.x + dragInitialBounds.width / 2f,
                                ghostTopLeft.y + dragInitialBounds.height.coerceAtMost(maxGhostPx) / 2f
                            )
                            val hoveringTrash = trashBoundsInRoot != Rect.Zero &&
                                (trashBoundsInRoot.contains(pointerRoot) || trashBoundsInRoot.contains(ghostCenter))
                            if (hoveringTrash != isOverTrash) {
                                if (hoveringTrash) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                isOverTrash = hoveringTrash
                            }

                            if (!hoveringTrash && draggedBlock != null) {
                                val prevTarget = lastSwappedWith
                                if (prevTarget != null && blockBounds[prevTarget]?.contains(pointerRoot) != true) {
                                    lastSwappedWith = null
                                }
                                val nowMs = SystemClock.uptimeMillis()
                                if (nowMs - lastSwapAtMs >= 165L) {
                                    val activeList = currentBlocks
                                    val fromIdx = activeList.indexOf(draggedBlock)
                                    val targetBlock = activeList.firstOrNull { candidate ->
                                        candidate != draggedBlock &&
                                            candidate != lastSwappedWith &&
                                            blockBounds[candidate]?.contains(pointerRoot) == true
                                    }
                                    val toIdx = if (targetBlock != null) activeList.indexOf(targetBlock) else -1
                                    if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                        lastSwapAtMs = nowMs
                                        lastSwappedWith = targetBlock
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onMoveBlock(fromIdx, toIdx)
                                    }
                                }
                            }
                        },
                        onDragEnd = {
                            val finishedBlock = draggedBlock
                            val shouldDelete = isOverTrash && finishedBlock != null
                            draggedBlock = null
                            dragDelta = Offset.Zero
                            isOverTrash = false
                            lastSwappedWith = null
                            if (shouldDelete && finishedBlock != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                blockBounds.remove(finishedBlock)
                                onRemoveBlock(finishedBlock)
                            }
                        }
                    ) {
                        DashboardBlockItemContent(
                            block = block,
                            pairedCompactHeight = pairedCompactHeight,
                            profile = profile,
                            scheduleToday = visibleScheduleToday,
                            scheduleTomorrow = visibleScheduleTomorrow,
                            homeworkList = visibleHomeworkList,
                            meals = meals,
                            dashboardDay = dashboardDay,
                            isCompactSchedule = isCompactSchedule,
                            activeGpa = activeGpa,
                            recentMarks = visibleRecentMarks,
                            subjectSummaries = subjectSummaries,
                            roundingLimits = roundingLimits,
                            showWeightedGpa = showWeightedGpa,
                            studyPeriodMode = studyPeriodMode,
                            sessionManager = sessionManager,
                            lessonNotesVersion = lessonNotesVersion,
                            todayIso = todayIso,
                            focusState = focusState,
                            isAntiStressMode = isAntiStressMode,
                            urgentDotsCount = urgentDotsCount,
                            advSettings = advSettings,
                            subjectCustomization = subjectCustomization,
                            sectionTitle = sectionTitle,
                            dayTitle = dayTitle,
                            hasTomorrowSection = hasTomorrowSection,
                            tomorrowAllHw = tomorrowAllHw,
                            tomorrowPendingHw = tomorrowPendingHw,
                            allPendingHw = allPendingHw,
                            displayedHw = displayedHw,
                            remainingCount = remainingCount,
                            isEditMode = isEditMode,
                            onNavigate = onNavigate,
                            onSelectDashboardDay = onSelectDashboardDay,
                            onOpenLessonDetails = onOpenLessonDetails,
                            onOpenHomeworkDetails = onOpenHomeworkDetails,
                            onToggleHomework = onToggleHomework,
                            onOpenMarkDetails = onOpenMarkDetails,
                            onOpenTestExecution = onOpenTestExecution,
                            onToggleAntiStressMode = onToggleAntiStressMode,
                            onTogglePomodoro = togglePomodoro25m,
                            onOpenSubjects = { showSubjectsSheet = true },
                            onOpenBackpack = { showTomorrowBackpackSheet = true },
                            onOpenPrivacyCurtain = { isPrivacyCurtainVisible = true },
                            vacationsCard = vacationsCard
                        )
                    }
                }
            }
        }

        // Плавающий перетаскиваемый элемент с тряской поверх всего контента
        val activeDragged = draggedBlock
        if (isEditMode && activeDragged != null && dragInitialBounds != Rect.Zero) {
            val ghostWidthDp = with(density) { dragInitialBounds.width.toDp() }
            val topLeftLocal = IntOffset(
                x = (dragInitialBounds.left + dragDelta.x - rootOriginInRoot.x).roundToInt(),
                y = (dragInitialBounds.top + dragDelta.y - rootOriginInRoot.y).roundToInt()
            )
            val draggedShape = when (activeDragged) {
                DashboardBlockType.PROFILE_HEADER -> ExpressiveHeroShape
                DashboardBlockType.SCHEDULE, DashboardBlockType.HOMEWORK -> RoundedCornerShape(20.dp)
                else -> ExpressiveCardShape
            }
            DraggedBlockFloatingOverlay(
                cardTopLeftOffset = topLeftLocal,
                cardWidthDp = ghostWidthDp,
                isOverTrash = isOverTrash,
                outlineShape = draggedShape
            ) {
                DashboardBlockItemContent(
                    block = activeDragged,
                    pairedCompactHeight = with(density) { dragInitialBounds.height.toDp() }.coerceAtMost(240.dp),
                    profile = profile,
                    scheduleToday = visibleScheduleToday,
                    scheduleTomorrow = visibleScheduleTomorrow,
                    homeworkList = visibleHomeworkList,
                    meals = meals,
                    dashboardDay = dashboardDay,
                    isCompactSchedule = isCompactSchedule,
                    activeGpa = activeGpa,
                    recentMarks = visibleRecentMarks,
                    subjectSummaries = subjectSummaries,
                    roundingLimits = roundingLimits,
                    showWeightedGpa = showWeightedGpa,
                    studyPeriodMode = studyPeriodMode,
                    sessionManager = sessionManager,
                    lessonNotesVersion = lessonNotesVersion,
                    todayIso = todayIso,
                    focusState = focusState,
                    isAntiStressMode = isAntiStressMode,
                    urgentDotsCount = urgentDotsCount,
                    advSettings = advSettings,
                    subjectCustomization = subjectCustomization,
                    sectionTitle = sectionTitle,
                    dayTitle = dayTitle,
                    hasTomorrowSection = hasTomorrowSection,
                    tomorrowAllHw = tomorrowAllHw,
                    tomorrowPendingHw = tomorrowPendingHw,
                    allPendingHw = allPendingHw,
                    displayedHw = displayedHw,
                    remainingCount = remainingCount,
                    isEditMode = true,
                    onNavigate = {},
                    onSelectDashboardDay = {},
                    onOpenLessonDetails = {},
                    onOpenHomeworkDetails = {},
                    onToggleHomework = {},
                    onOpenMarkDetails = {},
                    onOpenTestExecution = { _, _, _, _, _ -> },
                    onToggleAntiStressMode = {},
                    onTogglePomodoro = {},
                    onOpenSubjects = {},
                    onOpenBackpack = {},
                    onOpenPrivacyCurtain = {},
                    vacationsCard = vacationsCard
                )
            }
        }

        // Выпадающее меню «+ Элемент» и нижний док редактора
        if (isEditMode) {
            AddDashboardBlockMenu(
                visible = isAddMenuOpen && activeDragged == null,
                availableBlocks = availableToAdd,
                isLayoutModified = isLayoutModified,
                profile = profile,
                activeGpa = activeGpa,
                meals = meals,
                recentMarks = recentMarks,
                onSelectBlock = { chosen ->
                    isAddMenuOpen = false
                    onAddBlock(chosen)
                    pendingScrollToBlock = chosen
                },
                onResetDefault = {
                    onResetBlocks()
                    coroutineScope.launch { gridState.animateScrollToItem(0) }
                },
                onDismiss = { isAddMenuOpen = false },
                modifier = Modifier.align(Alignment.BottomCenter)
            )

            DashboardEditorDock(
                isDraggingBlock = activeDragged != null,
                isOverTrash = isOverTrash,
                availableToAddCount = availableToAdd.size,
                isAddMenuOpen = isAddMenuOpen,
                onDoneClick = onExitEditMode,
                onToggleAddMenu = { isAddMenuOpen = !isAddMenuOpen },
                onTrashBoundsChanged = { trashBoundsInRoot = it },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    if (showFlashcardsSheet) {
        FlashcardsSheet(
            onDismiss = { showFlashcardsSheet = false },
            initialSubject = briefingNextLesson?.subject.orEmpty(),
            initialTopic = briefingNextLesson?.topic?.take(120).orEmpty(),
            openCreateTabByDefault = false,
            sessionManager = sessionManager
        )
    }

    if (showSubjectsSheet) {
        SubjectCustomizationSheet(
            subjectSummaries = subjectSummaries,
            weekSchedule = weekSchedule,
            extraSubjects = (scheduleToday + scheduleTomorrow).map { it.subject } + homeworkList.map { it.subject },
            onDismiss = { showSubjectsSheet = false }
        )
    }

    if (showTomorrowBackpackSheet) {
        TomorrowBackpackChecklistSheet(
            tomorrowIso = nextSchoolDayInfo.targetIso,
            dayTitle = nextSchoolDayInfo.dayTitle,
            tomorrowLessons = visibleScheduleTomorrow,
            tomorrowHomework = tomorrowAllHw,
            subjectCustomization = subjectCustomization,
            onDismiss = { showTomorrowBackpackSheet = false }
        )
    }

    if (showOnDeskFocusSheet) {
        OnDeskFocusSheet(
            todayLessons = visibleScheduleToday,
            tomorrowLessons = visibleScheduleTomorrow,
            homeworkList = visibleHomeworkList,
            subjectSummaries = subjectSummaries,
            roundingLimits = roundingLimits,
            showWeightedGpa = showWeightedGpa,
            studyPeriodMode = studyPeriodMode,
            subjectCustomization = subjectCustomization,
            sessionManager = sessionManager,
            onOpenCalculator = onOpenMarkCalculator,
            onDismiss = { showOnDeskFocusSheet = false }
        )
    }

    if (showClassChatDigestDialog) {
        val digestTargetIso = nextSchoolDayInfo.targetIso
        val digestLessons = weekSchedule[digestTargetIso]?.takeIf { it.isNotEmpty() } ?: visibleScheduleTomorrow
        ClassChatDigestDialog(
            dateIso = digestTargetIso,
            lessons = digestLessons,
            homeworks = visibleHomeworkList,
            subjectCustomState = subjectCustomization,
            onDismiss = { showClassChatDigestDialog = false }
        )
    }

    if (isPrivacyCurtainVisible) {
        PrivacyCurtainOverlay(
            onReveal = { isPrivacyCurtainVisible = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun DashboardBlockItemContent(
    block: DashboardBlockType,
    pairedCompactHeight: Dp?,
    profile: StudentProfile,
    scheduleToday: List<LessonScheduleItem>,
    scheduleTomorrow: List<LessonScheduleItem>,
    homeworkList: List<HomeworkItem>,
    meals: MealsBalance,
    dashboardDay: DashboardDay,
    isCompactSchedule: Boolean,
    activeGpa: Double,
    recentMarks: List<MarkItem>,
    subjectSummaries: List<SubjectSummary> = emptyList(),
    roundingLimits: RoundingLimits = RoundingLimits(),
    showWeightedGpa: Boolean = true,
    studyPeriodMode: String = "AUTO",
    sessionManager: SessionManager? = null,
    lessonNotesVersion: Int = 0,
    todayIso: String = remember { java.time.LocalDate.now().toString() },
    focusState: FocusTimerState = FocusTimerState(),
    isAntiStressMode: Boolean = false,
    urgentDotsCount: Int = 0,
    advSettings: VibeAdvancedSettings = VibeAdvancedSettings(),
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    sectionTitle: String,
    dayTitle: String,
    hasTomorrowSection: Boolean,
    tomorrowAllHw: List<HomeworkItem>,
    tomorrowPendingHw: List<HomeworkItem>,
    allPendingHw: List<HomeworkItem>,
    displayedHw: List<HomeworkItem>,
    remainingCount: Int,
    isEditMode: Boolean,
    onNavigate: (MainTab) -> Unit,
    onSelectDashboardDay: (DashboardDay) -> Unit,
    onOpenLessonDetails: (LessonScheduleItem) -> Unit,
    onOpenHomeworkDetails: (HomeworkItem) -> Unit,
    onToggleHomework: (String) -> Unit,
    onOpenMarkDetails: (MarkItem) -> Unit,
    onOpenTestExecution: (url: String, title: String, homeworkEntryId: Long?, materialUuid: String?, lessonId: Long?) -> Unit = { _, _, _, _, _ -> },
    onToggleAntiStressMode: (Boolean) -> Unit = {},
    onTogglePomodoro: () -> Unit = {},
    onOpenSubjects: () -> Unit = {},
    onOpenBackpack: () -> Unit = {},
    onOpenPrivacyCurtain: () -> Unit = {},
    vacationsCard: @Composable (Boolean) -> Unit
) {
    when (block) {
        DashboardBlockType.PROFILE_HEADER -> {
            val openPrivacySheet = LocalOpenPrivacyModeSheet.current
            val profileHaptic = LocalHapticFeedback.current
            val headerGradient = Brush.verticalGradient(
                colors = listOf(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.14f)
                )
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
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
                        .background(headerGradient)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val initials = "${profile.firstName.firstOrNull() ?: 'М'}${profile.lastName.firstOrNull() ?: 'Э'}"
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .privacyCategoryBlur(
                                    category = PrivacyMaskCategory.NAME,
                                    shape = CircleShape,
                                    blurRadius = 10.dp
                                )
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = initials,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (profile.firstName.isNotBlank()) "Привет, ${profile.firstName}!" else "VibeДневник",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    letterSpacing = (-0.3).sp
                                ),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = {},
                                        onDoubleClick = {
                                            profileHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            openPrivacySheet()
                                        }
                                    )
                                    .privacyCategoryBlur(
                                        category = PrivacyMaskCategory.NAME,
                                        shape = RoundedCornerShape(8.dp),
                                        blurRadius = 10.dp
                                    )
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            if (profile.className.isNotBlank() || profile.schoolName.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (profile.className.isNotBlank()) {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.SCHOOL,
                                                shape = PillShape,
                                                blurRadius = 9.dp
                                            )
                                        ) {
                                            Text(
                                                text = profile.className,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    if (profile.schoolName.isNotBlank()) {
                                        Text(
                                            text = profile.schoolName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.SCHOOL,
                                                shape = RoundedCornerShape(6.dp),
                                                blurRadius = 9.dp
                                            )
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "Московская электронная школа",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = { if (!isEditMode) onToggleAntiStressMode(!isAntiStressMode) },
                            shape = PillShape,
                            color = if (isAntiStressMode) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                            },
                            border = if (isAntiStressMode) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
                            } else {
                                null
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Spa,
                                    contentDescription = null,
                                    tint = if (isAntiStressMode) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Без стресса",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isAntiStressMode) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isAntiStressMode) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }

                        Surface(
                            onClick = { if (!isEditMode) onTogglePomodoro() },
                            shape = PillShape,
                            color = if (focusState.isActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                            },
                            border = if (focusState.isActive) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                            } else {
                                null
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (focusState.isActive) Icons.Rounded.Stop else Icons.Rounded.Timer,
                                    contentDescription = null,
                                    tint = if (focusState.isActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (focusState.isActive) {
                                        "Фокус ${FocusTimerManager.formatClock(focusState.remainingSeconds)} • Стоп"
                                    } else {
                                        "Помодоро 25м"
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (focusState.isActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }

                        Surface(
                            onClick = { if (!isEditMode) onOpenSubjects() },
                            shape = PillShape,
                            color = if (subjectCustomization.hiddenSubjects.isNotEmpty() ||
                                subjectCustomization.customNames.isNotEmpty() ||
                                subjectCustomization.customEmojis.isNotEmpty() ||
                                subjectCustomization.customIconIds.isNotEmpty()
                            ) {
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Предметы",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Surface(
                            onClick = { if (!isEditMode) onOpenBackpack() },
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Checklist,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Рюкзак",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Surface(
                            onClick = { if (!isEditMode) onOpenPrivacyCurtain() },
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VisibilityOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Скрыть экран",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        DashboardBlockType.GPA_CARD -> {
            val heightModifier = if (pairedCompactHeight != null) {
                Modifier.height(pairedCompactHeight)
            } else {
                Modifier.defaultMinSize(minHeight = 120.dp)
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(heightModifier)
                    .expressiveBounceClick { if (!isEditMode) onNavigate(MainTab.MARKS) },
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
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = if (isEditMode) 28.dp else 0.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Ср. балл",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (activeGpa > 0.0) String.format(java.util.Locale.getDefault(), "%.2f", activeGpa) else "—",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFeatureSettings = "tnum",
                                letterSpacing = (-0.8).sp
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            color = if (activeGpa > 0.0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.MARKS,
                                shape = RoundedCornerShape(10.dp),
                                blurRadius = 11.dp
                            )
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = when {
                                urgentDotsCount > 0 -> {
                                    val dotWord = when {
                                        urgentDotsCount % 10 == 1 && urgentDotsCount % 100 != 11 -> "точка"
                                        urgentDotsCount % 10 in 2..4 && urgentDotsCount % 100 !in 12..14 -> "точки"
                                        else -> "точек"
                                    }
                                    "$urgentDotsCount $dotWord скоро"
                                }
                                activeGpa > 0.0 -> "Текущий период"
                                else -> "Оценок пока нет"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (urgentDotsCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                urgentDotsCount > 0 && isAntiStressMode -> MaterialTheme.colorScheme.secondary
                                urgentDotsCount > 0 -> ScoreOrange
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }

        DashboardBlockType.MEALS_CARD -> {
            val heightModifier = if (pairedCompactHeight != null) {
                Modifier.height(pairedCompactHeight)
            } else {
                Modifier.defaultMinSize(minHeight = 120.dp)
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(heightModifier)
                    .expressiveBounceClick { if (!isEditMode) onNavigate(MainTab.MEALS) },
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
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = if (isEditMode) 28.dp else 0.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Москвёнок",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Icon(
                                imageVector = Icons.Rounded.Restaurant,
                                contentDescription = null,
                                tint = MoskvionokBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = String.format(java.util.Locale.getDefault(), "%.2f ₽", meals.clientBalanceRub),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFeatureSettings = "tnum",
                                letterSpacing = (-0.8).sp
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = if (meals.hotMealSubscribed) "Горячее питание" else "Баланс счёта",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        DashboardBlockType.COLLEGE_STUDENT_CARD -> {
            val heightModifier = if (pairedCompactHeight != null) {
                Modifier.height(pairedCompactHeight)
            } else {
                Modifier.defaultMinSize(minHeight = 82.dp)
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(heightModifier)
                    .expressiveBounceClick { if (!isEditMode) onNavigate(MainTab.STUDENT_CARD) },
                shape = ExpressiveCardShape,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Badge,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Студенческий",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "QR и билет",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        DashboardBlockType.COLLEGE_GRADEBOOK_CARD -> {
            val heightModifier = if (pairedCompactHeight != null) {
                Modifier.height(pairedCompactHeight)
            } else {
                Modifier.defaultMinSize(minHeight = 82.dp)
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(heightModifier)
                    .expressiveBounceClick { if (!isEditMode) onNavigate(MainTab.GRADEBOOK) },
                shape = ExpressiveCardShape,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Зачётка",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = if (profile.gradeBookNumber.isNotBlank()) "№ ${profile.gradeBookNumber}" else "Аттестация и ГИА",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        DashboardBlockType.RECENT_MARKS -> {
            RecentMarksDashboardSection(
                recentMarks = recentMarks,
                isEditMode = isEditMode,
                onMarkClick = onOpenMarkDetails,
                onNavigateToMarks = { onNavigate(MainTab.MARKS) }
            )
        }

        DashboardBlockType.SCHEDULE -> {
            val currentSchedule = if (dashboardDay == DashboardDay.TODAY) scheduleToday else scheduleTomorrow
            val isInspection = LocalInspectionMode.current
            var nowTime by remember { mutableStateOf(LocalTime.now()) }
            LaunchedEffect(dashboardDay, currentSchedule) {
                if (dashboardDay == DashboardDay.TODAY && !isInspection) {
                    while (true) {
                        nowTime = LocalTime.now()
                        delay(15_000L)
                    }
                }
            }
            val smartMatch = remember(currentSchedule, dashboardDay, nowTime, isInspection) {
                if (dashboardDay == DashboardDay.TODAY) {
                    resolveSmartNextLesson(
                        lessons = currentSchedule,
                        nowTime = nowTime,
                        allowOngoingFlagFallback = isInspection
                    )
                } else {
                    null
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isEditMode) 10.dp else 0.dp,
                        vertical = if (isEditMode) 10.dp else 2.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = if (isEditMode) 36.dp else 0.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Расписание",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )

                    ExpressiveChipSegmentedToggle(
                        items = listOf(DashboardDay.TODAY, DashboardDay.TOMORROW),
                        selectedItem = dashboardDay,
                        onItemSelected = { if (!isEditMode) onSelectDashboardDay(it) },
                        label = { when (it) { DashboardDay.TODAY -> "Сегодня"; DashboardDay.TOMORROW -> "Завтра" } }
                    )
                }

                if (smartMatch != null) {
                    SmartNextLessonCard(
                        match = smartMatch,
                        subjectSummaries = subjectSummaries,
                        homeworkList = homeworkList,
                        roundingLimits = roundingLimits,
                        showWeightedGpa = showWeightedGpa,
                        studyPeriodMode = studyPeriodMode,
                        isAntiStressMode = isAntiStressMode,
                        sessionManager = sessionManager,
                        lessonNotesVersion = lessonNotesVersion,
                        todayIso = todayIso,
                        isEditMode = isEditMode,
                        subjectCustomization = subjectCustomization,
                        onOpenLessonDetails = onOpenLessonDetails,
                        onOpenHomeworkDetails = onOpenHomeworkDetails,
                        onToggleHomework = onToggleHomework,
                        onOpenTestExecution = onOpenTestExecution
                    )
                }

                if (currentSchedule.isEmpty()) {
                    ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                        title = "Здесь ничего нет",
                        subtitle = "На выбранный день уроков в расписании нет",
                        icon = Icons.Rounded.EventBusy
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        currentSchedule.forEach { lesson ->
                            LessonCard(
                                lesson = lesson,
                                isCompact = isCompactSchedule,
                                advSettings = advSettings,
                                subjectCustomization = subjectCustomization,
                                onClick = { if (!isEditMode) onOpenLessonDetails(lesson) }
                            )
                        }
                    }
                }
            }
        }

        DashboardBlockType.HOMEWORK -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isEditMode) 10.dp else 0.dp,
                        vertical = if (isEditMode) 10.dp else 0.dp
                    )
            ) {
                DashboardHomeworkSection(
                    sectionTitle = sectionTitle,
                    dayTitle = dayTitle,
                    hasTomorrowSection = hasTomorrowSection,
                    tomorrowAllHw = tomorrowAllHw,
                    tomorrowPendingHw = tomorrowPendingHw,
                    allPendingHw = allPendingHw,
                    displayedHw = displayedHw,
                    remainingCount = remainingCount,
                    totalHomeworkCount = homeworkList.size,
                    subjectCustomization = subjectCustomization,
                    headerEndPadding = if (isEditMode) 36.dp else 0.dp,
                    onNavigateToHomework = { if (!isEditMode) onNavigate(MainTab.HOMEWORK) },
                    onOpenHomeworkDetails = { if (!isEditMode) onOpenHomeworkDetails(it) },
                    onToggleHomework = { if (!isEditMode) onToggleHomework(it) }
                )
            }
        }

        DashboardBlockType.VACATIONS -> {
            vacationsCard(isEditMode)
        }
    }
}

private data class SmartLessonMatch(
    val lesson: LessonScheduleItem,
    val isOngoing: Boolean,
    val minutesDelta: Int,
    val progress: Float
)

private data class SmartNextLessonCdzTarget(
    val url: String,
    val title: String,
    val homeworkEntryId: Long?,
    val materialUuid: String?,
    val lessonId: Long?
)

private fun parseLessonTime(raw: String): LocalTime? {
    val normalized = raw.trim().replace('.', ':')
    val parts = normalized.split(':')
    if (parts.size < 2) return null
    val h = parts[0].trim().toIntOrNull() ?: return null
    val m = parts[1].trim().take(2).toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return LocalTime.of(h, m)
}

private fun resolveSmartNextLesson(
    lessons: List<LessonScheduleItem>,
    nowTime: LocalTime = LocalTime.now(),
    allowOngoingFlagFallback: Boolean = false
): SmartLessonMatch? {
    val active = lessons
        .filter { !it.isCanceled }
        .sortedWith(
            compareBy<LessonScheduleItem> { parseLessonTime(it.startTime)?.toSecondOfDay() ?: Int.MAX_VALUE }
                .thenBy { it.lessonNumber }
        )
    if (active.isEmpty()) return null

    val nowSec = nowTime.toSecondOfDay()

    for (lesson in active) {
        val sTime = parseLessonTime(lesson.startTime) ?: continue
        val eTime = parseLessonTime(lesson.endTime) ?: continue
        val sSec = sTime.toSecondOfDay()
        val eSec = eTime.toSecondOfDay()
        if (eSec > sSec && nowSec in sSec until eSec) {
            val remSec = (eSec - nowSec).coerceAtLeast(1)
            val remMin = ((remSec + 59) / 60).coerceAtLeast(1)
            val progress = ((nowSec - sSec).toFloat() / (eSec - sSec).toFloat()).coerceIn(0f, 1f)
            return SmartLessonMatch(
                lesson = lesson,
                isOngoing = true,
                minutesDelta = remMin,
                progress = progress
            )
        }
    }

    val nextUpcoming = active.firstOrNull { lesson ->
        val sTime = parseLessonTime(lesson.startTime) ?: return@firstOrNull false
        sTime.toSecondOfDay() > nowSec
    }
    if (nextUpcoming != null) {
        val sSec = parseLessonTime(nextUpcoming.startTime)?.toSecondOfDay() ?: nowSec
        val waitMin = ((sSec - nowSec + 59) / 60).coerceAtLeast(1)
        return SmartLessonMatch(
            lesson = nextUpcoming,
            isOngoing = false,
            minutesDelta = waitMin,
            progress = 0f
        )
    }

    if (allowOngoingFlagFallback) {
        val flagged = active.firstOrNull { it.isOngoing }
        if (flagged != null) {
            return SmartLessonMatch(
                lesson = flagged,
                isOngoing = true,
                minutesDelta = 20,
                progress = 0.55f
            )
        }
    }
    return null
}

private fun subjectsMatchForSmartCard(a: String, b: String): Boolean {
    val cleanA = a.trim()
    val cleanB = b.trim()
    if (cleanA.isEmpty() || cleanB.isEmpty()) return false
    if (cleanA.equals(cleanB, ignoreCase = true)) return true
    return cleanA.length >= 4 && cleanB.length >= 4 &&
        (cleanA.contains(cleanB, ignoreCase = true) || cleanB.contains(cleanA, ignoreCase = true))
}

private fun findSubjectSummaryForLesson(
    lesson: LessonScheduleItem,
    summaries: List<SubjectSummary>
): SubjectSummary? {
    if (lesson.subjectId > 0L) {
        summaries.firstOrNull { it.subjectId == lesson.subjectId }?.let { return it }
    }
    summaries.firstOrNull { it.subject.trim().equals(lesson.subject.trim(), ignoreCase = true) }?.let { return it }
    return summaries.firstOrNull { subjectsMatchForSmartCard(it.subject, lesson.subject) }
}

private fun findTodayHomeworkForLesson(
    lesson: LessonScheduleItem,
    homeworkList: List<HomeworkItem>,
    todayIso: String
): HomeworkItem? {
    val lessonNumericId = lesson.id.replace("ev_", "").substringBefore("_").toLongOrNull()
    val byLessonId = if (lessonNumericId != null && lessonNumericId > 0L) {
        homeworkList.filter { it.lessonId == lessonNumericId }
    } else {
        emptyList()
    }
    if (byLessonId.isNotEmpty()) {
        return byLessonId.firstOrNull { !it.isDone } ?: byLessonId.first()
    }

    val byTodayAndSubject = homeworkList.filter { hw ->
        val onToday = hw.matchesToday() ||
            hw.rawTargetDate.substringBefore("T").trim() == todayIso ||
            hw.rawDueDate.substringBefore("T").trim() == todayIso
        val sameSubj = (hw.subjectId > 0L && lesson.subjectId > 0L && hw.subjectId == lesson.subjectId) ||
            subjectsMatchForSmartCard(hw.subject, lesson.subject)
        onToday && sameSubj
    }
    return byTodayAndSubject.firstOrNull { !it.isDone } ?: byTodayAndSubject.firstOrNull()
}

private fun formatWaitDurationRu(minutes: Int): String {
    val safe = minutes.coerceAtLeast(1)
    if (safe < 60) return "$safe мин"
    val hours = safe / 60
    val remMins = safe % 60
    return if (remMins == 0) "$hours ч" else "$hours ч $remMins мин"
}

private fun isMarkPoint(mark: MarkItem): Boolean =
    mark.isPoint || !mark.pointDate.isNullOrBlank() || mark.rawValue.endsWith(".") || mark.rawValue == "."

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartNextLessonCard(
    match: SmartLessonMatch,
    subjectSummaries: List<SubjectSummary>,
    homeworkList: List<HomeworkItem>,
    roundingLimits: RoundingLimits,
    showWeightedGpa: Boolean,
    studyPeriodMode: String = "AUTO",
    isAntiStressMode: Boolean,
    sessionManager: SessionManager?,
    lessonNotesVersion: Int,
    todayIso: String,
    isEditMode: Boolean,
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    onOpenLessonDetails: (LessonScheduleItem) -> Unit,
    onOpenHomeworkDetails: (HomeworkItem) -> Unit,
    onToggleHomework: (String) -> Unit,
    onOpenTestExecution: (url: String, title: String, homeworkEntryId: Long?, materialUuid: String?, lessonId: Long?) -> Unit
) {
    val lesson = match.lesson
    val isDark = LocalIsDarkTheme.current
    val context = LocalContext.current

    val subjectSummary = remember(lesson, subjectSummaries) {
        findSubjectSummaryForLesson(lesson, subjectSummaries)
    }
    val subjectAvg = remember(subjectSummary, showWeightedGpa, studyPeriodMode) {
        subjectSummary?.getCurrentPeriodAverage(showWeightedGpa, periodMode = studyPeriodMode)?.takeIf { it > 0.0 }
            ?: subjectSummary?.getEffectiveAverage(showWeightedGpa)?.takeIf { it > 0.0 }
    }
    val relevantMarks = remember(subjectSummary, lesson.marks) {
        subjectSummary?.marks?.takeIf { it.isNotEmpty() } ?: lesson.marks
    }
    val activePointDaysLeft = remember(relevantMarks, todayIso) {
        relevantMarks
            .filter { isMarkPoint(it) && !it.isPointExpired }
            .mapNotNull { m ->
                val target = m.pointDate?.takeIf { it.isNotBlank() } ?: m.date
                DateUtils.daysUntilIso(target, todayIso)
            }
            .filter { it >= 0 }
            .minOrNull()
    }
    val activePointsCount = remember(relevantMarks) {
        relevantMarks.count { isMarkPoint(it) && !it.isPointExpired }
    }
    val expiredPointsCount = remember(relevantMarks) {
        relevantMarks.count { isMarkPoint(it) && it.isPointExpired }
    }
    val lowMarksCount = remember(relevantMarks) {
        relevantMarks.count { (!isMarkPoint(it) || it.isPointExpired) && it.effectiveValue in 2..3 }
    }

    val matchedHomework = remember(lesson, homeworkList, todayIso) {
        findTodayHomeworkForLesson(lesson, homeworkList, todayIso)
    }
    val lessonNumericId = remember(lesson.id) {
        lesson.id.replace("ev_", "").substringBefore("_").toLongOrNull()
    }
    val cdzTarget = remember(matchedHomework, lesson, lessonNumericId) {
        val hwMat = matchedHomework?.testMaterials?.firstOrNull { !it.url.isNullOrBlank() }
        val hwUrl = matchedHomework?.digitalTestUrl?.takeIf { it.isNotBlank() }
        val lessonMat = lesson.testMaterials.firstOrNull { !it.url.isNullOrBlank() }
        when {
            hwMat != null -> SmartNextLessonCdzTarget(
                url = hwMat.url.orEmpty(),
                title = "${lesson.subject}: ${hwMat.title}".trimEnd(':', ' '),
                homeworkEntryId = hwMat.homeworkEntryId ?: matchedHomework.homeworkEntryId ?: matchedHomework.homeworkEntryStudentId,
                materialUuid = hwMat.materialUuid ?: matchedHomework.materialRefs?.firstOrNull()?.uuid,
                lessonId = matchedHomework.lessonId ?: lessonNumericId
            )
            hwUrl != null -> SmartNextLessonCdzTarget(
                url = hwUrl,
                title = "${lesson.subject}: ЦДЗ".trimEnd(':', ' '),
                homeworkEntryId = matchedHomework.homeworkEntryId ?: matchedHomework.homeworkEntryStudentId,
                materialUuid = matchedHomework.materialRefs?.firstOrNull()?.uuid,
                lessonId = matchedHomework.lessonId ?: lessonNumericId
            )
            lessonMat != null -> SmartNextLessonCdzTarget(
                url = lessonMat.url.orEmpty(),
                title = "${lesson.subject}: ${lessonMat.title}".trimEnd(':', ' '),
                homeworkEntryId = lessonMat.homeworkEntryId,
                materialUuid = lessonMat.materialUuid,
                lessonId = lessonNumericId
            )
            else -> null
        }
    }

    val noteKey = remember(lesson, todayIso) {
        ScheduleExportHelper.buildLessonNoteKey(lesson, todayIso)
    }
    val (noteText, notePhotoPath) = remember(noteKey, lessonNotesVersion, sessionManager) {
        sessionManager?.getLessonNote(noteKey) ?: ("" to "")
    }
    val notePhotoFile = remember(notePhotoPath) {
        notePhotoPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    }

    val cardContainerColor = if (match.isOngoing) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val cardBorderColor = if (match.isOngoing) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ExpressiveHeroShape)
            .clickable(enabled = !isEditMode) { onOpenLessonDetails(lesson) },
        shape = ExpressiveHeroShape,
        border = BorderStroke(if (match.isOngoing) 1.dp else 0.75.dp, cardBorderColor),
        colors = CardDefaults.cardColors(containerColor = cardContainerColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Transparent)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top status badge + lesson number
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val badgeBg = if (match.isOngoing) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer
                }
                val badgeFg = if (match.isOngoing) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onTertiaryContainer
                }
                val badgeText = if (match.isOngoing) {
                    "Сейчас идёт · осталось ${match.minutesDelta} мин"
                } else {
                    "Следующий урок · через ${formatWaitDurationRu(match.minutesDelta)}"
                }

                Surface(
                    shape = PillShape,
                    color = badgeBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (match.isOngoing) Icons.Rounded.PlayCircle else Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.Bold,
                            color = badgeFg
                        )
                    }
                }

                if (lesson.lessonNumber > 0) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, cardBorderColor)
                    ) {
                        Text(
                            text = "${lesson.lessonNumber} ур.",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Lesson title + time, room, teacher
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SubjectExpressiveIconBadge(
                        subjectName = lesson.subject,
                        state = subjectCustomization,
                        size = 30.dp
                    )
                    Text(
                        text = SubjectCustomizationStore.formatNameWithoutEmoji(
                            lesson.subject.ifBlank { "Урок" },
                            subjectCustomization
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (lesson.startTime.isNotBlank() && lesson.endTime.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccessTime,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${lesson.startTime}–${lesson.endTime}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (lesson.room.isNotBlank() && lesson.room != "—") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MeetingRoom,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "каб. ${lesson.room}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val teacherShort = ru.mesh.expressive.util.ProfileNameFormatter.formatTeacherNamePatronymic(lesson.teacherName)
                    if (teacherShort.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = teacherShort,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (match.isOngoing) {
                LinearProgressIndicator(
                    progress = { match.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(PillShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f)
                )
            }

            // Subject status row: GPA + urgent dots / low marks warning (if !isAntiStressMode)
            val showSubjectWarnings = !isAntiStressMode &&
                (activePointsCount > 0 || expiredPointsCount > 0 || lowMarksCount > 0 || (subjectAvg != null && subjectAvg < roundingLimits.three))
            if (subjectAvg != null || showSubjectWarnings) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (subjectAvg != null) {
                        val (gpaBg, gpaFg) = if (isAntiStressMode) {
                            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            when {
                                subjectAvg >= roundingLimits.five ->
                                    (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to (if (isDark) ScoreGreenDark else ScoreGreenLight)
                                subjectAvg >= roundingLimits.four ->
                                    (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to (if (isDark) ScoreBlueDark else ScoreBlueLight)
                                subjectAvg >= roundingLimits.three ->
                                    (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
                                else ->
                                    (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to (if (isDark) ScoreRedDark else ScoreRedLight)
                            }
                        }
                        Surface(
                            shape = PillShape,
                            color = gpaBg
                        ) {
                            Text(
                                text = "Ср. балл: ${String.format(Locale.US, "%.2f", subjectAvg)}",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.Bold,
                                color = gpaFg
                            )
                        }
                    }

                    if (!isAntiStressMode) {
                        when {
                            activePointDaysLeft != null && activePointDaysLeft <= 3 -> {
                                val ptBg = if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                                val ptFg = if (isDark) ScoreOrangeDark else ScoreOrangeLight
                                val label = if (activePointDaysLeft == 0) {
                                    "Точка истекает сегодня"
                                } else {
                                    "Точка через $activePointDaysLeft дн."
                                }
                                Surface(shape = PillShape, color = ptBg) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = ptFg,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = ptFg
                                        )
                                    }
                                }
                            }
                            expiredPointsCount > 0 -> {
                                val errBg = if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                                val errFg = if (isDark) ScoreRedDark else ScoreRedLight
                                Surface(shape = PillShape, color = errBg) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = errFg,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "Просрочена точка ($expiredPointsCount)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = errFg
                                        )
                                    }
                                }
                            }
                            activePointsCount > 0 -> {
                                val ptBg = if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                                val ptFg = if (isDark) ScoreOrangeDark else ScoreOrangeLight
                                Surface(shape = PillShape, color = ptBg) {
                                    Text(
                                        text = "Активных точек: $activePointsCount",
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ptFg
                                    )
                                }
                            }
                        }

                        if (lowMarksCount > 0) {
                            val lowBg = if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                            val lowFg = if (isDark) ScoreRedDark else ScoreRedLight
                            Surface(shape = PillShape, color = lowBg) {
                                Text(
                                    text = "Есть 2/3 ($lowMarksCount)",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = lowFg
                                )
                            }
                        } else if (subjectAvg != null && subjectAvg < roundingLimits.three) {
                            val lowBg = if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                            val lowFg = if (isDark) ScoreRedDark else ScoreRedLight
                            Surface(shape = PillShape, color = lowBg) {
                                Text(
                                    text = "Ниже ${String.format(Locale.US, "%.2f", roundingLimits.three)}",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = lowFg
                                )
                            }
                        }
                    }
                }
            }

            // Attached Homework & ЦДЗ row
            val hwDescription = matchedHomework?.description?.trim()?.takeIf { it.isNotBlank() }
                ?: lesson.homework?.trim()?.takeIf { it.isNotBlank() }
                ?: ""
            val hasAnyCdz = cdzTarget != null || matchedHomework?.hasDigitalTest == true || lesson.testMaterials.isNotEmpty()
            if (matchedHomework != null || hwDescription.isNotBlank() || hasAnyCdz) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (matchedHomework != null) {
                                ExpressiveHomeworkCheckToggle(
                                    checked = matchedHomework.isDone,
                                    onToggle = { if (!isEditMode) onToggleHomework(matchedHomework.id) }
                                )
                            } else {
                                Spacer(modifier = Modifier.width(10.dp))
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !isEditMode) {
                                        if (matchedHomework != null) {
                                            onOpenHomeworkDetails(matchedHomework)
                                        } else {
                                            onOpenLessonDetails(lesson)
                                        }
                                    }
                                    .padding(vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = if (matchedHomework?.isDone == true) "Домашка выполнена" else "Домашнее задание",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = hwDescription.ifBlank { "Цифровое домашнее задание (ЦДЗ)" },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        textDecoration = if (matchedHomework?.isDone == true) TextDecoration.LineThrough else TextDecoration.None
                                    ),
                                    color = if (matchedHomework?.isDone == true) {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (cdzTarget != null || hasAnyCdz) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    onClick = {
                                        if (!isEditMode) {
                                            if (cdzTarget != null) {
                                                onOpenTestExecution(
                                                    cdzTarget.url,
                                                    cdzTarget.title,
                                                    cdzTarget.homeworkEntryId,
                                                    cdzTarget.materialUuid,
                                                    cdzTarget.lessonId
                                                )
                                            } else if (matchedHomework != null) {
                                                onOpenHomeworkDetails(matchedHomework)
                                            } else {
                                                onOpenLessonDetails(lesson)
                                            }
                                        }
                                    },
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.tertiaryContainer
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Решить ЦДЗ",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Saved Note / Photo preview pill
            if (noteText.isNotBlank() || notePhotoFile != null) {
                Surface(
                    onClick = { if (!isEditMode) onOpenLessonDetails(lesson) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.58f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (notePhotoFile != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(notePhotoFile)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "Фото заметки к уроку",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = if (noteText.isNotBlank()) {
                                "Заметка к уроку: ${noteText.trim()}"
                            } else {
                                "Заметка к уроку: прикреплено фото конспекта"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SegmentedPill(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
        label = "pillBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "pillText"
    )

    Box(
        modifier = Modifier
            .clip(PillShape)
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = textColor
        )
    }
}

private fun isLessonCurrentlyOngoing(lesson: LessonScheduleItem): Boolean {
    if (lesson.isCanceled) return false
    if (lesson.isOngoing) return true
    return try {
        val now = java.util.Calendar.getInstance()
        if (lesson.date.isNotBlank()) {
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(now.time)
            if (lesson.date != today) return false
        }
        val currentSeconds = now.get(java.util.Calendar.HOUR_OF_DAY) * 3600 +
            now.get(java.util.Calendar.MINUTE) * 60 +
            now.get(java.util.Calendar.SECOND)
        val startParts = lesson.startTime.split(":")
        val endParts = lesson.endTime.split(":")
        if (startParts.size >= 2 && endParts.size >= 2) {
            val startSeconds = (startParts[0].trim().toInt() * 60 + startParts[1].trim().toInt()) * 60
            val endSeconds = (endParts[0].trim().toInt() * 60 + endParts[1].trim().toInt()) * 60
            currentSeconds in startSeconds until endSeconds
        } else {
            false
        }
    } catch (_: Exception) {
        false
    }
}

private fun calculateLessonProgress(startTime: String, endTime: String): Float {
    return try {
        val now = java.util.Calendar.getInstance()
        val currentSeconds = now.get(java.util.Calendar.HOUR_OF_DAY) * 3600 +
            now.get(java.util.Calendar.MINUTE) * 60 +
            now.get(java.util.Calendar.SECOND)
        val startParts = startTime.split(":")
        val endParts = endTime.split(":")
        if (startParts.size >= 2 && endParts.size >= 2) {
            val startSeconds = (startParts[0].trim().toInt() * 60 + startParts[1].trim().toInt()) * 60
            val endSeconds = (endParts[0].trim().toInt() * 60 + endParts[1].trim().toInt()) * 60
            if (endSeconds > startSeconds) {
                return ((currentSeconds - startSeconds).toFloat() / (endSeconds - startSeconds).toFloat())
                    .coerceIn(0f, 1f)
            }
        }
        0f
    } catch (_: Exception) {
        0f
    }
}

@Composable
private fun rememberLessonProgress(startTime: String, endTime: String): Float {
    var rawProgress by remember(startTime, endTime) {
        mutableFloatStateOf(calculateLessonProgress(startTime, endTime))
    }
    LaunchedEffect(startTime, endTime) {
        while (true) {
            rawProgress = calculateLessonProgress(startTime, endTime)
            kotlinx.coroutines.delay(10_000L)
        }
    }
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessLow
        ),
        label = "lesson_progress"
    )
    return animatedProgress
}

@Composable
private fun TeacherReplacedBadge(isDark: Boolean) {
    val replaceColor = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
    val replaceBg = if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = replaceBg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SwapHoriz,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = replaceColor
            )
            Text(
                text = "Замена учителя",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = replaceColor
            )
        }
    }
}

@Composable
private fun LessonMarkBadgeItem(
    text: String,
    isPoint: Boolean,
    compact: Boolean
) {
    Surface(
        shape = RoundedCornerShape(if (compact) 8.dp else 10.dp),
        color = if (isPoint) ScoreOrangeContainer else MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.privacyCategoryBlur(
            category = PrivacyMaskCategory.MARKS,
            shape = RoundedCornerShape(if (compact) 8.dp else 10.dp),
            blurRadius = 8.dp
        )
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(
                horizontal = 8.dp,
                vertical = if (compact) 2.dp else 4.dp
            ),
            fontWeight = FontWeight.Bold,
            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            color = if (isPoint) ScoreOrange else MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

@Composable
private fun LessonMarksRow(
    lesson: LessonScheduleItem,
    compact: Boolean
) {
    if (lesson.marks.isNotEmpty()) {
        val showPrefix = !compact && lesson.marks.size == 1
        lesson.marks.forEach { m ->
            val isPt = m.isPoint || m.rawValue.endsWith(".") || m.rawValue == "."
            val baseText = when {
                m.rawValue.isNotBlank() -> m.rawValue
                isPt -> if (m.value > 0) "${m.value}." else "•"
                m.value > 0 -> "${m.value}"
                else -> "•"
            }
            val weightSuper = if (m.weight > 1.0) formatWeightSuperscript(m.weight) else ""
            val prefix = if (showPrefix) (if (isPt) "Точка: " else "Оценка: ") else ""
            LessonMarkBadgeItem(
                text = "$prefix$baseText$weightSuper",
                isPoint = isPt,
                compact = compact
            )
        }
    } else {
        val hasMark = lesson.mark != null || lesson.isPoint || !lesson.rawMark.isNullOrBlank()
        if (hasMark) {
            val isPt = lesson.isPoint || lesson.rawMark?.endsWith(".") == true || lesson.rawMark == "."
            val baseText = when {
                !lesson.rawMark.isNullOrBlank() -> lesson.rawMark
                isPt -> if (lesson.mark != null) "${lesson.mark}." else "•"
                lesson.mark != null -> "${lesson.mark}"
                else -> "•"
            }
            val weightSuper = if (lesson.markWeight > 1.0) formatWeightSuperscript(lesson.markWeight) else ""
            val prefix = if (!compact) (if (isPt) "Точка: " else "Оценка: ") else ""
            LessonMarkBadgeItem(
                text = "$prefix$baseText$weightSuper",
                isPoint = isPt,
                compact = compact
            )
        }
    }
}

@Composable
fun LessonCard(
    lesson: LessonScheduleItem,
    isCompact: Boolean = false,
    advSettings: VibeAdvancedSettings = VibeAdvancedSettings(),
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    onClick: (() -> Unit)? = null
) {
    val displaySubject = remember(lesson.subject, subjectCustomization) {
        SubjectCustomizationStore.formatNameWithoutEmoji(lesson.subject, subjectCustomization)
    }
    val teacherShort = remember(lesson.teacherName) {
        ru.mesh.expressive.util.ProfileNameFormatter.formatTeacherNamePatronymic(lesson.teacherName)
    }
    val isDark = LocalIsDarkTheme.current
    val showReplacedBadge = ScheduleChangeDetector.shouldShowReplacementBadgeInUi(lesson, advSettings)
    var isOngoing by remember(lesson.id, lesson.date, lesson.startTime, lesson.endTime, lesson.isOngoing, lesson.isCanceled) {
        mutableStateOf(isLessonCurrentlyOngoing(lesson))
    }
    LaunchedEffect(lesson.id, lesson.date, lesson.startTime, lesson.endTime, lesson.isOngoing, lesson.isCanceled) {
        while (true) {
            isOngoing = isLessonCurrentlyOngoing(lesson)
            kotlinx.coroutines.delay(10_000L)
        }
    }
    if (isCompact) {
        val compactShape = RoundedCornerShape(14.dp)
        val compactColor = if (isOngoing)
            MaterialTheme.colorScheme.primaryContainer
        else
            MaterialTheme.colorScheme.surfaceContainerLow
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(compactShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            shape = compactShape,
            border = BorderStroke(
                if (isOngoing) 1.dp else 0.75.dp,
                if (isOngoing) MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f)
            ),
            colors = CardDefaults.cardColors(
                containerColor = if (isOngoing)
                    MaterialTheme.colorScheme.primaryContainer
                else
                    MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (isOngoing) {
                    val progress = rememberLessonProgress(lesson.startTime, lesson.endTime)
                    Box(modifier = Modifier.matchParentSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fraction = progress)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                        )
                    }
                    Box(
                        modifier = Modifier.matchParentSize(),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction = progress)
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)
                                    )
                            )
                        }
                    }
                }
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (isOngoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${lesson.lessonNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isOngoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${lesson.startTime}–${lesson.endTime}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.LESSONS,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 8.dp
                            )
                        )
                        if (lesson.room.isNotBlank() && lesson.room != "—") {
                            Text(
                                text = " • ${lesson.room}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.LESSONS,
                                    shape = RoundedCornerShape(6.dp),
                                    blurRadius = 8.dp
                                )
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        SubjectExpressiveIconBadge(
                            subjectName = lesson.subject,
                            state = subjectCustomization,
                            size = 22.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = displaySubject,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.LESSONS,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 9.dp
                            )
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LessonAttendanceBadge(status = lesson.attendanceStatus, compact = true)
                        LessonMarksRow(lesson = lesson, compact = true)
                    }
                }

                if (teacherShort.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = teacherShort,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(start = 32.dp)
                            .privacyCategoryBlur(
                                category = PrivacyMaskCategory.LESSONS,
                                shape = RoundedCornerShape(5.dp),
                                blurRadius = 8.dp
                            )
                    )
                }

                if (showReplacedBadge) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TeacherReplacedBadge(isDark = isDark)
                }

                if (!lesson.homework.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    ru.mesh.expressive.ui.components.LinkifiedText(
                        text = "ДЗ: ${lesson.homework}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.privacyCategoryBlur(
                            category = PrivacyMaskCategory.HOMEWORK,
                            shape = RoundedCornerShape(6.dp),
                            blurRadius = 9.dp
                        )
                    )
                }
            }
        }
    }
    } else {
        // Standard view: cabinet moved to time row, teacher removed completely
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ExpressiveCardShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            shape = ExpressiveCardShape,
            border = BorderStroke(
                if (isOngoing) 1.dp else 0.75.dp,
                if (isOngoing) MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f)
            ),
            colors = CardDefaults.cardColors(
                containerColor = if (isOngoing)
                    MaterialTheme.colorScheme.primaryContainer
                else
                    MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (isOngoing) {
                    val progress = rememberLessonProgress(lesson.startTime, lesson.endTime)
                    Box(modifier = Modifier.matchParentSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fraction = progress)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                        )
                    }
                    Box(
                        modifier = Modifier.matchParentSize(),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.5.dp)
                                .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction = progress)
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)
                                    )
                            )
                        }
                    }
                }
                Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (isOngoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${lesson.lessonNumber}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isOngoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        val timeAndRoom = buildString {
                            append("${lesson.startTime} – ${lesson.endTime}")
                            if (lesson.room.isNotBlank() && lesson.room != "—") {
                                append(" • ${lesson.room}")
                            }
                        }
                        Text(
                            text = timeAndRoom,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.LESSONS,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 8.dp
                            )
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LessonAttendanceBadge(status = lesson.attendanceStatus, compact = false)
                        LessonMarksRow(lesson = lesson, compact = false)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SubjectExpressiveIconBadge(
                        subjectName = lesson.subject,
                        state = subjectCustomization,
                        size = 28.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = displaySubject,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .privacyCategoryBlur(
                                category = PrivacyMaskCategory.LESSONS,
                                shape = RoundedCornerShape(8.dp),
                                blurRadius = 10.dp
                            )
                    )
                    if (isOngoing) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = "ИДЕТ СЕЙЧАС",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }

                if (teacherShort.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = teacherShort,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.privacyCategoryBlur(
                            category = PrivacyMaskCategory.LESSONS,
                            shape = RoundedCornerShape(6.dp),
                            blurRadius = 8.dp
                        )
                    )
                }

                if (showReplacedBadge) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TeacherReplacedBadge(isDark = isDark)
                }

                if (!lesson.homework.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .privacyCategoryBlur(
                                category = PrivacyMaskCategory.HOMEWORK,
                                shape = RoundedCornerShape(10.dp),
                                blurRadius = 10.dp
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ДЗ: ",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            ru.mesh.expressive.ui.components.LinkifiedText(
                                text = lesson.homework,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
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
private fun DashboardHomeworkSection(
    sectionTitle: String,
    dayTitle: String,
    hasTomorrowSection: Boolean,
    tomorrowAllHw: List<HomeworkItem>,
    tomorrowPendingHw: List<HomeworkItem>,
    allPendingHw: List<HomeworkItem>,
    displayedHw: List<HomeworkItem>,
    remainingCount: Int,
    totalHomeworkCount: Int,
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    headerEndPadding: Dp = 0.dp,
    onNavigateToHomework: () -> Unit,
    onOpenHomeworkDetails: (HomeworkItem) -> Unit,
    onToggleHomework: (String) -> Unit
) {
    var isExpanded by rememberSaveable(sectionTitle, hasTomorrowSection) { mutableStateOf(false) }
    val todayIso = remember {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date())
    }
    val fullSectionItems = remember(hasTomorrowSection, tomorrowAllHw, tomorrowPendingHw, allPendingHw, todayIso) {
        if (hasTomorrowSection) {
            tomorrowPendingHw + tomorrowAllHw.filter { it.isDone }
        } else {
            val (upcoming, outdated) = allPendingHw.partition { hw ->
                val iso = hw.rawTargetDate.take(10).ifBlank { hw.rawDueDate.take(10) }
                iso.isBlank() || iso >= todayIso
            }
            upcoming + outdated
        }
    }
    val expandChevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "dashboardHwChevron"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = headerEndPadding),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sectionTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                val subtitle = when {
                    hasTomorrowSection -> {
                        val doneCount = tomorrowAllHw.size - tomorrowPendingHw.size
                        if (tomorrowPendingHw.isEmpty()) {
                            "Все ${tomorrowAllHw.size} выполнены"
                        } else {
                            "Выполнено $doneCount из ${tomorrowAllHw.size}"
                        }
                    }
                    allPendingHw.isNotEmpty() -> "${formatRussianTasksRemaining(allPendingHw.size)} активно"
                    totalHomeworkCount > 0 -> "Все задания выполнены"
                    else -> ""
                }
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (totalHomeworkCount > 0) {
                Surface(
                    onClick = onNavigateToHomework,
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "Все · $totalHomeworkCount",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        if (hasTomorrowSection && tomorrowPendingHw.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    onClick = { isExpanded = !isExpanded },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.DoneAll,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Всё $dayTitle сделано",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = if (isExpanded) {
                                    "Нажмите, чтобы свернуть список (${tomorrowAllHw.size})"
                                } else {
                                    "Готово ${tomorrowAllHw.size} из ${tomorrowAllHw.size} — показать все"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            modifier = Modifier
                                .size(22.dp)
                                .rotate(expandChevronRotation)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = isExpanded && tomorrowAllHw.isNotEmpty(),
                    enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) +
                        expandVertically(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ),
                    exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMedium)) +
                        shrinkVertically(animationSpec = spring(stiffness = Spring.StiffnessMedium))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        tomorrowAllHw.forEachIndexed { idx, hw ->
                            val shape = expressiveSheetSegmentShape(idx, tomorrowAllHw.size)
                            key(hw.id) {
                                Box(modifier = Modifier.alpha(0.76f)) {
                                    ExpressiveHomeworkSegmentCard(
                                        homework = hw.copy(
                                            subject = SubjectCustomizationStore.formatDisplayName(
                                                hw.subject,
                                                subjectCustomization
                                            )
                                        ),
                                        shape = shape,
                                        onClick = { onOpenHomeworkDetails(hw) },
                                        onToggle = { onToggleHomework(hw.id) },
                                        maxDescriptionLines = 2,
                                        showDateBadge = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (displayedHw.isEmpty()) {
            ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                title = "Здесь ничего нет",
                subtitle = if (totalHomeworkCount == 0) "Домашних заданий не найдено" else "Все задания выполнены",
                icon = Icons.Rounded.CheckCircleOutline
            )
        } else {
            val visibleItems = if (isExpanded) fullSectionItems else displayedHw
            val extraExpandCount = (fullSectionItems.size - displayedHw.size).coerceAtLeast(0)
            val showExpandFooter = extraExpandCount > 0 || isExpanded
            val totalSegments = visibleItems.size + (if (showExpandFooter) 1 else 0)
            var segCursor = 0
            val pendingVisualDone = remember { mutableStateMapOf<String, Boolean>() }
            val toggleScope = rememberCoroutineScope()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                visibleItems.forEach { hw ->
                    val shape = expressiveSheetSegmentShape(segCursor++, totalSegments)
                    key(hw.id) {
                        val visualHw = pendingVisualDone[hw.id]?.let { hw.copy(isDone = it) } ?: hw
                        val hwIso = hw.rawTargetDate.take(10).ifBlank { hw.rawDueDate.take(10) }
                        val isOutdated = !hasTomorrowSection && hwIso.isNotBlank() && hwIso < todayIso
                        val targetAlpha = when {
                            isOutdated -> 0.54f
                            visualHw.isDone -> 0.72f
                            else -> 1f
                        }
                        val itemAlpha by animateFloatAsState(
                            targetValue = targetAlpha,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "dashHwAlpha"
                        )
                        Box(modifier = Modifier.alpha(itemAlpha)) {
                            ExpressiveHomeworkSegmentCard(
                                homework = visualHw.copy(
                                    subject = SubjectCustomizationStore.formatDisplayName(
                                        visualHw.subject,
                                        subjectCustomization
                                    )
                                ),
                                shape = shape,
                                onClick = { onOpenHomeworkDetails(hw) },
                                onToggle = {
                                    if (hw.id !in pendingVisualDone) {
                                        pendingVisualDone[hw.id] = !hw.isDone
                                        toggleScope.launch {
                                            delay(340L)
                                            pendingVisualDone.remove(hw.id)
                                            onToggleHomework(hw.id)
                                        }
                                    }
                                },
                                maxDescriptionLines = if (isExpanded) 3 else 2,
                                showDateBadge = !hasTomorrowSection
                            )
                        }
                    }
                }

                if (showExpandFooter) {
                    Surface(
                        onClick = { isExpanded = !isExpanded },
                        modifier = Modifier.fillMaxWidth(),
                        shape = expressiveSheetSegmentShape(segCursor, totalSegments),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isExpanded) {
                                    "Свернуть"
                                } else if (hasTomorrowSection) {
                                    "Показать все $dayTitle (ещё $extraExpandCount)"
                                } else {
                                    "Показать ещё ${formatRussianTasksRemaining(extraExpandCount)}"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .size(18.dp)
                                    .rotate(expandChevronRotation)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HomeworkCard(
    homework: HomeworkItem,
    onClick: () -> Unit = {},
    onToggle: () -> Unit
) {
    ExpressiveHomeworkSegmentCard(
        homework = homework,
        shape = ExpressiveCardShape,
        onClick = onClick,
        onToggle = onToggle,
        maxDescriptionLines = 2
    )
}

@Preview(showBackground = true, device = "id:pixel_8")
@Composable
fun DashboardScreenPreview() {
    MeshExpressiveTheme(dynamicColor = false) {
        DashboardContent(
            profile = StudentProfile(
                firstName = "Александр",
                lastName = "Смирнов",
                className = "10 \"А\"",
                schoolName = "Школа № 1502",
                gpa = 4.82
            ),
            scheduleToday = listOf(
                LessonScheduleItem(
                    id = "1",
                    subject = "Алгебра и начала анализа",
                    room = "304",
                    startTime = "08:30",
                    endTime = "09:15",
                    teacherName = "Иванова Е. В.",
                    isOngoing = false
                ),
                LessonScheduleItem(
                    id = "2",
                    subject = "Информатика",
                    room = "214",
                    startTime = "09:30",
                    endTime = "10:15",
                    teacherName = "Петров С. А.",
                    isOngoing = true
                ),
                LessonScheduleItem(
                    id = "3",
                    subject = "Физика",
                    room = "108",
                    startTime = "10:30",
                    endTime = "11:15",
                    teacherName = "Сидорова М. Н.",
                    isOngoing = false
                )
            ),
            scheduleTomorrow = emptyList(),
            homeworkList = listOf(
                HomeworkItem(
                    id = "101",
                    subject = "Алгебра",
                    description = "Параграф 14, № 14.1 – 14.8 решить в тетради",
                    targetDate = "Завтра",
                    dueDate = "Завтра",
                    isDone = false,
                    hasDigitalTest = true
                ),
                HomeworkItem(
                    id = "102",
                    subject = "Физика",
                    description = "Подготовиться к лабораторной работе №3 и повторить формулы",
                    targetDate = "Завтра",
                    dueDate = "Завтра",
                    isDone = false,
                    attachments = listOf(HomeworkAttachmentItem(name = "lab_3.pdf", url = "https://example.com"))
                ),
                HomeworkItem(
                    id = "103",
                    subject = "Литература",
                    description = "Прочитать главы 4–6 романа «Преступление и наказание»",
                    targetDate = "Завтра",
                    dueDate = "Завтра",
                    isDone = true
                )
            ),
            meals = MealsBalance(
                clientBalanceRub = 450.50
            ),
            dashboardDay = DashboardDay.TODAY,
            isCompactSchedule = false,
            isRefreshing = false,
            activeGpa = 4.82,
            isLoggedIn = true,
            onRefresh = {},
            onNavigate = {},
            onSelectDashboardDay = {},
            onOpenLessonDetails = {},
            onOpenHomeworkDetails = {},
            onToggleHomework = {},
            vacationsCard = {}
        )
    }
}

@Preview(showBackground = true, device = "id:pixel_8", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DashboardScreenEditModePreview() {
    MeshExpressiveTheme(darkTheme = true, accentId = "MONOCHROME") {
        Surface(color = MaterialTheme.colorScheme.background) {
            DashboardContent(
                profile = StudentProfile(
                    firstName = "Александр",
                    lastName = "Смирнов",
                    className = "10 «А»",
                    schoolName = "Школа № 1502",
                    gpa = 4.82
                ),
                scheduleToday = listOf(
                    LessonScheduleItem(
                        id = "1",
                        subject = "Алгебра и начала анализа",
                        room = "304",
                        startTime = "08:30",
                        endTime = "09:15",
                        teacherName = "Иванова Е. В."
                    ),
                    LessonScheduleItem(
                        id = "2",
                        subject = "Информатика",
                        room = "214",
                        startTime = "09:30",
                        endTime = "10:15",
                        teacherName = "Петров С. А.",
                        isOngoing = true
                    )
                ),
                scheduleTomorrow = emptyList(),
                homeworkList = listOf(
                    HomeworkItem(
                        id = "101",
                        subject = "Физика",
                        description = "Подготовиться к лабораторной работе №3",
                        targetDate = "Завтра",
                        dueDate = "Завтра",
                        isDone = false
                    )
                ),
                meals = MealsBalance(clientBalanceRub = 450.50),
                dashboardDay = DashboardDay.TODAY,
                isCompactSchedule = false,
                isRefreshing = false,
                activeGpa = 4.82,
                isLoggedIn = true,
                dashboardBlocks = listOf(
                    DashboardBlockType.PROFILE_HEADER,
                    DashboardBlockType.GPA_CARD,
                    DashboardBlockType.MEALS_CARD,
                    DashboardBlockType.RECENT_MARKS,
                    DashboardBlockType.SCHEDULE,
                    DashboardBlockType.HOMEWORK
                ),
                recentMarks = listOf(
                    MarkItem(id = "1", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0, date = "2026-12-01"),
                    MarkItem(id = "2", subject = "Физика", value = 4, rawValue = "4", weight = 1.0, date = "2026-11-30"),
                    MarkItem(id = "3", subject = "Информатика", value = 5, rawValue = "5", weight = 1.0, date = "2026-11-29")
                ),
                isEditMode = true,
                isLayoutModified = true,
                onRefresh = {},
                onNavigate = {},
                onSelectDashboardDay = {},
                onOpenLessonDetails = {},
                onOpenHomeworkDetails = {},
                onToggleHomework = {},
                vacationsCard = {}
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_NO)
@Composable
fun DashboardHomeworkSectionPreviewLight() {
    val allTomorrow = listOf(
        HomeworkItem(
            id = "101",
            subject = "Алгебра и начала анализа",
            description = "Параграф 14, № 14.1 – 14.8 решить в тетради",
            targetDate = "Завтра",
            dueDate = "Завтра",
            isDone = false,
            hasDigitalTest = true
        ),
        HomeworkItem(
            id = "102",
            subject = "Физика",
            description = "Подготовиться к лабораторной работе №3 и повторить формулы",
            targetDate = "Завтра",
            dueDate = "Завтра",
            isDone = false,
            attachments = listOf(HomeworkAttachmentItem(name = "lab_3.pdf", url = "https://example.com"))
        ),
        HomeworkItem(
            id = "103",
            subject = "Английский язык",
            description = "Выучить слова из Unit 4 и сделать упр. 5 на стр. 48",
            targetDate = "Завтра",
            dueDate = "Завтра",
            isDone = false
        ),
        HomeworkItem(
            id = "104",
            subject = "Литература",
            description = "Прочитать главы 4–6",
            targetDate = "Завтра",
            dueDate = "Завтра",
            isDone = true
        )
    )
    MeshExpressiveTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Box(modifier = Modifier.padding(16.dp)) {
                DashboardHomeworkSection(
                    sectionTitle = "Домашка на завтра",
                    dayTitle = "на завтра",
                    hasTomorrowSection = true,
                    tomorrowAllHw = allTomorrow,
                    tomorrowPendingHw = allTomorrow.filter { !it.isDone },
                    allPendingHw = allTomorrow.filter { !it.isDone },
                    displayedHw = allTomorrow.filter { !it.isDone }.take(2),
                    remainingCount = 1,
                    totalHomeworkCount = 6,
                    onNavigateToHomework = {},
                    onOpenHomeworkDetails = {},
                    onToggleHomework = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DashboardHomeworkSectionPreviewDark() {
    val allTomorrow = listOf(
        HomeworkItem(
            id = "101",
            subject = "Алгебра",
            description = "Цифровой тест ЦДЗ",
            targetDate = "Завтра",
            dueDate = "Завтра",
            isDone = true,
            hasDigitalTest = true
        ),
        HomeworkItem(
            id = "102",
            subject = "Физика",
            description = "Закон сохранения импульса",
            targetDate = "Завтра",
            dueDate = "Завтра",
            isDone = true
        )
    )
    MeshExpressiveTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Box(modifier = Modifier.padding(16.dp)) {
                DashboardHomeworkSection(
                    sectionTitle = "Домашка на завтра",
                    dayTitle = "на завтра",
                    hasTomorrowSection = true,
                    tomorrowAllHw = allTomorrow,
                    tomorrowPendingHw = emptyList(),
                    allPendingHw = emptyList(),
                    displayedHw = emptyList(),
                    remainingCount = 0,
                    totalHomeworkCount = 2,
                    onNavigateToHomework = {},
                    onOpenHomeworkDetails = {},
                    onToggleHomework = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, device = "id:pixel_8", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DashboardEditorDemoAddMenuPreview() {
    MeshExpressiveTheme(darkTheme = true, accentId = "MONOCHROME") {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(modifier = Modifier.fillMaxSize()) {
                DashboardContent(
                    profile = StudentProfile(firstName = "Александр", lastName = "Смирнов", className = "10 «А»", schoolName = "Школа № 1502"),
                    scheduleToday = listOf(
                        LessonScheduleItem(id = "1", subject = "Алгебра", room = "304", startTime = "08:30", endTime = "09:15")
                    ),
                    scheduleTomorrow = emptyList(),
                    homeworkList = listOf(
                        HomeworkItem(id = "101", subject = "Физика", description = "Лабораторная №3", targetDate = "Завтра", dueDate = "Завтра", isDone = false)
                    ),
                    meals = MealsBalance(clientBalanceRub = 450.50),
                    dashboardDay = DashboardDay.TODAY,
                    isCompactSchedule = false,
                    isRefreshing = false,
                    activeGpa = 4.82,
                    isLoggedIn = true,
                    dashboardBlocks = listOf(
                        DashboardBlockType.PROFILE_HEADER,
                        DashboardBlockType.GPA_CARD,
                        DashboardBlockType.MEALS_CARD,
                        DashboardBlockType.SCHEDULE,
                        DashboardBlockType.HOMEWORK
                    ),
                    isEditMode = true,
                    isLayoutModified = false,
                    onRefresh = {},
                    onNavigate = {},
                    onSelectDashboardDay = {},
                    onOpenLessonDetails = {},
                    onOpenHomeworkDetails = {},
                    onToggleHomework = {},
                    vacationsCard = {}
                )
                AddDashboardBlockMenu(
                    visible = true,
                    availableBlocks = listOf(DashboardBlockType.RECENT_MARKS, DashboardBlockType.VACATIONS),
                    isLayoutModified = false,
                    profile = StudentProfile(firstName = "Александр", className = "10 «А»"),
                    activeGpa = 4.82,
                    meals = MealsBalance(clientBalanceRub = 450.50),
                    recentMarks = listOf(
                        MarkItem(id = "1", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0, date = "2026-12-01"),
                        MarkItem(id = "2", subject = "Физика", value = 4, rawValue = "4", weight = 1.0, date = "2026-11-30"),
                        MarkItem(id = "3", subject = "История", value = 5, rawValue = "5", weight = 1.0, date = "2026-11-29")
                    ),
                    onSelectBlock = {},
                    onResetDefault = {},
                    onDismiss = {},
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

@Preview(showBackground = true, device = "id:pixel_8", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DashboardEditorDemoDragPreview() {
    MeshExpressiveTheme(darkTheme = true, accentId = "MONOCHROME") {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(modifier = Modifier.fillMaxSize()) {
                DashboardContent(
                    profile = StudentProfile(firstName = "Александр", lastName = "Смирнов", className = "10 «А»", schoolName = "Школа № 1502"),
                    scheduleToday = listOf(
                        LessonScheduleItem(id = "1", subject = "Алгебра", room = "304", startTime = "08:30", endTime = "09:15")
                    ),
                    scheduleTomorrow = emptyList(),
                    homeworkList = listOf(
                        HomeworkItem(id = "101", subject = "Физика", description = "Лабораторная №3", targetDate = "Завтра", dueDate = "Завтра", isDone = false)
                    ),
                    meals = MealsBalance(clientBalanceRub = 450.50),
                    dashboardDay = DashboardDay.TODAY,
                    isCompactSchedule = false,
                    isRefreshing = false,
                    activeGpa = 4.82,
                    isLoggedIn = true,
                    dashboardBlocks = listOf(
                        DashboardBlockType.PROFILE_HEADER,
                        DashboardBlockType.GPA_CARD,
                        DashboardBlockType.RECENT_MARKS,
                        DashboardBlockType.SCHEDULE,
                        DashboardBlockType.HOMEWORK
                    ),
                    recentMarks = listOf(
                        MarkItem(id = "1", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0, date = "2026-12-01"),
                        MarkItem(id = "2", subject = "Физика", value = 4, rawValue = "4", weight = 1.0, date = "2026-11-30")
                    ),
                    isEditMode = true,
                    isLayoutModified = true,
                    onRefresh = {},
                    onNavigate = {},
                    onSelectDashboardDay = {},
                    onOpenLessonDetails = {},
                    onOpenHomeworkDetails = {},
                    onToggleHomework = {},
                    vacationsCard = {}
                )
                DraggedBlockFloatingOverlay(
                    cardTopLeftOffset = IntOffset(170, 560),
                    cardWidthDp = 180.dp,
                    isOverTrash = true,
                    outlineShape = ExpressiveCardShape
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        shape = ExpressiveCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Москвёнок", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("450,50 ₽", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                            Text("Баланс счёта", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                DashboardEditorDock(
                    isDraggingBlock = true,
                    isOverTrash = true,
                    availableToAddCount = 1,
                    isAddMenuOpen = false,
                    onDoneClick = {},
                    onToggleAddMenu = {},
                    onTrashBoundsChanged = {},
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

@Preview(showBackground = true, device = "id:pixel_8", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DashboardEditorDemoAfterDeletePreview() {
    MeshExpressiveTheme(darkTheme = true, accentId = "MONOCHROME") {
        Surface(color = MaterialTheme.colorScheme.background) {
            DashboardContent(
                profile = StudentProfile(firstName = "Александр", lastName = "Смирнов", className = "10 «А»", schoolName = "Школа № 1502"),
                scheduleToday = listOf(
                    LessonScheduleItem(id = "1", subject = "Алгебра", room = "304", startTime = "08:30", endTime = "09:15")
                ),
                scheduleTomorrow = emptyList(),
                homeworkList = listOf(
                    HomeworkItem(id = "101", subject = "Физика", description = "Лабораторная №3", targetDate = "Завтра", dueDate = "Завтра", isDone = false)
                ),
                meals = MealsBalance(clientBalanceRub = 450.50),
                dashboardDay = DashboardDay.TODAY,
                isCompactSchedule = false,
                isRefreshing = false,
                activeGpa = 4.82,
                isLoggedIn = true,
                dashboardBlocks = listOf(
                    DashboardBlockType.PROFILE_HEADER,
                    DashboardBlockType.GPA_CARD,
                    DashboardBlockType.RECENT_MARKS,
                    DashboardBlockType.SCHEDULE,
                    DashboardBlockType.HOMEWORK
                ),
                recentMarks = listOf(
                    MarkItem(id = "1", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0, date = "2026-12-01"),
                    MarkItem(id = "2", subject = "Физика", value = 4, rawValue = "4", weight = 1.0, date = "2026-11-30")
                ),
                isEditMode = true,
                isLayoutModified = true,
                onRefresh = {},
                onNavigate = {},
                onSelectDashboardDay = {},
                onOpenLessonDetails = {},
                onOpenHomeworkDetails = {},
                onToggleHomework = {},
                vacationsCard = {}
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 412)
@Composable
fun SmartNextLessonCardPreview() {
    val lesson = LessonScheduleItem(
        id = "2",
        subject = "Информатика",
        subjectId = 42L,
        lessonNumber = 3,
        room = "214",
        startTime = "10:30",
        endTime = "11:15",
        teacherName = "Петров С. А.",
        isOngoing = true
    )
    MeshExpressiveTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(modifier = Modifier.padding(16.dp)) {
                SmartNextLessonCard(
                    match = SmartLessonMatch(
                        lesson = lesson,
                        isOngoing = true,
                        minutesDelta = 18,
                        progress = 0.6f
                    ),
                    subjectSummaries = listOf(
                        SubjectSummary(
                            subject = "Информатика",
                            subjectId = 42L,
                            averageMark = 4.35,
                            marks = listOf(
                                MarkItem(id = "1", subject = "Информатика", value = 5, rawValue = "5"),
                                MarkItem(id = "2", subject = "Информатика", value = 3, rawValue = "3")
                            )
                        )
                    ),
                    homeworkList = listOf(
                        HomeworkItem(
                            id = "hw1",
                            subject = "Информатика",
                            subjectId = 42L,
                            description = "Пройти цифровой тест по динамическому программированию",
                            targetDate = "Сегодня",
                            dueDate = "Сегодня",
                            isDone = false,
                            hasDigitalTest = true,
                            digitalTestUrl = "https://uchebnik.mos.ru/exam/challenge/12345"
                        )
                    ),
                    roundingLimits = RoundingLimits(),
                    showWeightedGpa = true,
                    isAntiStressMode = false,
                    sessionManager = null,
                    lessonNotesVersion = 0,
                    todayIso = "2026-12-10",
                    isEditMode = false,
                    onOpenLessonDetails = {},
                    onOpenHomeworkDetails = {},
                    onToggleHomework = {},
                    onOpenTestExecution = { _, _, _, _, _ -> }
                )
            }
        }
    }
}


@Composable
private fun StudentDayHubCard(
    todayIso: String,
    className: String,
    vacations: List<VacationPeriodInfo>,
    scheduleToday: List<LessonScheduleItem>,
    onOpenMeals: () -> Unit,
    onOpenTournaments: () -> Unit
) {
    val countdowns = remember(todayIso, className, vacations) {
        ru.mesh.expressive.util.StudentToolsHelper.computeUpcomingCountdowns(
            todayIso = todayIso,
            className = className,
            vacations = vacations
        )
    }

    var nowMinutes by remember {
        mutableIntStateOf(
            LocalTime.now().let { it.hour * 60 + it.minute }
        )
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            val now = LocalTime.now()
            nowMinutes = now.hour * 60 + now.minute
        }
    }

    val dayProgress = remember(scheduleToday, nowMinutes) {
        ru.mesh.expressive.util.StudentToolsHelper.computeSchoolDayProgress(
            lessons = scheduleToday,
            nowMinutesOfDay = nowMinutes
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ExpressiveCardShape,
        border = BorderStroke(
            0.75.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // #18: Обратный отсчёт до каникул / ОГЭ / ЕГЭ
            if (countdowns.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    countdowns.take(2).forEach { milestone ->
                        val isExam = milestone.kind == ru.mesh.expressive.util.CountdownKind.OGE ||
                            milestone.kind == ru.mesh.expressive.util.CountdownKind.EGE
                        val bg = if (isExam) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        }
                        val fg = if (isExam) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = bg
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isExam) Icons.Rounded.School else Icons.Rounded.BeachAccess,
                                    contentDescription = null,
                                    tint = fg,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = milestone.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val countdownSubtitle = remember(milestone, todayIso, vacations) {
                                        if (milestone.isOngoing) {
                                            milestone.subtitle
                                        } else {
                                            val fromDate = runCatching { LocalDate.parse(todayIso) }.getOrNull()
                                            val targetDate = runCatching { LocalDate.parse(milestone.targetDateIso.take(10)) }.getOrNull()
                                            val schoolDays = if (fromDate != null && targetDate != null) {
                                                SubjectCustomizationStore.countSchoolDaysUntil(fromDate, targetDate, vacations)
                                            } else {
                                                milestone.schoolDaysLeft ?: 0
                                            }
                                            "${ru.mesh.expressive.util.StudentToolsHelper.formatDaysRu(milestone.daysLeft)} · $schoolDays уч. дн."
                                        }
                                    }
                                    Text(
                                        text = countdownSubtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = fg.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // #4: Прогресс учебного дня
            if (dayProgress != null) {
                val animatedProgress by animateFloatAsState(
                    targetValue = dayProgress.fraction,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 360f),
                    label = "schoolDayProgress"
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = dayProgress.summaryText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${dayProgress.completedLessons}/${dayProgress.totalLessons}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(PillShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                }
            }

            // Быстрые 1-tap кнопки: «Завтрак и обед» и «Звёздные турниры»
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenMeals,
                    shape = PillShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restaurant,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Завтрак и обед",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(
                    onClick = onOpenTournaments,
                    shape = PillShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EmojiEvents,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Звёздные турниры",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartMorningBriefingCard(
    nextLesson: LessonScheduleItem?,
    unfinishedHwCount: Int,
    unfinishedCdzCount: Int,
    todayMealSummary: String?,
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenQr: () -> Unit,
    onOpenFlashcards: () -> Unit,
    onOpenHomework: () -> Unit,
    onOpenMeals: () -> Unit
) {
    val lessonLine = remember(nextLesson, subjectCustomization) {
        if (nextLesson == null) {
            "Уроков сегодня нет"
        } else {
            val timePart = nextLesson.startTime.trim().ifBlank { "Скоро" }
            val roomPart = nextLesson.room.trim().takeIf { it.isNotBlank() && it != "—" }?.let { " · каб. $it" }.orEmpty()
            val teacherPart = ru.mesh.expressive.util.ProfileNameFormatter
                .formatTeacherNamePatronymic(nextLesson.teacherName)
                .takeIf { it.isNotBlank() }
                ?.let { " · $it" }
                .orEmpty()
            val formattedSubject = SubjectCustomizationStore.formatDisplayName(
                nextLesson.subject.ifBlank { "Урок" },
                subjectCustomization
            )
            "$timePart · $formattedSubject$roomPart$teacherPart"
        }
    }
    val hwLine = remember(unfinishedHwCount, unfinishedCdzCount) {
        if (unfinishedHwCount == 0 && unfinishedCdzCount == 0) {
            "Все ДЗ и ЦДЗ выполнены ✓"
        } else {
            "ДЗ осталось: $unfinishedHwCount · ЦДЗ: $unfinishedCdzCount"
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.24f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onToggleExpanded),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.WbSunny,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Утренний брифинг · Готов к школе?",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!isExpanded) {
                        Text(
                            text = "$lessonLine · ДЗ: $unfinishedHwCount · ЦДЗ: $unfinishedCdzCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (isExpanded) "Свернуть" else "Развернуть",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = lessonLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onOpenHomework),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Checklist,
                                    contentDescription = null,
                                    tint = if (unfinishedHwCount == 0 && unfinishedCdzCount == 0) {
                                        ScoreGreen
                                    } else {
                                        MaterialTheme.colorScheme.tertiary
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = hwLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (!todayMealSummary.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(onClick = onOpenMeals),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Restaurant,
                                        contentDescription = null,
                                        tint = MoskvionokBlue,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = todayMealSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = onOpenQr,
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCode2,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "QR входа",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1
                                )
                            }
                        }

                        Surface(
                            onClick = onOpenFlashcards,
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Style,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Карточки",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1
                                )
                            }
                        }

                        Surface(
                            onClick = onToggleExpanded,
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ExpandLess,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Свернуть",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

private fun formatLessonLineRoom(room: String?): String {
    val clean = room?.trim().orEmpty()
    if (clean.isBlank() || clean == "—") return ""
    return if (clean.startsWith("Каб", ignoreCase = true)) clean else "Каб. $clean"
}

@Composable
private fun LessonLineHeroCard(
    lessonsToday: List<LessonScheduleItem>,
    nowTime: LocalTime,
    advSettings: VibeAdvancedSettings,
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    offlineCacheLabel: String?,
    onOpenSchedule: () -> Unit,
    onOpenLessonDetails: (LessonScheduleItem) -> Unit
) {
    val activeLessons = remember(lessonsToday) {
        lessonsToday
            .filter { !it.isCanceled && it.startTime.isNotBlank() && it.endTime.isNotBlank() }
            .sortedWith(
                compareBy<LessonScheduleItem> { parseLessonTime(it.startTime)?.toSecondOfDay() ?: Int.MAX_VALUE }
                    .thenBy { it.lessonNumber }
            )
    }
    if (activeLessons.isEmpty()) return

    val nowSec = nowTime.toSecondOfDay()
    val currentIndex = activeLessons.indexOfFirst { l ->
        val s = parseLessonTime(l.startTime)?.toSecondOfDay() ?: return@indexOfFirst false
        val e = parseLessonTime(l.endTime)?.toSecondOfDay() ?: return@indexOfFirst false
        nowSec in s until e
    }
    val currentLesson = if (currentIndex >= 0) activeLessons[currentIndex] else null
    val nextLesson = if (currentIndex >= 0) {
        activeLessons.getOrNull(currentIndex + 1)
    } else {
        activeLessons.firstOrNull { l ->
            val s = parseLessonTime(l.startTime)?.toSecondOfDay() ?: return@firstOrNull false
            s > nowSec
        }
    }

    val isDayFinished = currentLesson == null && nextLesson == null
    if (isDayFinished && offlineCacheLabel == null) return

    val progress = remember(currentLesson, nowSec) {
        if (currentLesson == null) 0f
        else {
            val s = parseLessonTime(currentLesson.startTime)?.toSecondOfDay() ?: 0
            val e = parseLessonTime(currentLesson.endTime)?.toSecondOfDay() ?: 0
            if (e > s) ((nowSec - s).toFloat() / (e - s).toFloat()).coerceIn(0f, 1f) else 0f
        }
    }
    val toBellMin = remember(currentLesson, nextLesson, nowSec) {
        when {
            currentLesson != null -> {
                val e = parseLessonTime(currentLesson.endTime)?.toSecondOfDay() ?: nowSec
                ((e - nowSec + 59) / 60).coerceAtLeast(1)
            }
            nextLesson != null -> {
                val s = parseLessonTime(nextLesson.startTime)?.toSecondOfDay() ?: nowSec
                ((s - nowSec + 59) / 60).coerceAtLeast(1)
            }
            else -> 0
        }
    }

    val isDark = LocalIsDarkTheme.current
    val replaceOrange = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
    val replaceOrangeContainer = if (isDark) Color(0xFF3E2712) else Color(0xFFFFF3E0)
    val nextHasReplacement = nextLesson != null &&
        ScheduleChangeDetector.shouldShowReplacementBadgeInUi(nextLesson, advSettings)
    val cardRadius = LocalVibeCardCornerRadiusDp.current
    val cardShape = RoundedCornerShape(cardRadius)

    val lessonHeroGradient = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.14f)
        )
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .clickable {
                if (currentLesson != null) onOpenLessonDetails(currentLesson)
                else if (nextLesson != null) onOpenLessonDetails(nextLesson)
                else onOpenSchedule()
            },
        shape = cardShape,
        border = BorderStroke(
            width = if (nextHasReplacement) 1.dp else 0.75.dp,
            color = if (nextHasReplacement) replaceOrange.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(lessonHeroGradient)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Заголовок «Линия урока» + до звонка + метка офлайн-кэша
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timeline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Линия урока",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!isDayFinished) {
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = if (currentLesson != null) "до звонка $toBellMin мин" else "через $toBellMin мин",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (offlineCacheLabel != null) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OfflinePin,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = offlineCacheLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (isDayFinished) {
                Text(
                    text = "Уроки на сегодня завершены",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (currentLesson != null) {
                            Text(
                                text = "Сейчас · ${currentLesson.lessonNumber}-й урок",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = SubjectCustomizationStore.formatDisplayName(
                                    currentLesson.subject,
                                    subjectCustomization
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.LESSONS,
                                    shape = RoundedCornerShape(6.dp),
                                    blurRadius = 9.dp
                                )
                            )
                            val curRoom = formatLessonLineRoom(currentLesson.room)
                            val curTeacher = ru.mesh.expressive.util.ProfileNameFormatter
                                .formatTeacherNamePatronymic(currentLesson.teacherName)
                            Text(
                                text = buildString {
                                    append("${currentLesson.startTime.take(5)}–${currentLesson.endTime.take(5)}")
                                    if (curRoom.isNotBlank()) append(" · $curRoom")
                                    if (curTeacher.isNotBlank()) append(" · $curTeacher")
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.LESSONS,
                                    shape = RoundedCornerShape(4.dp),
                                    blurRadius = 7.dp
                                )
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(PillShape),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        } else if (nextLesson != null) {
                            Text(
                                text = "Далее · ${nextLesson.lessonNumber}-й урок в ${nextLesson.startTime.take(5)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = SubjectCustomizationStore.formatDisplayName(
                                    nextLesson.subject,
                                    subjectCustomization
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.LESSONS,
                                    shape = RoundedCornerShape(6.dp),
                                    blurRadius = 9.dp
                                )
                            )
                            val nextTeacher = ru.mesh.expressive.util.ProfileNameFormatter
                                .formatTeacherNamePatronymic(nextLesson.teacherName)
                            if (nextTeacher.isNotBlank()) {
                                Text(
                                    text = nextTeacher,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.LESSONS,
                                        shape = RoundedCornerShape(4.dp),
                                        blurRadius = 7.dp
                                    )
                                )
                            }
                        }
                    }

                    if (nextLesson != null && advSettings.uiShowNextRoomHero) {
                        val nextRoomRaw = nextLesson.room.trim().takeIf { it.isNotBlank() && it != "—" }
                        val nextRoomDisplay = nextRoomRaw?.removePrefix("Каб.")?.removePrefix("каб.")?.trim()
                            ?.ifBlank { nextRoomRaw }
                        Surface(
                            shape = RoundedCornerShape((cardRadius.value - 6f).coerceIn(10f, 22f).dp),
                            color = if (nextHasReplacement) replaceOrangeContainer else MaterialTheme.colorScheme.primaryContainer,
                            border = if (nextHasReplacement) {
                                BorderStroke(1.2.dp, replaceOrange)
                            } else {
                                null
                            }
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(min = 96.dp, max = 132.dp)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = if (currentLesson != null) "ДАЛЕЕ КАБ." else "КАБИНЕТ",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (nextHasReplacement) replaceOrange else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                    if (nextHasReplacement) {
                                        Surface(
                                            shape = PillShape,
                                            color = replaceOrange.copy(alpha = 0.22f)
                                        ) {
                                            Text(
                                                text = "Замена!",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = replaceOrange,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = nextRoomDisplay ?: "—",
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Black,
                                    color = if (nextHasReplacement) replaceOrange else MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.LESSONS,
                                        shape = RoundedCornerShape(6.dp),
                                        blurRadius = 8.dp
                                    )
                                )
                                Text(
                                    text = SubjectCustomizationStore.formatDisplayName(
                                        nextLesson.subject,
                                        subjectCustomization
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = if (nextHasReplacement) replaceOrange.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.LESSONS,
                                        shape = RoundedCornerShape(4.dp),
                                        blurRadius = 7.dp
                                    )
                                )
                            }
                        }
                    } else if (nextLesson != null && nextHasReplacement) {
                        Surface(
                            shape = PillShape,
                            color = replaceOrangeContainer,
                            border = BorderStroke(1.dp, replaceOrange)
                        ) {
                            Text(
                                text = "Замена!",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = replaceOrange,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodComparisonCard(
    entries: List<PeriodComparisonEntry>,
    onOpenMarks: () -> Unit
) {
    if (entries.isEmpty()) return
    val isDark = LocalIsDarkTheme.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ExpressiveCardShape)
            .clickable(onClick = onOpenMarks),
        shape = ExpressiveCardShape,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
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
                    text = "Средневзвешенный балл",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                entries.forEachIndexed { index, entry ->
                    val prev = entries.getOrNull(index - 1)
                    val delta = prev?.let { entry.weightedAverage - it.weightedAverage }
                    val isLatest = index == entries.lastIndex
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isLatest) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = BorderStroke(
                            width = if (isLatest) 1.dp else 0.75.dp,
                            color = if (isLatest) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)
                            }
                        ),
                        modifier = Modifier.widthIn(min = 112.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isLatest) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.2f", entry.weightedAverage),
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (isLatest) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.MARKS,
                                        shape = RoundedCornerShape(6.dp),
                                        blurRadius = 9.dp
                                    )
                                )
                                if (delta != null && kotlin.math.abs(delta) >= 0.005) {
                                    val positive = delta > 0.0
                                    val deltaBg = if (positive) {
                                        if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
                                    } else {
                                        if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                                    }
                                    val deltaFg = if (positive) {
                                        if (isDark) ScoreGreenDark else ScoreGreenLight
                                    } else {
                                        if (isDark) ScoreOrangeDark else ScoreOrangeLight
                                    }
                                    Surface(shape = PillShape, color = deltaBg) {
                                        Text(
                                            text = String.format(Locale.US, "%+.2f", delta),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = deltaFg,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "${entry.subjectsCount} предм.",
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

@Composable
private fun PrivacyCurtainOverlay(
    onReveal: () -> Unit
) {
    val isDarkTheme = LocalIsDarkTheme.current
    Dialog(
        onDismissRequest = onReveal,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.parent as? DialogWindowProvider)?.window
                if (window != null) {
                    window.setDimAmount(0f)
                    window.setLayout(
                        android.view.WindowManager.LayoutParams.MATCH_PARENT,
                        android.view.WindowManager.LayoutParams.MATCH_PARENT
                    )
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                    @Suppress("DEPRECATION")
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !isDarkTheme
                        isAppearanceLightNavigationBars = !isDarkTheme
                    }
                }
            }
        }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onReveal),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(72.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    Text(
                        text = "Экран скрыт",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Экран скрыт • Нажмите, чтобы вернуть",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TomorrowBackpackChecklistSheet(
    tomorrowIso: String,
    dayTitle: String,
    tomorrowLessons: List<LessonScheduleItem>,
    tomorrowHomework: List<HomeworkItem>,
    subjectCustomization: SubjectCustomizationState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val dateKey = remember(tomorrowIso) {
        tomorrowIso.take(10).ifBlank { LocalDate.now().plusDays(1).toString() }
    }
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences("vibe_tomorrow_backpack_v1", android.content.Context.MODE_PRIVATE)
    }

    data class BackpackSubjectRow(
        val key: String,
        val originalSubject: String,
        val displaySubject: String,
        val homeworkSummary: String?
    )

    val subjects = remember(tomorrowLessons, tomorrowHomework, subjectCustomization) {
        val hwByKey = tomorrowHomework
            .groupBy { SubjectCustomizationStore.normalizeKey(it.subject) }
            .mapValues { (_, list) ->
                list.mapNotNull { it.description.trim().takeIf { d -> d.isNotBlank() } }
                    .firstOrNull()
            }
        val seen = linkedSetOf<String>()
        val result = mutableListOf<BackpackSubjectRow>()
        tomorrowLessons
            .filterNot { it.isCanceled }
            .sortedWith(
                compareBy<LessonScheduleItem> { parseLessonTime(it.startTime)?.toSecondOfDay() ?: Int.MAX_VALUE }
                    .thenBy { it.lessonNumber }
            )
            .forEach { lesson ->
                val clean = lesson.subject.trim()
                if (clean.isEmpty()) return@forEach
                val key = SubjectCustomizationStore.normalizeKey(clean)
                if (key.isNotEmpty() && seen.add(key)) {
                    result += BackpackSubjectRow(
                        key = key,
                        originalSubject = clean,
                        displaySubject = SubjectCustomizationStore.formatNameWithoutEmoji(clean, subjectCustomization),
                        homeworkSummary = hwByKey[key] ?: lesson.homework?.trim()?.takeIf { it.isNotBlank() }
                    )
                }
            }
        result
    }

    var checkedKeys by remember(dateKey, prefs) {
        mutableStateOf(prefs.getStringSet(dateKey, emptySet())?.toSet() ?: emptySet())
    }

    fun persistChecked(next: Set<String>) {
        val copy = HashSet(next)
        checkedKeys = copy
        prefs.edit().apply {
            if (copy.isEmpty()) remove(dateKey) else putStringSet(dateKey, copy)
        }.apply()
    }

    val checkedCount = subjects.count { it.key in checkedKeys }
    val progress = if (subjects.isEmpty()) 0f else checkedCount.toFloat() / subjects.size.toFloat()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Checklist,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Собрать рюкзак на завтра",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (subjects.isEmpty()) {
                                "На $dayTitle уроков нет"
                            } else {
                                "Собрано $checkedCount из ${subjects.size} · $dateKey"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            if (subjects.isNotEmpty()) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(PillShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            persistChecked(subjects.map { it.key }.toSet())
                        },
                        shape = PillShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Отметить всё", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            persistChecked(emptySet())
                        },
                        shape = PillShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Сбросить", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    subjects.forEach { row ->
                        val isChecked = row.key in checkedKeys
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isChecked) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val next = if (isChecked) checkedKeys - row.key else checkedKeys + row.key
                                    persistChecked(next)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val next = if (isChecked) checkedKeys - row.key else checkedKeys + row.key
                                        persistChecked(next)
                                    }
                                )
                                SubjectExpressiveIconBadge(
                                    subjectName = row.originalSubject,
                                    state = subjectCustomization,
                                    size = 30.dp
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = row.displaySubject,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isChecked) {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!row.homeworkSummary.isNullOrBlank()) {
                                        Text(
                                            text = "ДЗ: ${row.homeworkSummary.replace("\n", " ")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                    title = "Завтра свободный день",
                    subtitle = "В расписании на $dayTitle уроков нет — рюкзак собирать не нужно",
                    icon = Icons.Rounded.Checklist
                )
            }
        }
    }
}
