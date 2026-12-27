package ru.mesh.expressive.ui.screens

import ru.mesh.expressive.ui.components.ExpressiveIconButton
import ru.mesh.expressive.ui.components.cardBackdropBlur

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mesh.expressive.service.LessonLiveService
import ru.mesh.expressive.ui.components.M3WavyProgressIndicator
import ru.mesh.expressive.util.BackpackChecklistItem
import ru.mesh.expressive.util.BellCountdownState
import ru.mesh.expressive.util.BellPhase
import ru.mesh.expressive.util.ClassChatDigestDialog
import ru.mesh.expressive.util.DayWorkloadSummary
import ru.mesh.expressive.util.FocusTimerManager
import ru.mesh.expressive.util.LessonSearchMatch
import ru.mesh.expressive.util.MarksNotificationManager
import ru.mesh.expressive.util.ScheduleChangeDetector
import ru.mesh.expressive.util.ScheduleExportHelper
import ru.mesh.expressive.util.ScheduleSmartHelper
import ru.mesh.expressive.util.WeekWorkloadSummary
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.local.SubjectCustomizationState
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.AttendanceType
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.PrivacyMaskCategory
import ru.mesh.expressive.ui.components.ExpressivePullToRefreshBox
import ru.mesh.expressive.ui.components.HiddenSubjectsBannerPill
import ru.mesh.expressive.ui.components.SubjectCustomizationSheet
import ru.mesh.expressive.ui.components.SubjectExpressiveIconBadge
import ru.mesh.expressive.ui.components.rememberExpressiveHaptics
import ru.mesh.expressive.ui.components.expressiveBounceClick
import ru.mesh.expressive.ui.components.formatWeightSuperscript
import ru.mesh.expressive.ui.components.privacyCategoryBlur
import ru.mesh.expressive.ui.components.searchHighlight
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.CollegeArrivalPair
import ru.mesh.expressive.util.CollegeScheduleUtils
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class CollegeCornerShapeKind {
    STAR,
    DIAMOND,
    TRIANGLE
}

@Composable
fun CollegeCornerShapeIcon(
    kind: CollegeCornerShapeKind,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val outerR = minOf(w, h) / 2f
        val path = Path()
        when (kind) {
            CollegeCornerShapeKind.STAR -> {
                val innerR = outerR * 0.44f
                for (i in 0 until 10) {
                    val angle = -PI / 2.0 + i * (PI / 5.0)
                    val r = if (i % 2 == 0) outerR else innerR
                    val x = cx + (r * cos(angle)).toFloat()
                    val y = cy + (r * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            CollegeCornerShapeKind.DIAMOND -> {
                path.moveTo(cx, cy - outerR)
                path.lineTo(cx + outerR * 0.85f, cy)
                path.lineTo(cx, cy + outerR)
                path.lineTo(cx - outerR * 0.85f, cy)
                path.close()
            }
            CollegeCornerShapeKind.TRIANGLE -> {
                path.moveTo(cx, cy - outerR)
                path.lineTo(cx + outerR * 0.92f, cy + outerR * 0.82f)
                path.lineTo(cx - outerR * 0.92f, cy + outerR * 0.82f)
                path.close()
            }
        }
        drawPath(path = path, color = color)
    }
}

@Composable
private fun CollegeLegendChip(
    kind: CollegeCornerShapeKind,
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        CollegeCornerShapeIcon(
            kind = kind,
            color = color,
            modifier = Modifier.size(8.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleScreen(viewModel: MeshMainViewModel) {
    val haptic = LocalHapticFeedback.current
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val scheduleToday by viewModel.scheduleToday.collectAsState()
    val scheduleTomorrow by viewModel.scheduleTomorrow.collectAsState()
    val isCompactSchedule by viewModel.isCompactSchedule.collectAsState()
    val hideExtraActivities by viewModel.hideExtraActivities.collectAsState()
    val showScheduleRoom by viewModel.showScheduleRoom.collectAsState()
    val showScheduleReplacement by viewModel.showScheduleReplacement.collectAsState()
    val showScheduleTeacher by viewModel.showScheduleTeacher.collectAsState()
    val showCollegeIcons by viewModel.showCollegeIcons.collectAsState()
    var showScheduleDisplaySheet by remember { mutableStateOf(false) }
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val context = LocalContext.current
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val subjectCustomization by SubjectCustomizationStore.state.collectAsState()
    var showSubjectsSheet by remember { mutableStateOf(false) }
    var showTomorrowDigestDialog by remember { mutableStateOf(false) }
    val expressiveHaptics = rememberExpressiveHaptics()
    LaunchedEffect(context) {
        VibeAdvancedSettingsStore.load(context)
        SubjectCustomizationStore.ensureLoaded(context)
    }
    val coroutineScope = rememberCoroutineScope()
    var showExportSheet by remember { mutableStateOf(false) }
    val isCollegeRegion by viewModel.isCollegeRegion.collectAsState()
    val isCollegeMode = isCollegeRegion || viewModel.sessionManager.epguIsCollege
    val customClubs by viewModel.customClubs.collectAsState()

    data class DaySelectorItem(
        val dayIndex: Int,
        val dayName: String,
        val dayNumber: String,
        val dateStr: String,
        val isToday: Boolean
    )

    val sdf = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()) }
    val todayCal = java.util.Calendar.getInstance()
    val todayDow = todayCal.get(java.util.Calendar.DAY_OF_WEEK)
    val todayDateStr = remember { sdf.format(todayCal.time) }

    val isSunday = todayDow == java.util.Calendar.SUNDAY
    val isNextWeekAuto = remember(isSunday, weekSchedule) {
        if (isSunday) {
            true
        } else if (todayDow == java.util.Calendar.SATURDAY) {
            val saturdayLessons = weekSchedule[todayDateStr]
            saturdayLessons.isNullOrEmpty()
        } else {
            false
        }
    }

    var weekOffset by rememberSaveable { mutableIntStateOf(if (isNextWeekAuto) 1 else 0) }

    val weekDays = remember(weekOffset) {
        val cal = java.util.Calendar.getInstance()
        val dow = cal.get(java.util.Calendar.DAY_OF_WEEK)
        // Точный математический сдвиг до понедельника текущей недели
        val daysSinceMonday = if (dow == java.util.Calendar.SUNDAY) 6 else dow - java.util.Calendar.MONDAY
        cal.add(java.util.Calendar.DAY_OF_MONTH, -daysSinceMonday)
        if (weekOffset != 0) {
            cal.add(java.util.Calendar.DAY_OF_MONTH, weekOffset * 7)
        }
        val dayNames = listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ")
        val curDateStr = sdf.format(java.util.Calendar.getInstance().time)

        (0 until 6).map { i ->
            val dateStr = sdf.format(cal.time)
            val dayNum = cal.get(java.util.Calendar.DAY_OF_MONTH).toString()
            val item = DaySelectorItem(
                dayIndex = i,
                dayName = dayNames[i],
                dayNumber = dayNum,
                dateStr = dateStr,
                isToday = dateStr == curDateStr
            )
            cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
            item
        }
    }

    // Автоматическая подгрузка расписания уроков для выбранной недели, если данных еще нет в кэше
    LaunchedEffect(weekOffset) {
        val firstDate = weekDays.firstOrNull()?.dateStr ?: return@LaunchedEffect
        val lastDate = weekDays.lastOrNull()?.dateStr ?: return@LaunchedEffect
        val isAlreadyCached = weekDays.all { weekSchedule.containsKey(it.dateStr) }
        if (!isAlreadyCached) {
            viewModel.loadScheduleForDates(firstDate, lastDate)
        }
    }

    val currentMonthYear = remember(weekDays) {
        val firstDateStr = weekDays.firstOrNull()?.dateStr ?: ""
        val parsed = try { sdf.parse(firstDateStr) } catch (_: Exception) { null }
        val ruLocale = java.util.Locale.forLanguageTag("ru")
        if (parsed != null) {
            val month = java.text.SimpleDateFormat("LLLL", ruLocale).format(parsed)
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(ruLocale) else it.toString() }
            val year = java.text.SimpleDateFormat("yyyy", java.util.Locale.getDefault()).format(parsed)
            "$month $year"
        } else {
            val cal = java.util.Calendar.getInstance()
            val month = java.text.SimpleDateFormat("LLLL", ruLocale).format(cal.time)
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(ruLocale) else it.toString() }
            val year = cal.get(java.util.Calendar.YEAR)
            "$month $year"
        }
    }

    val hideEmptyScheduleDays by viewModel.hideEmptyScheduleDays.collectAsState()

    val displayedWeekDays = remember(weekDays, weekSchedule, hideEmptyScheduleDays, hideExtraActivities, subjectCustomization) {
        if (!hideEmptyScheduleDays) weekDays
        else {
            weekDays.filter { day ->
                val dayLessons = weekSchedule[day.dateStr].orEmpty()
                    .filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
                val visibleLessons = if (hideExtraActivities) dayLessons.filterNot { it.isExtraActivity } else dayLessons
                day.isToday || visibleLessons.isNotEmpty()
            }.ifEmpty { weekDays }
        }
    }

    val daysDates = remember(weekDays) {
        weekDays.map { it.dateStr }
    }

    val todayDayOfWeekIndex = remember {
        val cal = java.util.Calendar.getInstance()
        val dow = cal.get(java.util.Calendar.DAY_OF_WEEK)
        when (dow) {
            java.util.Calendar.MONDAY -> 0
            java.util.Calendar.TUESDAY -> 1
            java.util.Calendar.WEDNESDAY -> 2
            java.util.Calendar.THURSDAY -> 3
            java.util.Calendar.FRIDAY -> 4
            java.util.Calendar.SATURDAY -> 5
            else -> 0
        }
    }

    val defaultSelectedDayIndex = remember(weekOffset, scheduleToday, isSunday) {
        if (isSunday) {
            0 // В воскресенье всегда выбираем понедельник
        } else if (weekOffset == 0) {
            val isTomorrow = viewModel.computeSmartDefaultDay(scheduleToday) == ru.mesh.expressive.ui.viewmodel.DashboardDay.TOMORROW
            if (isTomorrow && todayDayOfWeekIndex < 5) {
                todayDayOfWeekIndex + 1
            } else {
                todayDayOfWeekIndex
            }
        } else {
            0
        }
    }

    var selectedDayIndex by rememberSaveable { mutableIntStateOf(defaultSelectedDayIndex) }
    var userManuallySelectedDay by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(defaultSelectedDayIndex) {
        if (!userManuallySelectedDay) {
            selectedDayIndex = defaultSelectedDayIndex
        }
    }

    LaunchedEffect(displayedWeekDays) {
        if (displayedWeekDays.isNotEmpty() && displayedWeekDays.none { it.dayIndex == selectedDayIndex }) {
            selectedDayIndex = displayedWeekDays.first().dayIndex
        }
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val pendingScheduleSubjectScroll by viewModel.pendingScheduleSubjectScroll.collectAsState()
    val lessonNotesVersion by viewModel.lessonNotesVersion.collectAsState()
    val homeworkList by viewModel.homeworkList.collectAsState()
    val subjectSummaries by viewModel.subjectSummaries.collectAsState()
    val focusState by FocusTimerManager.state.collectAsState()
    val liveLessonStatusEnabled by viewModel.liveLessonStatusEnabled.collectAsState()
    val uiMotionStyle by ru.mesh.expressive.data.local.UiMotionStyleStore.state.collectAsState()
    var highlightedLessonSubject by remember { mutableStateOf<String?>(null) }

    var isSearchExpanded by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showBackpackDialog by remember { mutableStateOf(false) }
    var showWeekWorkload by rememberSaveable { mutableStateOf(false) }

    val tomorrowDateStr = remember {
        val cal = java.util.Calendar.getInstance()
        cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        sdf.format(cal.time)
    }

    fun resolveLessonsForDay(dateStr: String, dayIndex: Int): List<LessonScheduleItem> {
        val raw = weekSchedule[dateStr]
            ?: if (weekOffset == 0 && !isSunday) {
                when (dayIndex) {
                    todayDayOfWeekIndex -> scheduleToday
                    todayDayOfWeekIndex + 1 -> scheduleTomorrow
                    else -> emptyList()
                }
            } else {
                emptyList()
            }
        val base = if (hideExtraActivities) {
            raw
                .filterNot { it.isExtraActivity }
                .filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
                .mapIndexed { index, lesson -> lesson.copy(lessonNumber = index + 1) }
        } else {
            raw.filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
        }
        val paired = when {
            isCollegeMode -> CollegeScheduleUtils.mergeConsecutiveCollegePairs(base)
            uiMotionStyle.mergeDoubleLessons -> ru.mesh.expressive.util.IcsCalendarExporter.mergeConsecutiveSameLessons(base)
            else -> base
        }
        return CollegeScheduleUtils.mergeScheduleWithCustomClubs(paired, dateStr, customClubs)
            .filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
    }

    fun getLessonNoteText(lesson: LessonScheduleItem, dateStr: String): String {
        val lessonWithDate = if (lesson.date.isBlank()) lesson.copy(date = dateStr) else lesson
        val key = ScheduleExportHelper.buildLessonNoteKey(lessonWithDate, dateStr)
        return viewModel.sessionManager.getLessonNote(key).first
    }

    val selectedDateStr = daysDates.getOrNull(selectedDayIndex) ?: ""
    val lessons = remember(
        selectedDateStr,
        selectedDayIndex,
        weekSchedule,
        scheduleToday,
        scheduleTomorrow,
        weekOffset,
        isSunday,
        todayDayOfWeekIndex,
        hideExtraActivities,
        isCollegeMode,
        uiMotionStyle.mergeDoubleLessons,
        customClubs,
        subjectCustomization
    ) {
        resolveLessonsForDay(selectedDateStr, selectedDayIndex)
    }

    val weekLessonsMap = remember(
        weekDays,
        weekSchedule,
        scheduleToday,
        scheduleTomorrow,
        weekOffset,
        isSunday,
        todayDayOfWeekIndex,
        hideExtraActivities,
        isCollegeMode,
        uiMotionStyle.mergeDoubleLessons,
        customClubs,
        subjectCustomization
    ) {
        weekDays.associate { it.dateStr to resolveLessonsForDay(it.dateStr, it.dayIndex) }
    }

    val isTodaySelected = selectedDateStr.isNotBlank() && selectedDateStr == todayDateStr
    var currentNowTime by remember { mutableStateOf(java.time.LocalTime.now()) }
    var currentEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(isTodaySelected, lessons) {
        if (!isTodaySelected || lessons.isEmpty()) return@LaunchedEffect
        while (true) {
            currentNowTime = java.time.LocalTime.now()
            currentEpochMs = System.currentTimeMillis()
            kotlinx.coroutines.delay(1000L)
        }
    }

    val liveServiceStatus = remember(isTodaySelected, lessons, currentNowTime, currentEpochMs) {
        if (!isTodaySelected) null
        else LessonLiveService.computeActiveLessonStatusFromLessons(
            rawLessons = lessons,
            nowTime = currentNowTime,
            nowEpochMs = currentEpochMs
        )
    }

    val bellCountdown = remember(isTodaySelected, lessons, currentNowTime, showScheduleRoom, liveServiceStatus) {
        if (!isTodaySelected) null
        else ScheduleSmartHelper.computeBellCountdown(
            rawLessons = lessons,
            nowTime = currentNowTime,
            showRoom = showScheduleRoom,
            liveLessonStatus = liveServiceStatus
        )
    }

    val backpackPrefs = remember(viewModel) {
        viewModel.sessionManager.appContext.getSharedPreferences("backpack_checklist", Context.MODE_PRIVATE)
    }
    var checkedBackpackKeys by remember(selectedDateStr, backpackPrefs) {
        mutableStateOf(
            if (selectedDateStr.isBlank()) emptySet()
            else backpackPrefs.getStringSet(selectedDateStr, emptySet())?.toSet() ?: emptySet()
        )
    }
    fun updateBackpackChecked(nextKeys: Set<String>) {
        val copy = HashSet(nextKeys)
        checkedBackpackKeys = copy
        if (selectedDateStr.isNotBlank()) {
            backpackPrefs.edit().apply {
                if (copy.isEmpty()) remove(selectedDateStr)
                else putStringSet(selectedDateStr, copy)
            }.apply()
        }
    }

    val backpackItems = remember(lessons, selectedDateStr, homeworkList, lessonNotesVersion) {
        ScheduleSmartHelper.buildBackpackChecklist(
            lessons = lessons,
            dateStr = selectedDateStr,
            homeworkList = homeworkList,
            noteProvider = { lesson ->
                val lessonWithDate = if (lesson.date.isBlank()) lesson.copy(date = selectedDateStr) else lesson
                val key = ScheduleExportHelper.buildLessonNoteKey(lessonWithDate, selectedDateStr)
                viewModel.sessionManager.getLessonNote(key)
            }
        )
    }

    val dayWorkload = remember(lessons) { ScheduleSmartHelper.computeDayWorkload(lessons) }
    val weekWorkload = remember(weekDays, weekLessonsMap) {
        ScheduleSmartHelper.computeWeekWorkload(weekDays.map { it.dateStr }, weekLessonsMap)
    }

    val weekSearchMatches = remember(searchQuery, weekDays, weekLessonsMap, lessonNotesVersion) {
        if (searchQuery.isBlank()) emptyMap()
        else ScheduleSmartHelper.findMatchingDaysInWeek(
            weekDates = weekDays.map { it.dateStr },
            lessonsByDate = weekLessonsMap,
            query = searchQuery,
            noteTextProvider = { lesson, dateStr -> getLessonNoteText(lesson, dateStr) }
        )
    }
    val daySearchMatches = remember(lessons, searchQuery, selectedDateStr, lessonNotesVersion) {
        if (searchQuery.isBlank()) {
            lessons.map { LessonSearchMatch(lesson = it, matchedFields = emptyList(), noteText = "") }
        } else {
            lessons.mapNotNull { lesson ->
                ScheduleSmartHelper.matchLessonSearch(
                    lesson = lesson,
                    query = searchQuery,
                    noteText = getLessonNoteText(lesson, selectedDateStr)
                )
            }
        }
    }

    var pendingChipActivation by remember { mutableStateOf(false) }

    fun triggerStatusBarChip(bell: BellCountdownState?) {
        val hasServiceSlot = liveServiceStatus != null &&
            (viewModel.sessionManager.cachedWeekSchedule?.get(todayDateStr)?.isNotEmpty() == true ||
                !viewModel.sessionManager.cachedScheduleToday.isNullOrEmpty())
        if (hasServiceSlot && bell?.phase != BellPhase.BEFORE_FIRST) {
            if (FocusTimerManager.state.value.isActive) {
                FocusTimerManager.stop(context)
            }
            viewModel.toggleLiveLessonStatus(context, true)
            LessonLiveService.sync(context)
            Toast.makeText(
                context,
                "Чип статус-бара S25 Ultra активирован",
                Toast.LENGTH_SHORT
            ).show()
        } else if (bell != null) {
            FocusTimerManager.start(
                context = context,
                subject = bell.liveChipTitle,
                description = bell.liveChipSubtitle,
                minutes = bell.remainingMinutes.coerceIn(1, 180)
            )
            Toast.makeText(
                context,
                "Таймер «${bell.subject.ifBlank { "Урок" }}» (${bell.remainingMinutes} мин) в статус-баре S25 Ultra",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            LessonLiveService.sync(context)
        }
    }

    val chipNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val shouldActivate = pendingChipActivation
        pendingChipActivation = false
        if (shouldActivate) {
            if (granted) {
                triggerStatusBarChip(bellCountdown)
            } else {
                Toast.makeText(
                    context,
                    "Разрешите уведомления для показа чипа в статус-баре",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val showLiveBanner = isTodaySelected && bellCountdown != null && searchQuery.isBlank()
    val showQuickAnalyticsStrip = searchQuery.isBlank()
    val showSearchStatusStrip = searchQuery.isNotBlank()

    LaunchedEffect(pendingScheduleSubjectScroll, scheduleToday, scheduleTomorrow, selectedDayIndex, isCollegeMode, hideExtraActivities, customClubs) {
        val targetSubj = pendingScheduleSubjectScroll ?: return@LaunchedEffect
        val todayBase = if (hideExtraActivities) scheduleToday.filterNot { it.isExtraActivity } else scheduleToday
        val todayPairs = when {
            isCollegeMode -> CollegeScheduleUtils.mergeConsecutiveCollegePairs(todayBase)
            uiMotionStyle.mergeDoubleLessons -> ru.mesh.expressive.util.IcsCalendarExporter.mergeConsecutiveSameLessons(todayBase)
            else -> todayBase
        }
        val todayDisplay = CollegeScheduleUtils.mergeScheduleWithCustomClubs(todayPairs, todayDateStr, customClubs)

        val tomorrowBase = if (hideExtraActivities) scheduleTomorrow.filterNot { it.isExtraActivity } else scheduleTomorrow
        val tomorrowPairs = when {
            isCollegeMode -> CollegeScheduleUtils.mergeConsecutiveCollegePairs(tomorrowBase)
            uiMotionStyle.mergeDoubleLessons -> ru.mesh.expressive.util.IcsCalendarExporter.mergeConsecutiveSameLessons(tomorrowBase)
            else -> tomorrowBase
        }
        val tomorrowDisplay = CollegeScheduleUtils.mergeScheduleWithCustomClubs(tomorrowPairs, tomorrowDateStr, customClubs)

        val inToday = todayDisplay.indexOfFirst { it.subject.equals(targetSubj, ignoreCase = true) }
        val inTomorrow = tomorrowDisplay.indexOfFirst { it.subject.equals(targetSubj, ignoreCase = true) }
        if (inToday >= 0 && selectedDayIndex != todayDayOfWeekIndex) {
            userManuallySelectedDay = true
            weekOffset = 0
            selectedDayIndex = todayDayOfWeekIndex
            return@LaunchedEffect
        } else if (inToday < 0 && inTomorrow >= 0 && selectedDayIndex != (todayDayOfWeekIndex + 1).coerceAtMost(5)) {
            userManuallySelectedDay = true
            weekOffset = 0
            selectedDayIndex = (todayDayOfWeekIndex + 1).coerceAtMost(5)
            return@LaunchedEffect
        }
        val idx = when {
            inToday >= 0 && selectedDayIndex == todayDayOfWeekIndex -> inToday
            inTomorrow >= 0 -> inTomorrow
            else -> -1
        }
        if (idx >= 0) {
            searchQuery = ""
            isSearchExpanded = false
            highlightedLessonSubject = targetSubj
            val targetDate = if (inToday >= 0 && selectedDayIndex == todayDayOfWeekIndex) todayDateStr else tomorrowDateStr
            val targetHasBanner = targetDate == todayDateStr &&
                ScheduleSmartHelper.computeBellCountdown(todayDisplay, java.time.LocalTime.now()) != null
            val headerItemsCount = 1 +
                (if (targetHasBanner) 1 else 0) +
                1 +
                (if (subjectCustomization.hiddenSubjects.isNotEmpty()) 1 else 0)
            listState.animateScrollToItem(headerItemsCount + idx)
        }
        viewModel.clearPendingScheduleSubjectScroll()
    }

    LaunchedEffect(highlightedLessonSubject) {
        if (highlightedLessonSubject != null) {
            kotlinx.coroutines.delay(1600)
            highlightedLessonSubject = null
        }
    }

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refreshData() },
        modifier = Modifier.fillMaxSize()
    ) {
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 104.dp + navBarBottom)
        ) {
            // Compact Weekly Calendar Strip (Chips) + Collapsible Search
            item(key = "schedule_calendar_header") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cardBackdropBlur(ExpressiveCardShape),
                    shape = ExpressiveCardShape,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        // Month, Week Navigation & Quick Today / Search / Export / Settings Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 2.dp, end = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarToday,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = currentMonthYear,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )

                                Spacer(modifier = Modifier.width(2.dp))
                                ExpressiveIconButton(tooltipText = "Предыдущая неделя", onClick = {
                                        weekOffset--
                                        userManuallySelectedDay = true
                                        selectedDayIndex = 0
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronLeft,
                                        contentDescription = "Предыдущая неделя",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                ExpressiveIconButton(tooltipText = "Следующая неделя", onClick = {
                                        weekOffset++
                                        userManuallySelectedDay = true
                                        selectedDayIndex = 0
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = "Следующая неделя",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                val isCurrentActiveWeek = weekOffset == (if (isNextWeekAuto) 1 else 0)
                                val isCurrentActiveDay = if (isSunday) selectedDayIndex == 0 else selectedDayIndex == todayDayOfWeekIndex
                                if (!isCurrentActiveWeek || !isCurrentActiveDay) {
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier
                                            .clip(PillShape)
                                            .expressiveBounceClick {
                                                weekOffset = if (isNextWeekAuto) 1 else 0
                                                userManuallySelectedDay = false
                                                selectedDayIndex = defaultSelectedDayIndex
                                            }
                                    ) {
                                        Text(
                                            text = if (isSunday) "К след. ПН" else if (!isCurrentActiveWeek) "К текущей" else "Сегодня",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                val searchActive = isSearchExpanded || searchQuery.isNotBlank()
                                ExpressiveIconButton(
                                    tooltipText = "Поиск по расписанию",
                                    shape = CircleShape,
                                    containerColor = if (searchActive) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    onClick = {
                                        if (isSearchExpanded) {
                                            isSearchExpanded = false
                                            searchQuery = ""
                                        } else {
                                            isSearchExpanded = true
                                        }
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isSearchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                                        contentDescription = "Поиск по расписанию",
                                        modifier = Modifier.size(16.dp),
                                        tint = if (searchActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                }
                                ExpressiveIconButton(
                                    tooltipText = "Экспорт расписания",
                                    shape = CircleShape,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    onClick = { showExportSheet = true },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = "Экспорт расписания",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                ExpressiveIconButton(
                                    tooltipText = "Отображение расписания",
                                    shape = CircleShape,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    onClick = { showScheduleDisplaySheet = true },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = "Отображение расписания",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = isSearchExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = {
                                        Text(
                                            text = "Предмет, учитель, тема, заметка, каб.",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    trailingIcon = {
                                        if (searchQuery.isNotEmpty()) {
                                            IconButton(
                                                onClick = { searchQuery = "" },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Clear,
                                                    contentDescription = "Очистить поиск",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    textStyle = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (searchQuery.isNotBlank()) {
                                    val matchingWeekDays = weekDays.filter { (weekSearchMatches[it.dateStr] ?: 0) > 0 }
                                    if (matchingWeekDays.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "На неделе:",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            matchingWeekDays.forEach { day ->
                                                val matchCnt = weekSearchMatches[day.dateStr] ?: 0
                                                val isCur = day.dayIndex == selectedDayIndex
                                                Surface(
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        userManuallySelectedDay = true
                                                        selectedDayIndex = day.dayIndex
                                                    },
                                                    shape = PillShape,
                                                    color = if (isCur) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.secondaryContainer
                                                    }
                                                ) {
                                                    Text(
                                                        text = "${day.dayName} ${day.dayNumber} • $matchCnt",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (isCur) {
                                                            MaterialTheme.colorScheme.onPrimary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSecondaryContainer
                                                        },
                                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        Text(
                                            text = "На выбранной неделе совпадений не найдено",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Material 3 Connected Button Group for Weekdays (Пн–Сб)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            displayedWeekDays.forEachIndexed { index, day ->
                                val isSelected = day.dayIndex == selectedDayIndex
                                val isFirst = index == 0
                                val isLast = index == displayedWeekDays.size - 1
                                val isToday = day.isToday
                                val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current
                                val searchMatchCount = if (searchQuery.isNotBlank()) weekSearchMatches[day.dateStr] ?: 0 else 0
                                val collegeBadge = if (isCollegeMode) {
                                    val dayRaw = weekSchedule[day.dateStr]
                                        ?: if (weekOffset == 0 && !isSunday) {
                                            when (day.dayIndex) {
                                                todayDayOfWeekIndex -> scheduleToday
                                                todayDayOfWeekIndex + 1 -> scheduleTomorrow
                                                else -> emptyList()
                                            }
                                        } else emptyList()
                                    CollegeScheduleUtils.analyzeCollegeDay(day.dateStr, dayRaw)
                                } else null
                                val isCollegeMonday = false

                                val shape: Shape = when {
                                    displayedWeekDays.size == 1 -> RoundedCornerShape(percent = 50)
                                    isFirst -> RoundedCornerShape(
                                        topStart = CornerSize(50),
                                        bottomStart = CornerSize(50),
                                        topEnd = CornerSize(8.dp),
                                        bottomEnd = CornerSize(8.dp)
                                    )
                                    isLast -> RoundedCornerShape(
                                        topStart = CornerSize(8.dp),
                                        bottomStart = CornerSize(8.dp),
                                        topEnd = CornerSize(50),
                                        bottomEnd = CornerSize(50)
                                    )
                                    else -> RoundedCornerShape(8.dp)
                                }

                                val chipBgColor by animateColorAsState(
                                    targetValue = when {
                                        isSelected && isCollegeMonday -> MaterialTheme.colorScheme.tertiary
                                        isSelected -> MaterialTheme.colorScheme.primary
                                        isCollegeMonday -> MaterialTheme.colorScheme.tertiaryContainer
                                        searchMatchCount > 0 -> MaterialTheme.colorScheme.tertiaryContainer
                                        isToday -> if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
                                        else -> if (isDark) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 700f),
                                    label = "chipBg"
                                )

                                val dayNameColor by animateColorAsState(
                                    targetValue = when {
                                        isSelected && isCollegeMonday -> MaterialTheme.colorScheme.onTertiary.copy(alpha = 0.88f)
                                        isSelected -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                        isCollegeMonday -> MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.88f)
                                        searchMatchCount > 0 -> MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.88f)
                                        isToday -> if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    label = "dayNameColor"
                                )

                                val dayNumColor by animateColorAsState(
                                    targetValue = when {
                                        isSelected && isCollegeMonday -> MaterialTheme.colorScheme.onTertiary
                                        isSelected -> MaterialTheme.colorScheme.onPrimary
                                        isCollegeMonday -> MaterialTheme.colorScheme.onTertiaryContainer
                                        searchMatchCount > 0 -> MaterialTheme.colorScheme.onTertiaryContainer
                                        isToday -> if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    label = "dayNumColor"
                                )

                                val mondayBorder = if (isCollegeMonday && !isSelected) {
                                    BorderStroke(1.2.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f))
                                } else null

                                val topLeftShapeKind = when (collegeBadge?.arrivalPair) {
                                    CollegeArrivalPair.SECOND -> CollegeCornerShapeKind.STAR
                                    CollegeArrivalPair.THIRD -> CollegeCornerShapeKind.DIAMOND
                                    CollegeArrivalPair.FOURTH_PLUS -> CollegeCornerShapeKind.TRIANGLE
                                    else -> null
                                }
                                val hasFewerPairsBadge = collegeBadge?.hasFewerPairs == true

                                val topLeftBadgeColor = when {
                                    isSelected && isCollegeMonday -> MaterialTheme.colorScheme.onTertiary
                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                    isCollegeMonday -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                val bottomRightBadgeColor = when {
                                    isSelected && isCollegeMonday -> MaterialTheme.colorScheme.onTertiary
                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                    isCollegeMonday -> MaterialTheme.colorScheme.onTertiaryContainer
                                    else -> MaterialTheme.colorScheme.tertiary
                                }

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(if (isCollegeMode) 46.dp else 40.dp)
                                        .clip(shape)
                                        .clickable {
                                            if (!isSelected) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                userManuallySelectedDay = true
                                                selectedDayIndex = day.dayIndex
                                            }
                                        },
                                    shape = shape,
                                    color = chipBgColor,
                                    border = mondayBorder
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (showCollegeIcons && topLeftShapeKind != null) {
                                            CollegeCornerShapeIcon(
                                                kind = topLeftShapeKind,
                                                color = topLeftBadgeColor,
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(start = 5.dp, top = 4.dp)
                                                    .size(7.dp)
                                            )
                                        }
                                        if (showCollegeIcons && hasFewerPairsBadge) {
                                            CollegeCornerShapeIcon(
                                                kind = CollegeCornerShapeKind.STAR,
                                                color = bottomRightBadgeColor,
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(end = 5.dp, bottom = 4.dp)
                                                    .size(7.dp)
                                            )
                                        }
                                        if (searchMatchCount > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(top = 4.dp, end = 5.dp)
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.onPrimary
                                                        else MaterialTheme.colorScheme.tertiary
                                                    )
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            if (isToday && !isSelected) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(5.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (isCollegeMonday) MaterialTheme.colorScheme.tertiary
                                                            else MaterialTheme.colorScheme.primary
                                                        )
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                            }
                                            Text(
                                                text = day.dayName,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontSize = 11.sp,
                                                fontWeight = if (isSelected || isToday || isCollegeMonday) FontWeight.Bold else FontWeight.Medium,
                                                color = dayNameColor
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = day.dayNumber,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = dayNumColor
                                            )
                                            // Светофор нагрузки дня (v5.7.0)
                                            val dayLoad = remember(weekLessonsMap, day.dateStr, homeworkList) {
                                                ru.mesh.expressive.util.ScheduleInsightsHelper.computeDayLoadLevel(
                                                    lessons = weekLessonsMap[day.dateStr].orEmpty(),
                                                    dateIso = day.dateStr,
                                                    homeworks = homeworkList
                                                )
                                            }
                                            val loadColor = when (dayLoad) {
                                                ru.mesh.expressive.util.DayLoadLevel.LIGHT -> Color(0xFF4CAF50)
                                                ru.mesh.expressive.util.DayLoadLevel.MEDIUM -> Color(0xFFFFB300)
                                                ru.mesh.expressive.util.DayLoadLevel.HEAVY -> Color(0xFFEF5350)
                                            }
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Box(
                                                modifier = Modifier
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(loadColor.copy(alpha = if (isSelected) 0.95f else 0.78f))
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (isCollegeMode && showCollegeIcons) {
                            Spacer(modifier = Modifier.height(7.dp))
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                CollegeLegendChip(
                                    kind = CollegeCornerShapeKind.STAR,
                                    color = MaterialTheme.colorScheme.primary,
                                    label = "к 2-й паре"
                                )
                                CollegeLegendChip(
                                    kind = CollegeCornerShapeKind.DIAMOND,
                                    color = MaterialTheme.colorScheme.primary,
                                    label = "к 3-й паре"
                                )
                                CollegeLegendChip(
                                    kind = CollegeCornerShapeKind.TRIANGLE,
                                    color = MaterialTheme.colorScheme.primary,
                                    label = "к 4+ паре"
                                )
                                CollegeLegendChip(
                                    kind = CollegeCornerShapeKind.STAR,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    label = "справа: ≤2 пар"
                                )
                            }
                        }

                        // Переключатель вида расписания: Дорожная карта / Bento 2D / Список + быстрый тумблер «Пары»
                        Spacer(modifier = Modifier.height(8.dp))
                        val activeSchedMode = advSettings.scheduleViewMode.ifBlank { "ROADMAP" }.let {
                            if (it == "ROADMAP_3D") "ROADMAP" else it
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf(
                                        Triple("ROADMAP", "Карта", Icons.Rounded.Timeline),
                                        Triple("TIKTOK_BENTO", "Bento 2D", Icons.Rounded.Dashboard),
                                        Triple("LIST", "Список", Icons.Rounded.ViewAgenda)
                                    ).forEach { (modeId, label, icon) ->
                                        val selected = activeSchedMode == modeId
                                        Surface(
                                            shape = PillShape,
                                            color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(PillShape)
                                                .clickable {
                                                    if (!selected) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        VibeAdvancedSettingsStore.update(context) {
                                                            it.copy(scheduleViewMode = modeId)
                                                        }
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 6.dp, horizontal = 8.dp),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = icon,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (!isCollegeMode) {
                                val mergeActive = uiMotionStyle.mergeDoubleLessons
                                Surface(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ru.mesh.expressive.data.local.UiMotionStyleStore.setMergeDoubleLessons(context, !mergeActive)
                                    },
                                    shape = PillShape,
                                    color = if (mergeActive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = if (mergeActive) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null
                                ) {
                                    Text(
                                        text = if (mergeActive) "⛓ Пары" else "Пары",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (mergeActive) FontWeight.Bold else FontWeight.Medium,
                                        color = if (mergeActive) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                                    )
                                }
                            }
                        }

                    }
                }
            }

            // 1. Live «До звонка» Break & Lesson Card (Today only, hidden during active search)
            if (showLiveBanner && bellCountdown != null) {
                item(key = "schedule_live_bell_banner") {
                    ScheduleLiveBellCard(
                        bell = bellCountdown,
                        isChipEnabled = liveLessonStatusEnabled,
                        focusClock = if (focusState.isActive) FocusTimerManager.formatClock(focusState.remainingSeconds) else null,
                        onActivateChip = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !MarksNotificationManager.hasNotificationPermission(context)
                            ) {
                                pendingChipActivation = true
                                chipNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                triggerStatusBarChip(bellCountdown)
                            }
                        },
                        onStopFocus = {
                            FocusTimerManager.stop(context)
                            Toast.makeText(context, "Фокус-таймер остановлен", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

            // 2 & 4. Quick Bar ("Портфель" + "Предметы") + Daily / Weekly Workload Analytics Strip
            if (showQuickAnalyticsStrip) {
                item(key = "schedule_quick_workload_strip") {
                    val checkedCount = backpackItems.count { it.itemKey in checkedBackpackKeys }
                    ScheduleQuickWorkloadStrip(
                        backpackTotal = backpackItems.size,
                        backpackChecked = checkedCount,
                        dayWorkload = dayWorkload,
                        weekWorkload = weekWorkload,
                        showWeekWorkload = showWeekWorkload,
                        onOpenBackpack = { showBackpackDialog = true },
                        onOpenSubjects = { showSubjectsSheet = true },
                        onOpenTomorrowDigest = {
                            expressiveHaptics.tap()
                            showTomorrowDigestDialog = true
                        },
                        onExportIcs = {
                            expressiveHaptics.tap()
                            val ok = ru.mesh.expressive.util.IcsCalendarExporter.shareIcsFile(context, weekLessonsMap)
                            if (!ok) {
                                android.widget.Toast.makeText(context, "Не удалось сформировать .ics файл", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        onExportWallpaper = {
                            expressiveHaptics.tap()
                            val ok = ru.mesh.expressive.util.ScheduleWallpaperExporter.exportAndShareLockScreenWallpaper(
                                context = context,
                                weekSchedule = weekLessonsMap
                            )
                            if (!ok) {
                                android.widget.Toast.makeText(context, "Не удалось создать обои расписания", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        onToggleWeekWorkload = { showWeekWorkload = !showWeekWorkload }
                    )
                }
            }

            // Баннер «Можно поспать до… / Домой раньше!» при отмене 1-го или последнего урока (v5.7.0)
            val sleepInInsight = ru.mesh.expressive.util.ScheduleInsightsHelper.computeSleepInInsight(
                weekSchedule[selectedDateStr] ?: lessons
            )
            if (sleepInInsight != null) {
                item(key = "schedule_sleep_in_insight") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (sleepInInsight.isMorningBonus) Icons.Rounded.Bedtime else Icons.Rounded.DirectionsRun,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sleepInInsight.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = sleepInInsight.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                }
            }

            if (subjectCustomization.hiddenSubjects.isNotEmpty()) {
                item(key = "schedule_hidden_subjects_pill") {
                    HiddenSubjectsBannerPill(
                        hiddenCount = subjectCustomization.hiddenSubjects.size,
                        onClick = { showSubjectsSheet = true }
                    )
                }
            }

            // Search status strip when filtering selected day
            if (showSearchStatusStrip) {
                item(key = "schedule_search_status") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Найдено за день: ${daySearchMatches.size}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(
                            onClick = { searchQuery = "" },
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text("Сбросить", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Lessons List for Selected Day (or filtered search results)
            if (searchQuery.isNotBlank()) {
                if (daySearchMatches.isEmpty()) {
                    item(key = "schedule_search_empty_$selectedDayIndex") {
                        val otherMatchingDays = weekDays.filter {
                            it.dayIndex != selectedDayIndex && (weekSearchMatches[it.dateStr] ?: 0) > 0
                        }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .cardBackdropBlur(ExpressiveCardShape),
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = "На этот день совпадений нет",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (otherMatchingDays.isNotEmpty()) {
                                    Text(
                                        text = "Совпадения есть в другие дни недели:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        otherMatchingDays.forEach { day ->
                                            val cnt = weekSearchMatches[day.dateStr] ?: 0
                                            FilledTonalButton(
                                                onClick = {
                                                    userManuallySelectedDay = true
                                                    selectedDayIndex = day.dayIndex
                                                },
                                                shape = PillShape,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Text("${day.dayName} ${day.dayNumber} ($cnt)")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = daySearchMatches,
                        key = { index, match ->
                            "search_${index}_${match.lesson.id.ifBlank { "${selectedDayIndex}_${match.lesson.lessonNumber}_${match.lesson.startTime}_${match.lesson.subject}" }}"
                        },
                        contentType = { _, _ -> "lesson" }
                    ) { _, match ->
                        val lesson = match.lesson
                        val lessonWithDate = remember(lesson, selectedDateStr) {
                            if (lesson.date.isBlank()) lesson.copy(date = selectedDateStr) else lesson
                        }
                        val hasNote = remember(lessonWithDate, lessonNotesVersion) {
                            val key = ScheduleExportHelper.buildLessonNoteKey(lessonWithDate, selectedDateStr)
                            val (noteText, photoPath) = viewModel.sessionManager.getLessonNote(key)
                            noteText.isNotBlank() || photoPath.isNotBlank()
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (match.matchedFields.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.padding(start = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.tertiaryContainer
                                    ) {
                                        Text(
                                            text = "Совпадение: ${match.matchedFields.joinToString(", ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    if ("Тема" in match.matchedFields && !lesson.topic.isNullOrBlank()) {
                                        Text(
                                            text = lesson.topic,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                    } else if ("Заметка" in match.matchedFields && match.noteText.isNotBlank()) {
                                        Text(
                                            text = match.noteText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                    }
                                }
                            }
                            DetailedLessonCard(
                                lesson = lesson,
                                isCompact = isCompactSchedule,
                                isHighlighted = true,
                                hasNote = hasNote,
                                showRoom = showScheduleRoom,
                                showReplacement = showScheduleReplacement,
                                showTeacher = showScheduleTeacher,
                                advSettings = advSettings,
                                subjectCustomization = subjectCustomization,
                                onClick = { viewModel.openLessonDetails(lessonWithDate) }
                            )
                        }
                    }
                }
            } else if (lessons.isEmpty()) {
                item(key = "schedule_empty_$selectedDayIndex") {
                    ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                        title = "Здесь ничего нет",
                        subtitle = "На выбранный день уроков в расписании нет",
                        icon = Icons.Rounded.CalendarToday
                    )
                }
            } else if (advSettings.scheduleViewMode == "TIKTOK_BENTO") {
                item(key = "schedule_tiktok_bento_$selectedDayIndex") {
                    val sanitizedBentoLessons = remember(lessons, isTodaySelected, currentNowTime) {
                        lessons.map { l ->
                            val liveOngoing = isTodaySelected && !l.isCanceled && ScheduleSmartHelper.isLessonOngoing(l, currentNowTime)
                            if (l.isOngoing == liveOngoing) l else l.copy(isOngoing = liveOngoing)
                        }
                    }
                    ru.mesh.expressive.ui.components.TikTokBentoScheduleView(
                        lessons = sanitizedBentoLessons,
                        onLessonClick = { clicked ->
                            val lessonWithDate = if (clicked.date.isBlank()) clicked.copy(date = selectedDateStr) else clicked
                            viewModel.openLessonDetails(lessonWithDate)
                        }
                    )
                }
            } else if (advSettings.scheduleViewMode != "LIST") {
                itemsIndexed(
                    items = lessons,
                    key = { index, it -> "roadmap_${index}_${it.id.ifBlank { "${selectedDayIndex}_${it.lessonNumber}_${it.startTime}_${it.subject}" }}" },
                    contentType = { _, _ -> "lesson_roadmap" }
                ) { index, lesson ->
                    val lessonWithDate = remember(lesson, selectedDateStr) {
                        if (lesson.date.isBlank()) lesson.copy(date = selectedDateStr) else lesson
                    }
                    val displayLesson = remember(lesson, isTodaySelected, currentNowTime) {
                        if (isTodaySelected && !lesson.isCanceled) {
                            val liveOngoing = ScheduleSmartHelper.isLessonOngoing(lesson, currentNowTime)
                            if (lesson.isOngoing == liveOngoing) lesson else lesson.copy(isOngoing = liveOngoing)
                        } else {
                            if (lesson.isOngoing) lesson.copy(isOngoing = false) else lesson
                        }
                    }
                    val hasNote = remember(lessonWithDate, lessonNotesVersion) {
                        val key = ScheduleExportHelper.buildLessonNoteKey(lessonWithDate, selectedDateStr)
                        val (noteText, photoPath) = viewModel.sessionManager.getLessonNote(key)
                        noteText.isNotBlank() || photoPath.isNotBlank()
                    }
                    val nextLesson = lessons.getOrNull(index + 1)
                    LessonRoadmapTimelineItem(
                        lesson = displayLesson,
                        nextLesson = nextLesson,
                        isFirst = index == 0,
                        isLast = index == lessons.lastIndex,
                        isToday = isTodaySelected,
                        nowTime = currentNowTime,
                        isHighlighted = highlightedLessonSubject?.equals(lesson.subject, ignoreCase = true) == true,
                        hasNote = hasNote,
                        showRoom = showScheduleRoom,
                        showReplacement = showScheduleReplacement,
                        showTeacher = showScheduleTeacher,
                        advSettings = advSettings,
                        subjectCustomization = subjectCustomization,
                        onClick = { viewModel.openLessonDetails(lessonWithDate) }
                    )
                }
            } else {
                itemsIndexed(
                    items = lessons,
                    key = { index, it -> "${index}_${it.id.ifBlank { "${selectedDayIndex}_${it.lessonNumber}_${it.startTime}_${it.subject}" }}" },
                    contentType = { _, _ -> "lesson" }
                ) { _, lesson ->
                    val lessonWithDate = remember(lesson, selectedDateStr) {
                        if (lesson.date.isBlank()) lesson.copy(date = selectedDateStr) else lesson
                    }
                    val displayLesson = remember(lesson, isTodaySelected, currentNowTime) {
                        if (isTodaySelected && !lesson.isCanceled) {
                            val liveOngoing = ScheduleSmartHelper.isLessonOngoing(lesson, currentNowTime)
                            if (lesson.isOngoing == liveOngoing) lesson else lesson.copy(isOngoing = liveOngoing)
                        } else {
                            if (lesson.isOngoing) lesson.copy(isOngoing = false) else lesson
                        }
                    }
                    val hasNote = remember(lessonWithDate, lessonNotesVersion) {
                        val key = ScheduleExportHelper.buildLessonNoteKey(lessonWithDate, selectedDateStr)
                        val (noteText, photoPath) = viewModel.sessionManager.getLessonNote(key)
                        noteText.isNotBlank() || photoPath.isNotBlank()
                    }
                    DetailedLessonCard(
                        lesson = displayLesson,
                        isCompact = isCompactSchedule,
                        isHighlighted = highlightedLessonSubject?.equals(lesson.subject, ignoreCase = true) == true,
                        hasNote = hasNote,
                        showRoom = showScheduleRoom,
                        showReplacement = showScheduleReplacement,
                        showTeacher = showScheduleTeacher,
                        advSettings = advSettings,
                        subjectCustomization = subjectCustomization,
                        onClick = { viewModel.openLessonDetails(lessonWithDate) }
                    )
                }
            }

            // Каникулы и график периодов внизу расписания
            item(key = "vacations_card") {
                Spacer(modifier = Modifier.height(6.dp))
                ru.mesh.expressive.ui.components.VacationsCard(
                    viewModel = viewModel,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
        }
    }

    if (showBackpackDialog) {
        val backpackDateStr = selectedDateStr.ifBlank { todayDateStr }
        val backpackDayTitle = ScheduleExportHelper.formatScheduleDayTitle(backpackDateStr)
        BackpackChecklistDialog(
            dayTitle = backpackDayTitle,
            dateStr = backpackDateStr,
            items = backpackItems,
            checkedKeys = checkedBackpackKeys,
            showRoom = showScheduleRoom,
            showTeacher = showScheduleTeacher,
            advSettings = advSettings,
            subjectCustomization = subjectCustomization,
            onToggleItem = { key ->
                val next = if (key in checkedBackpackKeys) {
                    checkedBackpackKeys - key
                } else {
                    checkedBackpackKeys + key
                }
                updateBackpackChecked(next)
            },
            onCheckAll = {
                updateBackpackChecked(backpackItems.map { it.itemKey }.toSet())
            },
            onResetAll = {
                updateBackpackChecked(emptySet())
            },
            onCopyText = {
                val formatted = ScheduleSmartHelper.formatBackpackChecklistAsText(
                    dayTitle = backpackDayTitle,
                    dateStr = backpackDateStr,
                    items = backpackItems,
                    checkedKeys = checkedBackpackKeys
                )
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Портфель $backpackDateStr", formatted))
                Toast.makeText(context, "Чеклист портфеля скопирован", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showBackpackDialog = false }
        )
    }

    if (showScheduleDisplaySheet) {
        ru.mesh.expressive.ui.components.ScheduleDisplaySettingsSheet(
            viewModel = viewModel,
            onDismiss = { showScheduleDisplaySheet = false }
        )
    }

    if (showExportSheet) {
        val exportDateStr = daysDates.getOrNull(selectedDayIndex) ?: todayDateStr
        val exportLessons = resolveLessonsForDay(exportDateStr, selectedDayIndex)
        val exportDayTitle = ScheduleExportHelper.formatScheduleDayTitle(exportDateStr)

        ScheduleExportBottomSheet(
            dayTitle = exportDayTitle,
            lessons = exportLessons,
            onShareText = {
                showExportSheet = false
                val text = ScheduleExportHelper.formatScheduleAsText(exportDateStr, exportDayTitle, exportLessons)
                runCatching {
                    context.startActivity(ScheduleExportHelper.buildShareTextIntent(text))
                }
            },
            onSavePng = {
                showExportSheet = false
                coroutineScope.launch {
                    val uri = withContext(Dispatchers.IO) {
                        val bmp = ScheduleExportHelper.renderScheduleCardBitmap(exportDateStr, exportDayTitle, exportLessons)
                        try {
                            ScheduleExportHelper.saveBitmapToGalleryAndGetUri(
                                context,
                                bmp,
                                "schedule_${exportDateStr}.png"
                            )
                        } finally {
                            bmp.recycle()
                        }
                    }
                    val msg = if (uri != null) {
                        "Карточка сохранена в Pictures/MeshExpressive"
                    } else {
                        "Не удалось сохранить карточку расписания"
                    }
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            onSharePng = {
                showExportSheet = false
                coroutineScope.launch {
                    val uri = withContext(Dispatchers.IO) {
                        val bmp = ScheduleExportHelper.renderScheduleCardBitmap(exportDateStr, exportDayTitle, exportLessons)
                        try {
                            ScheduleExportHelper.saveBitmapToGalleryAndGetUri(
                                context,
                                bmp,
                                "schedule_${exportDateStr}.png"
                            )
                        } finally {
                            bmp.recycle()
                        }
                    }
                    if (uri != null) {
                        runCatching {
                            context.startActivity(ScheduleExportHelper.buildShareImageIntent(uri))
                        }
                    } else {
                        android.widget.Toast.makeText(
                            context,
                            "Не удалось подготовить PNG",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            onAddLessonToCalendar = { lesson ->
                showExportSheet = false
                runCatching {
                    context.startActivity(ScheduleExportHelper.buildCalendarLessonIntent(lesson, exportDateStr))
                }.onFailure {
                    android.widget.Toast.makeText(
                        context,
                        "Приложение календаря не найдено",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onDismiss = { showExportSheet = false }
        )
    }

    if (showSubjectsSheet) {
        SubjectCustomizationSheet(
            subjectSummaries = subjectSummaries,
            weekSchedule = weekSchedule,
            extraSubjects = (scheduleToday + scheduleTomorrow).map { it.subject },
            onDismiss = { showSubjectsSheet = false }
        )
    }

    if (showTomorrowDigestDialog) {
        val tomorrowLessonsForDigest = weekSchedule[tomorrowDateStr]?.takeIf { it.isNotEmpty() } ?: scheduleTomorrow
        ClassChatDigestDialog(
            dateIso = tomorrowDateStr,
            lessons = tomorrowLessonsForDigest,
            homeworks = homeworkList,
            subjectCustomState = subjectCustomization,
            onDismiss = { showTomorrowDigestDialog = false }
        )
    }
}

@Composable
private fun ScheduleLiveBellCard(
    bell: BellCountdownState,
    isChipEnabled: Boolean,
    focusClock: String?,
    onActivateChip: () -> Unit,
    onStopFocus: () -> Unit
) {
    val containerColor = when (bell.phase) {
        BellPhase.IN_LESSON -> MaterialTheme.colorScheme.primaryContainer
        BellPhase.BREAK -> if (bell.isWindowGap) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        }
        BellPhase.BEFORE_FIRST -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (bell.phase) {
        BellPhase.IN_LESSON -> MaterialTheme.colorScheme.onPrimaryContainer
        BellPhase.BREAK -> if (bell.isWindowGap) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        }
        BellPhase.BEFORE_FIRST -> MaterialTheme.colorScheme.onSurface
    }
    val accentColor = when (bell.phase) {
        BellPhase.IN_LESSON -> MaterialTheme.colorScheme.primary
        BellPhase.BREAK -> if (bell.isWindowGap) {
            MaterialTheme.colorScheme.tertiary
        } else {
            MaterialTheme.colorScheme.secondary
        }
        BellPhase.BEFORE_FIRST -> MaterialTheme.colorScheme.primary
    }

    val pulseTransition = rememberInfiniteTransition(label = "bellPulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bellPulseAlpha"
    )

    val phaseBadge = when (bell.phase) {
        BellPhase.IN_LESSON -> "ИДЁТ УРОК"
        BellPhase.BREAK -> if (bell.isWindowGap) "ОКНО • ПЕРЕМЕНА" else "ПЕРЕМЕНА"
        BellPhase.BEFORE_FIRST -> "СКОРО ЗВОНОК"
    }
    val countdownLabel = when (bell.phase) {
        BellPhase.IN_LESSON -> "До звонка ${ScheduleSmartHelper.formatDurationMmSs(bell.remainingSeconds)}"
        BellPhase.BREAK -> "До урока ${ScheduleSmartHelper.formatDurationMmSs(bell.remainingSeconds)}"
        BellPhase.BEFORE_FIRST -> "Через ${ScheduleSmartHelper.formatMinutesShort(bell.remainingMinutes)}"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveHeroShape),
        shape = ExpressiveHeroShape,
        border = BorderStroke(
            width = if (bell.phase == BellPhase.IN_LESSON) 1.dp else 0.75.dp,
            color = if (bell.phase == BellPhase.IN_LESSON) {
                accentColor.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
            }
        ),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = PillShape,
                    color = accentColor.copy(alpha = 0.16f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .alpha(if (bell.phase != BellPhase.BEFORE_FIRST) pulseAlpha else 1f)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Text(
                            text = phaseBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = accentColor
                        )
                    }
                }

                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = countdownLabel,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = bell.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = bell.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            M3WavyProgressIndicator(
                progress = bell.progress,
                color = accentColor,
                trackColor = contentColor.copy(alpha = 0.18f),
                isAnimated = bell.phase != BellPhase.BEFORE_FIRST
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onActivateChip,
                    shape = PillShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                        contentColor = accentColor
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Чип статус-бара S25 Ultra",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isChipEnabled) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(ScoreGreen)
                        )
                    }
                }

                if (focusClock != null) {
                    Surface(
                        onClick = onStopFocus,
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Остановить фокус",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = focusClock,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleQuickWorkloadStrip(
    backpackTotal: Int,
    backpackChecked: Int,
    dayWorkload: DayWorkloadSummary,
    weekWorkload: WeekWorkloadSummary,
    showWeekWorkload: Boolean,
    onOpenBackpack: () -> Unit,
    onOpenSubjects: () -> Unit = {},
    onOpenTomorrowDigest: () -> Unit = {},
    onExportIcs: () -> Unit = {},
    onExportWallpaper: () -> Unit = {},
    onToggleWeekWorkload: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Backpack action pill
            Surface(
                onClick = onOpenBackpack,
                shape = PillShape,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Checklist,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (backpackTotal > 0) "Портфель $backpackChecked/$backpackTotal" else "Портфель",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1
                    )
                }
            }

            // 1b. Subject customization pill
            Surface(
                onClick = onOpenSubjects,
                shape = PillShape,
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Предметы",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1
                    )
                }
            }

            // 1c. Tomorrow class chat digest pill (v5.3.0)
            Surface(
                onClick = onOpenTomorrowDigest,
                shape = PillShape,
                color = MaterialTheme.colorScheme.tertiaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forum,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Сводка на завтра",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1
                    )
                }
            }

            // 1.5. Экспорт расписания недели в .ics (Google / Samsung Календарь)
            Surface(
                onClick = onExportIcs,
                shape = PillShape,
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Event,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "В календарь (.ics)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1
                    )
                }
            }

            // 1.6. Экспорт расписания недели в PNG-обои для экрана блокировки (v5.7.0)
            Surface(
                onClick = onExportWallpaper,
                shape = PillShape,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wallpaper,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Обои",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1
                    )
                }
            }

            // 2. Total lessons pill
            WorkloadMetricPill(
                text = "${dayWorkload.totalLessons} ур.",
                icon = Icons.Rounded.Schedule,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            )

            // 3. Control / test works pill
            val hasKr = dayWorkload.controlWorksCount > 0
            WorkloadMetricPill(
                text = "КР/СР: ${dayWorkload.controlWorksCount}",
                icon = Icons.Rounded.Quiz,
                containerColor = if (hasKr) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (hasKr) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )

            // 4. Breaks / window gaps (>30 min) pill
            val hasWindows = dayWorkload.windowGapsCount > 0
            val breakText = when {
                hasWindows -> "Окна: ${dayWorkload.windowGapsCount} (${dayWorkload.windowMinutes}м)"
                dayWorkload.breaksCount > 0 -> "Перемены: ${dayWorkload.breaksCount} (${dayWorkload.totalBreakMinutes}м)"
                else -> "Окон: 0"
            }
            WorkloadMetricPill(
                text = breakText,
                icon = Icons.Rounded.HourglassTop,
                containerColor = if (hasWindows) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (hasWindows) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )

            // 5. Marks received that day pill
            val hasMarks = dayWorkload.marksCount > 0
            val marksText = if (hasMarks) {
                val preview = dayWorkload.marksLabels.take(3).joinToString(", ")
                val ellipsis = if (dayWorkload.marksLabels.size > 3) "…" else ""
                "Оценки: ${dayWorkload.marksCount} ($preview$ellipsis)"
            } else {
                "Оценки: 0"
            }
            WorkloadMetricPill(
                text = marksText,
                icon = Icons.Rounded.Grade,
                containerColor = if (hasMarks) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (hasMarks) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )

            // 6. Toggle weekly summary pill
            Surface(
                onClick = onToggleWeekWorkload,
                shape = PillShape,
                color = if (showWeekWorkload) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BarChart,
                        contentDescription = "Недельная нагрузка",
                        tint = if (showWeekWorkload) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Неделя",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (showWeekWorkload) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showWeekWorkload,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .cardBackdropBlur(RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BarChart,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Неделя: ${weekWorkload.totalLessons} ур. • КР/СР: ${weekWorkload.controlWorksCount} • Окна: ${weekWorkload.windowGapsCount} • Оценок: ${weekWorkload.marksCount}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (weekWorkload.heaviestDayLessons > 0) {
                        Text(
                            text = "Пик: ${weekWorkload.heaviestDayLessons} ур.",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkloadMetricPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = PillShape,
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackpackChecklistDialog(
    dayTitle: String,
    dateStr: String,
    items: List<BackpackChecklistItem>,
    checkedKeys: Set<String>,
    showRoom: Boolean,
    showTeacher: Boolean,
    advSettings: VibeAdvancedSettings = VibeAdvancedSettings(),
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    onToggleItem: (String) -> Unit,
    onCheckAll: () -> Unit,
    onResetAll: () -> Unit,
    onCopyText: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val checkedCount = items.count { it.itemKey in checkedKeys }
    val progress = if (items.isEmpty()) 0f else checkedCount.toFloat() / items.size.toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 400f),
        label = "backpackProgress"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 660.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(40.dp)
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
                                text = "Портфель к урокам",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${dayTitle.ifBlank { dateStr }} • Собрано $checkedCount из ${items.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                    }
                }

                if (items.isNotEmpty()) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(PillShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCheckAll()
                            },
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1.45f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DoneAll,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Отметить всё",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onResetAll()
                            },
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Сброс",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        ExpressiveIconButton(
                            tooltipText = "Скопировать чеклист",
                            shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = onCopyText,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Скопировать чеклист",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (items.isEmpty()) {
                    ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                        title = "Уроков нет",
                        subtitle = "На выбранный день портфель собирать не нужно",
                        icon = Icons.Rounded.CalendarToday
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(
                            items = items,
                            key = { idx, it -> "${idx}_${it.itemKey}" }
                        ) { index, item ->
                            val isChecked = item.itemKey in checkedKeys
                            val shape = expressiveSheetSegmentShape(index, items.size)
                            val cardColor by animateColorAsState(
                                targetValue = if (isChecked) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                label = "backpackRowBg"
                            )
                            Surface(
                                shape = shape,
                                color = cardColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleItem(item.itemKey)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onToggleItem(item.itemKey)
                                        },
                                        modifier = Modifier.size(24.dp)
                                    )

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${if (item.lessonNumber > 0) "${item.lessonNumber}. " else ""}${SubjectCustomizationStore.formatDisplayName(item.subject, subjectCustomization)}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isChecked) {
                                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            textDecoration = if (isChecked) {
                                                androidx.compose.ui.text.style.TextDecoration.LineThrough
                                            } else {
                                                null
                                            }
                                        )

                                        val metaLine = buildList {
                                            if (item.startTime.isNotBlank()) {
                                                add(
                                                    if (item.endTime.isNotBlank()) "${item.startTime}–${item.endTime}"
                                                    else item.startTime
                                                )
                                            }
                                            if (showRoom && item.room.isNotBlank()) add(item.room)
                                            if (showTeacher && item.teacherName.isNotBlank()) add(item.teacherName)
                                        }.joinToString(" • ")

                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        val showReplacedChip = ScheduleChangeDetector.shouldShowReplacementBadgeInUi(
                                            subject = item.subject,
                                            isReplaced = item.isReplaced,
                                            settings = advSettings
                                        )
                                        if (item.hasUncompletedCdz || item.attachedFilesCount > 0 || item.isControlWork || item.isHomeworkDone || showReplacedChip) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                if (item.hasUncompletedCdz) {
                                                    Surface(
                                                        shape = PillShape,
                                                        color = MaterialTheme.colorScheme.tertiaryContainer
                                                    ) {
                                                        Text(
                                                            text = if (item.uncompletedCdzCount > 1) "ЦДЗ: ${item.uncompletedCdzCount}" else "ЦДЗ",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                if (item.attachedFilesCount > 0) {
                                                    Surface(
                                                        shape = PillShape,
                                                        color = MaterialTheme.colorScheme.secondaryContainer
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.AttachFile,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                                modifier = Modifier.size(11.dp)
                                                            )
                                                            Text(
                                                                text = "${item.attachedFilesCount}",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                                            )
                                                        }
                                                    }
                                                }
                                                if (item.isControlWork) {
                                                    Surface(
                                                        shape = PillShape,
                                                        color = MaterialTheme.colorScheme.errorContainer
                                                    ) {
                                                        Text(
                                                            text = "КР/СР",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                if (item.isHomeworkDone) {
                                                    Surface(
                                                        shape = PillShape,
                                                        color = ScoreGreenContainer
                                                    ) {
                                                        Text(
                                                            text = "ДЗ готово",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = ScoreGreen,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                if (showReplacedChip) {
                                                    Surface(
                                                        shape = PillShape,
                                                        color = ScoreOrangeContainer
                                                    ) {
                                                        Text(
                                                            text = "Замена",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = ScoreOrange,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        if (!item.homeworkText.isNullOrBlank()) {
                                            Text(
                                                text = "ДЗ: ${item.homeworkText.replace("\n", " ")}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        if (item.noteText.isNotBlank() || item.hasNotePhoto) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.EditNote,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = buildString {
                                                        if (item.noteText.isNotBlank()) {
                                                            append(item.noteText.replace("\n", " "))
                                                        }
                                                        if (item.hasNotePhoto) {
                                                            if (isNotEmpty()) append(" • ")
                                                            append("Фото конспекта")
                                                        }
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 2,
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
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleExportBottomSheet(
    dayTitle: String,
    lessons: List<LessonScheduleItem>,
    onShareText: () -> Unit,
    onSavePng: () -> Unit,
    onSharePng: () -> Unit,
    onAddLessonToCalendar: (LessonScheduleItem) -> Unit,
    onDismiss: () -> Unit
) {
    var showCalendarPicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Экспорт расписания",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "$dayTitle • уроков: ${lessons.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!showCalendarPicker) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSharePng() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Поделиться карточкой PNG", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Красивое изображение со всеми уроками и ДЗ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSavePng() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Сохранить PNG в галерею", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Папка Pictures/MeshExpressive", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onShareText() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Отправить текстом", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Список уроков, времени, кабинетов и ДЗ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                val activeLessons = lessons.filter { !it.isCanceled && it.subject.isNotBlank() }
                if (activeLessons.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { showCalendarPicker = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Event, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Добавить урок в Календарь", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("Создать событие без дополнительных разрешений", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                Text(
                    text = "Выберите урок для добавления в Календарь:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                lessons.filter { !it.isCanceled && it.subject.isNotBlank() }.forEach { lesson ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onAddLessonToCalendar(lesson) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${if (lesson.lessonNumber > 0) "${lesson.lessonNumber}. " else ""}${lesson.subject}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                val sub = listOfNotNull(
                                    lesson.startTime.takeIf { it.isNotBlank() }?.let { "$it–${lesson.endTime}" },
                                    lesson.room.takeIf { it.isNotBlank() }?.let { "каб. $it" }
                                ).joinToString(" • ")
                                if (sub.isNotBlank()) {
                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                TextButton(onClick = { showCalendarPicker = false }, shape = PillShape) {
                    Text("Назад")
                }
            }
        }
    }
}

@Composable
fun DetailedLessonCard(
    lesson: LessonScheduleItem,
    isCompact: Boolean = false,
    isHighlighted: Boolean = false,
    hasNote: Boolean = false,
    showRoom: Boolean = true,
    showReplacement: Boolean = true,
    showTeacher: Boolean = true,
    advSettings: VibeAdvancedSettings = VibeAdvancedSettings(),
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    onClick: (() -> Unit)? = null
) {
    val displaySubject = remember(lesson.subject, subjectCustomization) {
        SubjectCustomizationStore.formatNameWithoutEmoji(lesson.subject, subjectCustomization)
    }
    val isControlWork = lesson.isControlWork ||
        lesson.lessonFormName?.contains("Контрольн", ignoreCase = true) == true
    val isReplacedTeacher = showReplacement &&
        ScheduleChangeDetector.shouldShowReplacementBadgeInUi(lesson, advSettings)
    val isCanceled = showReplacement && lesson.isCanceled
    val displayTeacher = if (showTeacher) lesson.teacherName.takeIf { it.isNotBlank() && it != "Учитель" } else null
    val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current
    val replaceOrange = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
    val ongoingGradientBrush = if (lesson.isOngoing) {
        Brush.linearGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
                MaterialTheme.colorScheme.surfaceContainerLow
            )
        )
    } else null
    val cardBorder = if (lesson.isOngoing) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    } else {
        BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f))
    }
    if (isCompact) {
        val compactShape = RoundedCornerShape(16.dp)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .cardBackdropBlur(compactShape)
                .searchHighlight(isHighlighted, cornerRadius = 16.dp)
                .clip(compactShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            shape = compactShape,
            border = cardBorder,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (ongoingGradientBrush != null) Modifier.background(ongoingGradientBrush) else Modifier)
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (lesson.isOngoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "${lesson.lessonNumber}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (lesson.isOngoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                SubjectExpressiveIconBadge(
                                    subjectName = lesson.subject,
                                    state = subjectCustomization,
                                    size = 24.dp
                                )
                                Text(
                                    text = displaySubject,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .privacyCategoryBlur(
                                            category = PrivacyMaskCategory.LESSONS,
                                            shape = RoundedCornerShape(6.dp),
                                            blurRadius = 9.dp
                                        )
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                LessonAttendanceBadge(status = lesson.attendanceStatus, compact = true)
                                if (lesson.marks.isNotEmpty()) {
                                    lesson.marks.forEach { m ->
                                        val isPt = m.isPoint || m.rawValue.endsWith(".") || m.rawValue == "."
                                        val baseText = when {
                                            m.rawValue.isNotBlank() -> m.rawValue
                                            isPt -> if (m.value > 0) "${m.value}." else "•"
                                            else -> "${m.value}"
                                        }
                                        val weightSup = if (m.weight > 1.0) formatWeightSuperscript(m.weight) else ""
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isPt) ScoreOrangeContainer else MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = RoundedCornerShape(8.dp),
                                                blurRadius = 8.dp
                                            )
                                        ) {
                                            Text(
                                                text = "$baseText$weightSup",
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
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
                                        val weightSup = if (lesson.markWeight > 1.0) formatWeightSuperscript(lesson.markWeight) else ""
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isPt) ScoreOrangeContainer else MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = RoundedCornerShape(8.dp),
                                                blurRadius = 8.dp
                                            )
                                        ) {
                                            Text(
                                                text = "$baseText$weightSup",
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${lesson.startTime}–${lesson.endTime}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = if (lesson.isOngoing) FontWeight.Bold else FontWeight.Medium,
                                color = if (lesson.isOngoing) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.LESSONS,
                                    shape = RoundedCornerShape(6.dp),
                                    blurRadius = 8.dp
                                )
                            )
                            if (showRoom && lesson.room.isNotBlank() && lesson.room != "—") {
                                Surface(
                                    shape = PillShape,
                                    color = if (lesson.isOngoing) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.LESSONS,
                                        shape = PillShape,
                                        blurRadius = 8.dp
                                    )
                                ) {
                                    Text(
                                        text = lesson.room,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (lesson.isOngoing) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (lesson.isMergedPair) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.tertiaryContainer
                                ) {
                                    Text(
                                        text = "Пара",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                            if (isControlWork) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = "КР",
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                            if (isReplacedTeacher) {
                                Surface(
                                    shape = PillShape,
                                    color = replaceOrange.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = "Замена",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = replaceOrange
                                    )
                                }
                            }
                            if (isCanceled) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = "Отменено",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                            if (hasNote) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.EditNote,
                                        contentDescription = "Есть заметка",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                            .size(13.dp)
                                    )
                                }
                            }
                        }

                        if (!displayTeacher.isNullOrBlank()) {
                            Text(
                                text = displayTeacher,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.LESSONS,
                                    shape = RoundedCornerShape(5.dp),
                                    blurRadius = 8.dp
                                )
                            )
                        }
                    }
                }

                if (!lesson.homework.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    ru.mesh.expressive.ui.components.LinkifiedText(
                        text = "ДЗ: ${lesson.homework}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(start = 36.dp)
                            .privacyCategoryBlur(
                                category = PrivacyMaskCategory.HOMEWORK,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 9.dp
                            )
                    )
                }
            }
        }
    } else {
        // Standard detailed view: crisp M3 Expressive tonal layering + tabular times + room pill
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .cardBackdropBlur(ExpressiveCardShape)
                .searchHighlight(isHighlighted, cornerRadius = 22.dp)
                .clip(ExpressiveCardShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            shape = ExpressiveCardShape,
            border = cardBorder,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (ongoingGradientBrush != null) Modifier.background(ongoingGradientBrush) else Modifier)
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (lesson.isOngoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${lesson.lessonNumber}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = if (lesson.isOngoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = "${lesson.startTime} – ${lesson.endTime}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = if (lesson.isOngoing) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            modifier = Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.LESSONS,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 8.dp
                            )
                        )
                        if (showRoom && lesson.room.isNotBlank() && lesson.room != "—") {
                            Surface(
                                shape = PillShape,
                                color = if (lesson.isOngoing) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.LESSONS,
                                    shape = PillShape,
                                    blurRadius = 8.dp
                                )
                            ) {
                                Text(
                                    text = lesson.room,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (lesson.isOngoing) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LessonAttendanceBadge(status = lesson.attendanceStatus, compact = false)
                        if (lesson.marks.isNotEmpty()) {
                            if (lesson.marks.size > 1) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    lesson.marks.forEach { m ->
                                        val isPt = m.isPoint || m.rawValue.endsWith(".") || m.rawValue == "."
                                        val baseText = when {
                                            m.rawValue.isNotBlank() -> m.rawValue
                                            isPt -> if (m.value > 0) "${m.value}." else "•"
                                            else -> "${m.value}"
                                        }
                                        val weightSup = if (m.weight > 1.0) formatWeightSuperscript(m.weight) else ""
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isPt) ScoreOrangeContainer else MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = RoundedCornerShape(10.dp),
                                                blurRadius = 8.dp
                                            )
                                        ) {
                                            Text(
                                                text = "$baseText$weightSup",
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }
                            } else {
                                val m = lesson.marks.first()
                                val isPt = m.isPoint || m.rawValue.endsWith(".") || m.rawValue == "."
                                val baseText = when {
                                    m.rawValue.isNotBlank() -> m.rawValue
                                    isPt -> if (m.value > 0) "${m.value}." else "•"
                                    else -> "${m.value}"
                                }
                                val weightSup = if (m.weight > 1.0) formatWeightSuperscript(m.weight) else ""
                                val prefix = if (isPt) "Точка: " else "Оценка: "
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isPt) ScoreOrangeContainer else MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.MARKS,
                                        shape = RoundedCornerShape(10.dp),
                                        blurRadius = 8.dp
                                    )
                                ) {
                                    Text(
                                        text = "$prefix$baseText$weightSup",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        } else {
                            val hasDetailedMark = lesson.mark != null || lesson.isPoint || !lesson.rawMark.isNullOrBlank()
                            if (hasDetailedMark) {
                                val isPt = lesson.isPoint || lesson.rawMark?.endsWith(".") == true || lesson.rawMark == "."
                                val baseText = when {
                                    !lesson.rawMark.isNullOrBlank() -> lesson.rawMark
                                    isPt -> if (lesson.mark != null) "${lesson.mark}." else "•"
                                    lesson.mark != null -> "${lesson.mark}"
                                    else -> "•"
                                }
                                val weightSup = if (lesson.markWeight > 1.0) formatWeightSuperscript(lesson.markWeight) else ""
                                val prefix = if (isPt) "Точка: " else "Оценка: "
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isPt) ScoreOrangeContainer else MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.MARKS,
                                        shape = RoundedCornerShape(10.dp),
                                        blurRadius = 8.dp
                                    )
                                ) {
                                    Text(
                                        text = "$prefix$baseText$weightSup",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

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
                    if (lesson.isMergedPair) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                text = "Пара",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                    if (isControlWork) {
                        val badgeText = lesson.lessonFormName?.takeIf { it.isNotBlank() } ?: "КР"
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = badgeText,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (lesson.isOngoing) {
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
                    if (hasNote) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EditNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Заметка",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }

                if (!displayTeacher.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = displayTeacher,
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

                if (isCanceled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Отменено",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                if (isReplacedTeacher) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = PillShape,
                        color = replaceOrange.copy(alpha = 0.14f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                tint = replaceOrange,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Замена учителя",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = replaceOrange
                            )
                        }
                    }
                }

                if (!lesson.homework.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .privacyCategoryBlur(
                                category = PrivacyMaskCategory.HOMEWORK,
                                shape = RoundedCornerShape(14.dp),
                                blurRadius = 10.dp
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "ДЗ",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 1.dp)
                            )
                            ru.mesh.expressive.ui.components.LinkifiedText(
                                text = lesson.homework,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LessonAttendanceBadge(
    status: ru.mesh.expressive.data.model.AttendanceType,
    compact: Boolean = false
) {
    if (status == ru.mesh.expressive.data.model.AttendanceType.PRESENT) return
    val (label, bg, fg) = when (status) {
        ru.mesh.expressive.data.model.AttendanceType.ABSENT_UNEXCUSED -> Triple(
            "Н",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        ru.mesh.expressive.data.model.AttendanceType.ABSENT_ILLNESS,
        ru.mesh.expressive.data.model.AttendanceType.ABSENT_EXCUSED -> Triple(
            "Н",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer
        )
        ru.mesh.expressive.data.model.AttendanceType.LATE -> Triple(
            if (compact) "Оп." else "Опоздание",
            ScoreOrangeContainer,
            ScoreOrange
        )
        ru.mesh.expressive.data.model.AttendanceType.PRESENT -> return
    }
    Surface(
        shape = RoundedCornerShape(if (compact) 8.dp else 10.dp),
        color = bg
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(
                horizontal = if (compact) 8.dp else 9.dp,
                vertical = if (compact) 2.dp else 4.dp
            ),
            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg
        )
    }
}

@Composable
private fun ScheduleAbsencePreviewContent() {
    val lessons = listOf(
        LessonScheduleItem(
            id = "l1",
            subject = "Алгебра",
            lessonNumber = 1,
            startTime = "08:30",
            endTime = "09:15",
            room = "Каб. 305",
            attendanceStatus = ru.mesh.expressive.data.model.AttendanceType.ABSENT_UNEXCUSED,
            homework = "Параграф 12, № 12.1–12.5"
        ),
        LessonScheduleItem(
            id = "l2",
            subject = "Физика",
            lessonNumber = 2,
            startTime = "09:25",
            endTime = "10:10",
            room = "Каб. 402",
            attendanceStatus = ru.mesh.expressive.data.model.AttendanceType.ABSENT_ILLNESS,
            mark = 5
        ),
        LessonScheduleItem(
            id = "l3",
            subject = "История",
            lessonNumber = 3,
            startTime = "10:25",
            endTime = "11:10",
            room = "Каб. 210",
            attendanceStatus = ru.mesh.expressive.data.model.AttendanceType.LATE
        )
    )
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DetailedLessonCard(lesson = lessons[0], isCompact = false, onClick = {})
            DetailedLessonCard(lesson = lessons[1], isCompact = false, onClick = {})
            DetailedLessonCard(lesson = lessons[2], isCompact = true, onClick = {})
            DetailedLessonCard(lesson = lessons[0], isCompact = true, onClick = {})
        }
    }
}

@Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_NO)
@Composable
fun ScheduleAbsenceLightPreview() {
    MeshExpressiveTheme(darkTheme = false, accentId = "MONOCHROME") {
        ScheduleAbsencePreviewContent()
    }
}

@Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ScheduleAbsenceDarkPreview() {
    MeshExpressiveTheme(darkTheme = true, accentId = "MONOCHROME") {
        ScheduleAbsencePreviewContent()
    }
}

@Composable
private fun ScheduleCollegePairPreviewContent() {
    val rawLessons = listOf(
        LessonScheduleItem(
            id = "p1",
            subject = "Информатика и ИКТ",
            lessonNumber = 1,
            date = "2026-12-01",
            startTime = "08:30",
            endTime = "09:15",
            room = "Каб. 305",
            marks = listOf(
                ru.mesh.expressive.data.model.MarkItem(
                    id = "m1",
                    subject = "Информатика и ИКТ",
                    value = 5,
                    rawValue = "5",
                    weight = 1.0,
                    date = "2026-12-01"
                )
            ),
            homework = "Лабораторная работа №4"
        ),
        LessonScheduleItem(
            id = "p2",
            subject = "Информатика и ИКТ",
            lessonNumber = 2,
            date = "2026-12-01",
            startTime = "09:25",
            endTime = "10:10",
            room = "Каб. 305",
            attendanceStatus = AttendanceType.LATE,
            marks = listOf(
                ru.mesh.expressive.data.model.MarkItem(
                    id = "m2",
                    subject = "Информатика и ИКТ",
                    value = 4,
                    rawValue = "4",
                    weight = 2.0,
                    date = "2026-12-01"
                )
            ),
            homework = "Подготовить отчёт по заданию"
        ),
        LessonScheduleItem(
            id = "p3",
            subject = "Высшая математика",
            lessonNumber = 3,
            date = "2026-12-01",
            startTime = "10:25",
            endTime = "11:55",
            room = "Каб. 214",
            homework = "№ 15.4–15.8"
        )
    )
    val merged = CollegeScheduleUtils.mergeConsecutiveCollegePairs(rawLessons)
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            merged.forEach { lesson ->
                DetailedLessonCard(lesson = lesson, isCompact = false, onClick = {})
            }
            DetailedLessonCard(lesson = merged.first(), isCompact = true, onClick = {})
        }
    }
}

@Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_NO)
@Composable
fun ScheduleCollegePairLightPreview() {
    MeshExpressiveTheme(darkTheme = false, accentId = "MONOCHROME") {
        ScheduleCollegePairPreviewContent()
    }
}

@Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ScheduleCollegePairDarkPreview() {
    MeshExpressiveTheme(darkTheme = true, accentId = "MONOCHROME") {
        ScheduleCollegePairPreviewContent()
    }
}

private enum class RoadmapLessonPhase {
    PAST,
    ACTIVE,
    UPCOMING,
    CANCELED
}

private fun parseRoadmapHm(raw: String?): java.time.LocalTime? {
    val clean = raw?.trim()?.take(5).orEmpty()
    if (clean.length < 4) return null
    return runCatching { java.time.LocalTime.parse(clean) }.getOrNull()
}

private fun formatRoadmapRoomShort(room: String?): String {
    val clean = room?.trim().orEmpty()
    if (clean.isBlank() || clean == "—") return ""
    return if (clean.startsWith("Каб", ignoreCase = true)) clean else "Каб. $clean"
}

@Composable
private fun LessonRoadmapTimelineItem(
    lesson: LessonScheduleItem,
    nextLesson: LessonScheduleItem?,
    isFirst: Boolean,
    isLast: Boolean,
    isToday: Boolean,
    nowTime: java.time.LocalTime,
    isHighlighted: Boolean,
    hasNote: Boolean,
    showRoom: Boolean,
    showReplacement: Boolean,
    showTeacher: Boolean,
    advSettings: VibeAdvancedSettings,
    subjectCustomization: SubjectCustomizationState = SubjectCustomizationState(),
    onClick: () -> Unit
) {
    val displaySubject = remember(lesson.subject, subjectCustomization) {
        SubjectCustomizationStore.formatNameWithoutEmoji(lesson.subject, subjectCustomization)
    }
    val startTime = remember(lesson.startTime) { parseRoadmapHm(lesson.startTime) }
    val endTime = remember(lesson.endTime) { parseRoadmapHm(lesson.endTime) }
    val nowSec = nowTime.toSecondOfDay()
    val startSec = startTime?.toSecondOfDay()
    val endSec = endTime?.toSecondOfDay()

    val phase = when {
        lesson.isCanceled -> RoadmapLessonPhase.CANCELED
        isToday && lesson.isOngoing -> RoadmapLessonPhase.ACTIVE
        isToday && startSec != null && endSec != null && nowSec in startSec until endSec -> RoadmapLessonPhase.ACTIVE
        isToday && endSec != null && nowSec >= endSec -> RoadmapLessonPhase.PAST
        else -> RoadmapLessonPhase.UPCOMING
    }

    val activeProgress = if (phase == RoadmapLessonPhase.ACTIVE && startSec != null && endSec != null && endSec > startSec) {
        ((nowSec - startSec).toFloat() / (endSec - startSec).toFloat()).coerceIn(0f, 1f)
    } else 0f

    val activeRemainingMin = if (phase == RoadmapLessonPhase.ACTIVE && endSec != null && endSec > nowSec) {
        ((endSec - nowSec + 59) / 60).coerceAtLeast(1)
    } else 0

    val isDark = LocalIsDarkTheme.current
    val replaceOrange = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
    val replaceOrangeContainer = if (isDark) Color(0xFF3E2712) else Color(0xFFFFF3E0)
    val isReplaced = showReplacement && ScheduleChangeDetector.shouldShowReplacementBadgeInUi(lesson, advSettings)
    val isControlWork = lesson.isControlWork ||
        lesson.lessonFormName?.contains("Контрольн", ignoreCase = true) == true
    val displayTeacher = if (showTeacher) lesson.teacherName.takeIf { it.isNotBlank() && it != "Учитель" } else null
    val cardRadius = LocalVibeCardCornerRadiusDp.current
    val cardShape = RoundedCornerShape(cardRadius)
    val densityMode = LocalVibeDensityMode.current
    val cardPadV = when (densityMode) {
        "COMPACT" -> 10.dp
        "COZY" -> 16.dp
        else -> 13.dp
    }
    val cardPadH = when (densityMode) {
        "COMPACT" -> 12.dp
        "COZY" -> 16.dp
        else -> 14.dp
    }

    val lineCompletedColor = MaterialTheme.colorScheme.primary
    val linePendingColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val topLineColor = when (phase) {
        RoadmapLessonPhase.PAST, RoadmapLessonPhase.ACTIVE -> lineCompletedColor
        else -> linePendingColor
    }
    val bottomLineColor = when (phase) {
        RoadmapLessonPhase.PAST -> lineCompletedColor
        RoadmapLessonPhase.ACTIVE -> lineCompletedColor.copy(alpha = 0.55f)
        else -> linePendingColor
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Вертикальная линия маршрута + узел урока
            Box(
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .weight(1f)
                            .background(if (isFirst) Color.Transparent else topLineColor)
                    )
                    Spacer(modifier = Modifier.height(26.dp))
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .weight(1f)
                            .background(if (isLast) Color.Transparent else bottomLineColor)
                    )
                }

                when (phase) {
                    RoadmapLessonPhase.ACTIVE -> {
                        val pulseTransition = rememberInfiniteTransition(label = "roadmapPulse")
                        val pulseScale by pulseTransition.animateFloat(
                            initialValue = 1.0f,
                            targetValue = 1.42f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 1100),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "roadmapPulseScale"
                        )
                        val pulseAlpha by pulseTransition.animateFloat(
                            initialValue = 0.42f,
                            targetValue = 0.08f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 1100),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "roadmapPulseAlpha"
                        )
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha))
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${lesson.lessonNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }

                    RoadmapLessonPhase.PAST -> {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Пройден",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    RoadmapLessonPhase.CANCELED -> {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Отменён",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    RoadmapLessonPhase.UPCOMING -> {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.size(24.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${lesson.lessonNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Карточка урока на дорожной карте
            val activeRoadmapGradient = if (phase == RoadmapLessonPhase.ACTIVE) {
                Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
                        MaterialTheme.colorScheme.surfaceContainerLow
                    )
                )
            } else null
            val containerColor = when {
                phase == RoadmapLessonPhase.ACTIVE -> MaterialTheme.colorScheme.surfaceContainerLow
                phase == RoadmapLessonPhase.CANCELED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                isReplaced -> replaceOrangeContainer.copy(alpha = if (isDark) 0.55f else 0.72f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            }
            val borderStroke = when {
                phase == RoadmapLessonPhase.ACTIVE -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                isReplaced -> BorderStroke(1.dp, replaceOrange.copy(alpha = 0.65f))
                else -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f))
            }

            Card(
                modifier = Modifier
                    .weight(1f)
                    .alpha(if (phase == RoadmapLessonPhase.PAST) 0.78f else 1f)
                    .cardBackdropBlur(cardShape)
                    .searchHighlight(isHighlighted, cornerRadius = cardRadius)
                    .clip(cardShape)
                    .clickable(onClick = onClick),
                shape = cardShape,
                border = borderStroke,
                colors = CardDefaults.cardColors(containerColor = containerColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (activeRoadmapGradient != null) Modifier.background(activeRoadmapGradient) else Modifier)
                        .padding(horizontal = cardPadH, vertical = cardPadV),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Верхняя строка: время, кабинет, бейджи, оценки
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            val timeText = buildString {
                                if (lesson.startTime.isNotBlank()) append(lesson.startTime.take(5))
                                if (lesson.endTime.isNotBlank()) {
                                    if (isNotEmpty()) append("–")
                                    append(lesson.endTime.take(5))
                                }
                            }
                            if (timeText.isNotBlank()) {
                                Text(
                                    text = timeText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = if (phase == RoadmapLessonPhase.ACTIVE) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            val roomShort = if (showRoom) formatRoadmapRoomShort(lesson.room) else ""
                            if (roomShort.isNotBlank()) {
                                Surface(
                                    shape = PillShape,
                                    color = if (phase == RoadmapLessonPhase.ACTIVE) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    },
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.LESSONS,
                                        shape = PillShape,
                                        blurRadius = 7.dp
                                    )
                                ) {
                                    Text(
                                        text = roomShort,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (phase == RoadmapLessonPhase.ACTIVE) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (isReplaced) {
                                Surface(
                                    shape = PillShape,
                                    color = replaceOrange.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = "Замена!",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = replaceOrange,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            } else if (lesson.isCanceled) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = "Отменён",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (isControlWork) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.tertiaryContainer
                                ) {
                                    Text(
                                        text = "К/Р",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        // Посещаемость и оценки
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            LessonAttendanceBadge(status = lesson.attendanceStatus, compact = true)
                            if (lesson.marks.isNotEmpty()) {
                                lesson.marks.forEach { m ->
                                    val isPt = m.isPoint || m.rawValue.endsWith(".") || m.rawValue == "."
                                    val baseText = when {
                                        m.rawValue.isNotBlank() -> m.rawValue
                                        isPt -> if (m.value > 0) "${m.value}." else "•"
                                        else -> "${m.value}"
                                    }
                                    val weightSup = if (m.weight > 1.0) formatWeightSuperscript(m.weight) else ""
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isPt) ScoreOrangeContainer else MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.privacyCategoryBlur(
                                            category = PrivacyMaskCategory.MARKS,
                                            shape = RoundedCornerShape(8.dp),
                                            blurRadius = 8.dp
                                        )
                                    ) {
                                        Text(
                                            text = "$baseText$weightSup",
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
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
                                    val weightSup = if (lesson.markWeight > 1.0) formatWeightSuperscript(lesson.markWeight) else ""
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isPt) ScoreOrangeContainer else MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.privacyCategoryBlur(
                                            category = PrivacyMaskCategory.MARKS,
                                            shape = RoundedCornerShape(8.dp),
                                            blurRadius = 8.dp
                                        )
                                    ) {
                                        Text(
                                            text = "$baseText$weightSup",
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Название предмета + M3 Expressive иконка
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SubjectExpressiveIconBadge(
                            subjectName = lesson.subject,
                            state = subjectCustomization,
                            size = 28.dp
                        )
                        Text(
                            text = displaySubject,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .privacyCategoryBlur(
                                    category = PrivacyMaskCategory.LESSONS,
                                    shape = RoundedCornerShape(6.dp),
                                    blurRadius = 9.dp
                                )
                        )
                    }

                    // Учитель / заметка / ДЗ индикатор
                    val hasHw = !lesson.homework.isNullOrBlank()
                    if (displayTeacher != null || hasNote || hasHw) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (displayTeacher != null) {
                                Text(
                                    text = displayTeacher,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .privacyCategoryBlur(
                                            category = PrivacyMaskCategory.LESSONS,
                                            shape = RoundedCornerShape(5.dp),
                                            blurRadius = 8.dp
                                        )
                                )
                            }
                            if (hasHw) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                ) {
                                    Text(
                                        text = "ДЗ",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (hasNote) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.StickyNote2,
                                    contentDescription = "Есть заметка",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    // Живой прогресс активного урока
                    if (phase == RoadmapLessonPhase.ACTIVE) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Идёт сейчас",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "осталось $activeRemainingMin мин",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { activeProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(PillShape),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        )
                    }
                }
            }
        }

        // Пилюля перемены между уроками
        if (nextLesson != null) {
            val nextStart = remember(nextLesson.startTime) { parseRoadmapHm(nextLesson.startTime) }
            val breakMinutes = if (endTime != null && nextStart != null) {
                ((nextStart.toSecondOfDay() - endTime.toSecondOfDay()) / 60).coerceAtLeast(0)
            } else 0
            if (breakMinutes > 0) {
                val isBreakNow = isToday && endSec != null && nextStart != null &&
                    nowSec >= endSec && nowSec < nextStart.toSecondOfDay()
                val breakRemMin = if (isBreakNow && nextStart != null) {
                    ((nextStart.toSecondOfDay() - nowSec + 59) / 60).coerceAtLeast(1)
                } else breakMinutes
                val nextReplaced = showReplacement &&
                    ScheduleChangeDetector.shouldShowReplacementBadgeInUi(nextLesson, advSettings)
                val nextRoomShort = if (showRoom) formatRoadmapRoomShort(nextLesson.room) else ""
                val nextTargetLabel = when {
                    nextRoomShort.isNotBlank() -> "далее $nextRoomShort"
                    nextLesson.subject.isNotBlank() -> "далее ${SubjectCustomizationStore.formatDisplayName(nextLesson.subject, subjectCustomization)}"
                    else -> ""
                }
                val breakLabel = if (isBreakNow) {
                    "Перемена · ещё $breakRemMin мин"
                } else {
                    "Перемена $breakMinutes мин"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.5.dp)
                                .fillMaxHeight()
                                .background(
                                    if (isBreakNow || phase == RoadmapLessonPhase.PAST) {
                                        lineCompletedColor.copy(alpha = 0.65f)
                                    } else {
                                        linePendingColor
                                    }
                                )
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = PillShape,
                        color = when {
                            nextReplaced -> replaceOrangeContainer
                            isBreakNow -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
                        },
                        border = when {
                            nextReplaced -> BorderStroke(1.dp, replaceOrange.copy(alpha = 0.7f))
                            isBreakNow -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                            else -> null
                        },
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.DirectionsWalk,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = when {
                                    nextReplaced -> replaceOrange
                                    isBreakNow -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Text(
                                text = breakLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = if (isBreakNow) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    nextReplaced -> replaceOrange
                                    isBreakNow -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (nextTargetLabel.isNotBlank()) {
                                Text(
                                    text = "· $nextTargetLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        nextReplaced -> replaceOrange
                                        isBreakNow -> MaterialTheme.colorScheme.onPrimaryContainer
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.LESSONS,
                                        shape = RoundedCornerShape(4.dp),
                                        blurRadius = 7.dp
                                    )
                                )
                            }
                            if (nextReplaced) {
                                Surface(
                                    shape = PillShape,
                                    color = replaceOrange.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = "Замена!",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = replaceOrange,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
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
