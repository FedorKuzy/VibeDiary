package ru.mesh.expressive.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PendingActions
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.local.CdzAnswersBankStore
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.model.HomeworkAttachmentItem
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.data.model.LessonMaterialItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.repository.CdzHistoryStore
import ru.mesh.expressive.feature.cdz.CdzAccuracyErrorInjector
import ru.mesh.expressive.feature.cdz.CdzHistoryArchiveSheet
import ru.mesh.expressive.feature.cdz.CdzMagicAutoSession
import ru.mesh.expressive.feature.cdz.CdzMagicAutoSettings
import ru.mesh.expressive.feature.cdz.CdzMagicSettingsPanel
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.service.CdzSolvedStatsStore
import ru.mesh.expressive.ui.components.CdzAnswersBankSheet
import ru.mesh.expressive.ui.components.CdzBgCollageJsonDialog
import ru.mesh.expressive.ui.components.CdzSolvedStatsBottomSheet
import ru.mesh.expressive.ui.components.EveningStudyPlannerSheet
import ru.mesh.expressive.ui.components.ExpressiveEmptyState
import ru.mesh.expressive.ui.components.ExpressiveHomeworkSegmentCard
import ru.mesh.expressive.ui.components.ExpressivePullToRefreshBox
import ru.mesh.expressive.ui.components.FlashcardsSheet
import ru.mesh.expressive.ui.components.HiddenSubjectsBannerPill
import ru.mesh.expressive.ui.components.HomeworkTtsSheet
import ru.mesh.expressive.ui.components.M3ConnectedButtonGroup
import ru.mesh.expressive.ui.components.SubjectCustomizationSheet
import ru.mesh.expressive.ui.components.SubjectExpressiveIconBadge
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.components.computeNextSchoolDayInfo
import ru.mesh.expressive.ui.components.matchesNextSchoolDay
import ru.mesh.expressive.ui.components.matchesToday
import ru.mesh.expressive.ui.components.searchHighlight
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.MeshExpressiveTheme
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.ScoreBlue
import ru.mesh.expressive.ui.theme.ScoreGreen
import ru.mesh.expressive.ui.theme.ScoreOrange
import ru.mesh.expressive.ui.theme.expressiveSheetSegmentShape
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.ui.viewmodel.filterNextDaysPendingHomeworks
import ru.mesh.expressive.util.CdzSourceKind
import ru.mesh.expressive.util.DateUtils
import ru.mesh.expressive.util.FocusTimerManager
import ru.mesh.expressive.util.LinkUtils
import ru.mesh.expressive.util.classifyHomeworkCdz
import ru.mesh.expressive.util.extractUrlsFromText
import ru.mesh.expressive.util.isMeshNativeCdzUrl
import java.net.URI
import java.util.Locale

private fun HomeworkItem.resolvedIsoDate(): String =
    rawTargetDate.ifBlank { rawDueDate }.substringBefore("T").trim()

@Composable
private fun homeworkSubjectAccentColor(subject: String): Color {
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        ScoreBlue,
        ScoreGreen,
        MaterialTheme.colorScheme.tertiary,
        ScoreOrange,
        MaterialTheme.colorScheme.secondary
    )
    val hash = subject.trim().lowercase(Locale.ROOT).hashCode()
    val idx = ((hash % palette.size) + palette.size) % palette.size
    return palette[idx]
}

private fun HomeworkItem.isPendingCdz(): Boolean =
    !isDone && classifyHomeworkCdz(this) == CdzSourceKind.MESH_CDZ

private fun HomeworkItem.extractMeshCdzUrlForBackground(): String? {
    if (!isPendingCdz()) return null
    val fromPendingMat = testMaterials.firstOrNull { !it.isDone && isMeshNativeCdzUrl(it.url) }?.url?.trim()
    if (!fromPendingMat.isNullOrBlank()) return fromPendingMat
    val fromAnyMat = testMaterials.firstOrNull { isMeshNativeCdzUrl(it.url) }?.url?.trim()
    if (!fromAnyMat.isNullOrBlank()) return fromAnyMat
    val direct = digitalTestUrl?.trim()
    if (!direct.isNullOrBlank() && isMeshNativeCdzUrl(direct)) return direct
    return extractUrlsFromText(description).firstOrNull { isMeshNativeCdzUrl(it) }
}

private data class BatchCdzDateGroup(
    val dateIso: String,
    val label: String,
    val items: List<HomeworkItem>
)

private data class FlashcardsLaunchTarget(
    val subject: String = "",
    val topic: String = "",
    val openCreateByDefault: Boolean = false
)

private sealed interface HomeworkListEntry {
    val key: String

    data class Header(
        override val key: String,
        val title: String,
        val count: Int,
        val dateIso: String? = null,
        val pendingCdzItems: List<HomeworkItem> = emptyList()
    ) : HomeworkListEntry

    data class Item(
        override val key: String,
        val homework: HomeworkItem,
        val indexInGroup: Int,
        val groupSize: Int,
        val showDateBadge: Boolean
    ) : HomeworkListEntry
}

@Composable
fun HomeworkScreen(viewModel: MeshMainViewModel) {
    val homeworkList by viewModel.homeworkList.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val hideCompletedHomework by viewModel.hideCompletedHomework.collectAsState()
    val pendingHomeworkScrollId by viewModel.pendingHomeworkScrollId.collectAsState()
    val isAntiStressMode by viewModel.isAntiStressMode.collectAsState()
    val studentProfile by viewModel.studentProfile.collectAsState()
    val subjectSummaries by viewModel.subjectSummaries.collectAsState()
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val homeworkTabsOrder by viewModel.homeworkTabsOrder.collectAsState()
    val homeworkDefaultTab by viewModel.homeworkDefaultTab.collectAsState()
    val cdzHistoryScopeKey = remember(studentProfile.personId, viewModel.sessionManager.personId) {
        studentProfile.personId.takeIf { it > 0L }?.toString()
            ?: viewModel.sessionManager.personId.toString()
    }

    HomeworkContent(
        homeworkList = homeworkList,
        subjectSummaries = subjectSummaries,
        weekSchedule = weekSchedule,
        isRefreshing = isRefreshing,
        hideCompletedHomework = hideCompletedHomework,
        isAntiStressMode = isAntiStressMode,
        cdzHistoryScopeKey = cdzHistoryScopeKey,
        sessionManager = viewModel.sessionManager,
        pendingHomeworkScrollId = pendingHomeworkScrollId,
        onClearPendingScroll = { viewModel.clearPendingHomeworkScrollId() },
        onRefresh = { viewModel.refreshData() },
        onToggleHomework = { viewModel.toggleHomework(it) },
        onOpenHomeworkDetails = { viewModel.openHomeworkDetails(it) },
        onOpenBatchCdzForDate = { dateIso, items -> viewModel.openBatchCdzForDate(dateIso, items) },
        onOpenBatchCdzForNext7Days = { viewModel.openBatchCdzForNextDays(7) },
        onAdvanceBatchCdz = {
            if (!viewModel.openNextBatchDateCdz()) {
                CdzMagicAutoSession.disarm()
                viewModel.closeCdzSolve()
            }
        },
        onToggleAntiStressMode = { viewModel.toggleAntiStressMode(it) },
        onOpenTestExecution = { url, title -> viewModel.openTestExecution(url, title) },
        onOpenCdzResult = { resultUrl, title -> viewModel.openCdzResult(resultUrl, title) },
        filters = homeworkTabsOrder,
        initialFilter = homeworkDefaultTab
    )
}

@Suppress("UNUSED_PARAMETER")
@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)
@Composable
fun HomeworkContent(
    homeworkList: List<HomeworkItem>,
    subjectSummaries: List<SubjectSummary> = emptyList(),
    weekSchedule: Map<String, List<LessonScheduleItem>> = emptyMap(),
    isRefreshing: Boolean,
    hideCompletedHomework: Boolean,
    isAntiStressMode: Boolean = false,
    cdzHistoryScopeKey: String = "default",
    sessionManager: SessionManager? = null,
    pendingHomeworkScrollId: String? = null,
    onClearPendingScroll: () -> Unit = {},
    onRefresh: () -> Unit,
    onToggleHomework: (String) -> Unit,
    onOpenHomeworkDetails: (HomeworkItem) -> Unit,
    onOpenBatchCdzForDate: (dateIso: String, items: List<HomeworkItem>) -> Int = { _, _ -> 0 },
    onOpenBatchCdzForNext7Days: () -> Int = { 0 },
    onAdvanceBatchCdz: () -> Unit = {},
    onToggleAntiStressMode: (Boolean) -> Unit = {},
    onOpenTestExecution: (url: String, title: String) -> Unit = { _, _ -> },
    onOpenCdzResult: (resultUrl: String, title: String) -> Unit = { _, _ -> },
    filters: List<String> = listOf("На сегодня", "На завтра", "Все", "Прошлые", "Активные", "с ЦДЗ"),
    initialFilter: String = "На завтра"
) {
    var filter by remember(initialFilter) { mutableStateOf(initialFilter) }
    val nextSchoolDayInfo = remember { computeNextSchoolDayInfo() }
    val todayIso = remember {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date())
    }
    val context = LocalContext.current
    var copiedTomorrow by remember { mutableStateOf(false) }
    var showBatchCdzDialog by remember { mutableStateOf(false) }
    var bgCollageJsonItems by remember { mutableStateOf<List<CdzBackgroundSolveService.BgCdzWorkItem>?>(null) }
    var showDirectCdzDialog by remember { mutableStateOf(false) }
    var showCdzArchiveSheet by remember { mutableStateOf(false) }
    var showCdzStatsSheet by remember { mutableStateOf(false) }
    var showCdzBankSheet by remember { mutableStateOf(false) }
    var showFilesVaultSheet by remember { mutableStateOf(false) }
    var showStudyTrackerSheet by remember { mutableStateOf(false) }
    var showTtsSheet by remember { mutableStateOf(false) }
    var showFormulasSheet by remember { mutableStateOf(false) }
    var flashcardsLaunchTarget by remember { mutableStateOf<FlashcardsLaunchTarget?>(null) }
    var magicSettings by remember { mutableStateOf(CdzAccuracyErrorInjector.load(context)) }
    val studyNotesMap by ru.mesh.expressive.util.StudyNotesStore.state.collectAsState()
    val cdzSolvedRecords by CdzSolvedStatsStore.recordsFlow.collectAsState()
    val cdzBankEntries by CdzAnswersBankStore.entries.collectAsState()
    val subjectCustomization by SubjectCustomizationStore.state.collectAsState()
    var showSubjectsSheet by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        ru.mesh.expressive.util.StudyNotesStore.ensureLoaded(context)
        CdzSolvedStatsStore.loadAll(context)
        CdzAnswersBankStore.ensureLoaded(context)
        SubjectCustomizationStore.ensureLoaded(context)
    }
    val visibleHomeworkList = remember(homeworkList, subjectCustomization) {
        homeworkList.filterNot { SubjectCustomizationStore.isHidden(it.subject, subjectCustomization) }
    }
    var editingNoteHomework by remember { mutableStateOf<HomeworkItem?>(null) }
    var homeworkNoteDraft by remember { mutableStateOf("") }

    val launchBatchCdz: (String, List<HomeworkItem>) -> Unit = { dateIso, items ->
        val pending = items.filter { !it.isDone }
        CdzMagicAutoSession.disarm()
        val queued = onOpenBatchCdzForDate(dateIso, pending)
        val dateLabel = if (dateIso.isNotBlank() && dateIso != "no_date") {
            DateUtils.formatRelativeDate(dateIso)
        } else {
            "выбранную дату"
        }
        if (queued > 0) {
            Toast.makeText(context, "В очереди ЦДЗ на $dateLabel: $queued", Toast.LENGTH_SHORT).show()
        } else if (queued < 0) {
            Toast.makeText(context, "Подгружаем ссылки ЦДЗ на $dateLabel...", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "На $dateLabel нет ЦДЗ со ссылками для запуска", Toast.LENGTH_SHORT).show()
        }
    }

    val launchBatchCdzNext7Days: () -> Unit = {
        CdzMagicAutoSession.disarm()
        val queued = onOpenBatchCdzForNext7Days()
        if (queued > 0) {
            Toast.makeText(context, "В очереди ЦДЗ на ближайшие 7 дней: $queued", Toast.LENGTH_SHORT).show()
        } else if (queued < 0) {
            Toast.makeText(context, "Подгружаем ЦДЗ на ближайшие 7 дней...", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "На ближайшие 7 дней нет ЦДЗ для запуска", Toast.LENGTH_SHORT).show()
        }
    }

    val buildBgWorkItems: (List<HomeworkItem>) -> List<CdzBackgroundSolveService.BgCdzWorkItem> = { sourceItems ->
        sourceItems
            .filter { it.isPendingCdz() }
            .mapNotNull { hw ->
                val url = hw.extractMeshCdzUrlForBackground() ?: return@mapNotNull null
                val pendingMat = hw.testMaterials.firstOrNull { !it.isDone && isMeshNativeCdzUrl(it.url) }
                    ?: hw.testMaterials.firstOrNull { isMeshNativeCdzUrl(it.url) }
                    ?: hw.testMaterials.firstOrNull { !it.isDone }
                    ?: hw.testMaterials.firstOrNull()
                val title = buildString {
                    append(hw.subject.ifBlank { "ЦДЗ" })
                    val matTitle = pendingMat?.title
                    if (!matTitle.isNullOrBlank()) {
                        append(" — ")
                        append(matTitle)
                    }
                }
                val resolvedEntryId = pendingMat?.homeworkEntryId
                    ?: hw.homeworkEntryId
                    ?: hw.homeworkEntryStudentId
                    ?: hw.id.toLongOrNull()
                val resolvedMaterialUuid = pendingMat?.materialUuid
                    ?: hw.materialRefs?.firstOrNull()?.uuid
                CdzBackgroundSolveService.BgCdzWorkItem(
                    title = title,
                    url = url,
                    isGiftQuest = false,
                    subject = hw.subject.trim(),
                    materialUuid = resolvedMaterialUuid,
                    homeworkEntryId = resolvedEntryId,
                )
            }
            .distinctBy { it.url }
    }

    val openBgCollageJsonForItems: (List<HomeworkItem>) -> Unit = { sourceItems ->
        val bgItems = buildBgWorkItems(sourceItems)
        if (bgItems.isNotEmpty()) {
            bgCollageJsonItems = bgItems
        } else {
            Toast.makeText(
                context,
                "Нет невыполненных ЦДЗ МЭШ с готовыми ссылками для фона",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    LaunchedEffect(copiedTomorrow) {
        if (copiedTomorrow) {
            delay(1800)
            copiedTomorrow = false
        }
    }

    val tomorrowHomeworkList = remember(visibleHomeworkList, nextSchoolDayInfo) {
        visibleHomeworkList.filter { it.matchesNextSchoolDay(nextSchoolDayInfo) }
    }
    val cdzPendingCount = remember(visibleHomeworkList) {
        visibleHomeworkList.count { it.isPendingCdz() }
    }
    val next7DaysCdzCount = remember(visibleHomeworkList, todayIso) {
        filterNextDaysPendingHomeworks(visibleHomeworkList, todayIso, daysAhead = 7).count { it.isPendingCdz() }
    }

    val cdzDateGroups = remember(visibleHomeworkList, todayIso) {
        val pendingCdz = visibleHomeworkList.filter { it.isPendingCdz() }
        if (pendingCdz.isEmpty()) {
            emptyList()
        } else {
            val isoRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
            val grouped = pendingCdz.groupBy { hw -> hw.resolvedIsoDate().ifBlank { "no_date" } }
            val (pastEntries, upcomingOrOther) = grouped.entries.partition { (key, _) ->
                isoRegex.matches(key) && key < todayIso
            }
            val sortedUpcoming = upcomingOrOther.sortedBy { (key, _) ->
                if (isoRegex.matches(key)) key else "9999-99-99"
            }
            val sortedPast = pastEntries.sortedByDescending { it.key }
            (sortedUpcoming + sortedPast).map { (key, rawItems) ->
                val label = when {
                    isoRegex.matches(key) -> DateUtils.formatRelativeDate(key)
                    key == "no_date" -> "Без срока"
                    else -> key
                }
                BatchCdzDateGroup(
                    dateIso = key,
                    label = label,
                    items = rawItems.sortedBy { it.subject }
                )
            }
        }
    }

    val activeFilterDateIso = when (filter) {
        "На сегодня" -> todayIso
        "На завтра" -> nextSchoolDayInfo.targetIso
        else -> null
    }
    val activeFilterCdzGroup = remember(cdzDateGroups, activeFilterDateIso) {
        activeFilterDateIso?.let { iso -> cdzDateGroups.firstOrNull { it.dateIso == iso } }
    }

    val filteredList = remember(visibleHomeworkList, filter, nextSchoolDayInfo, hideCompletedHomework, todayIso) {
        val baseList = if (hideCompletedHomework) visibleHomeworkList.filter { !it.isDone } else visibleHomeworkList
        when (filter) {
            "На сегодня" -> baseList.filter { it.matchesToday() }
            "На завтра" -> baseList.filter { it.matchesNextSchoolDay(nextSchoolDayInfo) }
            "Прошлые" -> baseList.filter { hw ->
                val iso = hw.resolvedIsoDate()
                iso.isNotBlank() && iso < todayIso
            }
            "Активные" -> baseList.filter { !it.isDone }
            "с ЦДЗ" -> baseList.filter { classifyHomeworkCdz(it) == CdzSourceKind.MESH_CDZ }
            else -> baseList
        }
    }

    val entries = remember(filteredList, filter, todayIso, nextSchoolDayInfo) {
        if (filteredList.isEmpty()) {
            emptyList()
        } else if (filter == "На завтра" || filter == "На сегодня") {
            val active = filteredList.filter { !it.isDone }
            val done = filteredList.filter { it.isDone }
            val currentDateIso = if (filter == "На сегодня") todayIso else nextSchoolDayInfo.targetIso
            val activePendingCdz = active.filter { it.isPendingCdz() }
            buildList {
                if (active.isNotEmpty()) {
                    if (done.isNotEmpty() || activePendingCdz.isNotEmpty()) {
                        add(
                            HomeworkListEntry.Header(
                                key = "hdr_tomorrow_active",
                                title = "К выполнению",
                                count = active.size,
                                dateIso = currentDateIso,
                                pendingCdzItems = activePendingCdz
                            )
                        )
                    }
                    active.forEachIndexed { idx, hw ->
                        add(
                            HomeworkListEntry.Item(
                                key = "hw_a_${idx}_${hw.id.ifBlank { "empty" }}",
                                homework = hw,
                                indexInGroup = idx,
                                groupSize = active.size,
                                showDateBadge = false
                            )
                        )
                    }
                }
                if (done.isNotEmpty()) {
                    add(HomeworkListEntry.Header("hdr_tomorrow_done", "Выполнено", done.size))
                    done.forEachIndexed { idx, hw ->
                        add(
                            HomeworkListEntry.Item(
                                key = "hw_d_${idx}_${hw.id.ifBlank { "empty" }}",
                                homework = hw,
                                indexInGroup = idx,
                                groupSize = done.size,
                                showDateBadge = false
                            )
                        )
                    }
                }
            }
        } else {
            val grouped = filteredList.groupBy { hw ->
                val iso = hw.resolvedIsoDate()
                if (iso.isNotBlank()) {
                    iso
                } else {
                    hw.targetDate.ifBlank { hw.dueDate }.ifBlank { "no_date" }
                }
            }
            val isoRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
            val orderedGroups = if (filter == "Прошлые") {
                grouped.entries.sortedByDescending { it.key }
            } else {
                val (pastEntries, upcomingOrOther) = grouped.entries.partition { (key, _) ->
                    isoRegex.matches(key) && key < todayIso
                }
                val sortedUpcoming = upcomingOrOther.sortedBy { (key, _) ->
                    if (isoRegex.matches(key)) key else "9999-99-99"
                }
                val sortedPast = pastEntries.sortedByDescending { it.key }
                sortedUpcoming + sortedPast
            }
            buildList {
                orderedGroups.forEachIndexed { gIdx, (groupKey, rawItems) ->
                    val groupItems = rawItems.sortedWith(
                        compareBy<HomeworkItem> { it.isDone }.thenBy { it.subject }
                    )
                    val first = groupItems.first()
                    val iso = first.resolvedIsoDate()
                    val headerTitle = when {
                        iso.isNotBlank() -> DateUtils.formatRelativeDate(iso)
                        groupKey == "no_date" -> "Без срока"
                        else -> groupKey
                    }
                    val groupPendingCdz = groupItems.filter { it.isPendingCdz() }
                    add(
                        HomeworkListEntry.Header(
                            key = "hdr_${gIdx}_$groupKey",
                            title = headerTitle,
                            count = groupItems.size,
                            dateIso = iso.ifBlank { groupKey },
                            pendingCdzItems = groupPendingCdz
                        )
                    )
                    groupItems.forEachIndexed { idx, hw ->
                        add(
                            HomeworkListEntry.Item(
                                key = "hw_g_${gIdx}_${idx}_${hw.id.ifBlank { "empty" }}",
                                homework = hw,
                                indexInGroup = idx,
                                groupSize = groupItems.size,
                                showDateBadge = iso.isBlank()
                            )
                        )
                    }
                }
            }
        }
    }

    val listState = rememberLazyListState()
    var highlightedHomeworkId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pendingHomeworkScrollId, entries, filter, subjectCustomization.hiddenSubjects.size) {
        val targetId = pendingHomeworkScrollId ?: return@LaunchedEffect
        val entryIdx = entries.indexOfFirst { it is HomeworkListEntry.Item && it.homework.id == targetId }
        if (entryIdx >= 0) {
            highlightedHomeworkId = targetId
            val headerOffset = if (subjectCustomization.hiddenSubjects.isNotEmpty()) 3 else 2
            listState.animateScrollToItem(headerOffset + entryIdx)
            onClearPendingScroll()
        } else if (filter != "Все") {
            filter = "Все"
        } else {
            onClearPendingScroll()
        }
    }

    LaunchedEffect(highlightedHomeworkId) {
        if (highlightedHomeworkId != null) {
            delay(1600)
            highlightedHomeworkId = null
        }
    }

    val pendingVisualDone = remember { mutableStateMapOf<String, Boolean>() }
    val toggleScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var showEveningPlanner by remember { mutableStateOf(false) }
    var pendingFocusRequest by remember { mutableStateOf<Triple<String, String, Int>?>(null) }

    val focusNotifPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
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
        } else if (granted) {
            FocusTimerManager.refreshNotificationIfActive(context)
        }
    }

    val startFocusWithPermission: (String, String, Int) -> Unit = { subj, desc, mins ->
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
            ru.mesh.expressive.util.MarksNotificationManager.hasNotificationPermission(context)
        ) {
            FocusTimerManager.start(context, subj, desc, mins)
            Toast.makeText(context, "Фокус запущен на $mins мин", Toast.LENGTH_SHORT).show()
        } else {
            pendingFocusRequest = Triple(subj, desc, mins)
            focusNotifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(top = 14.dp, bottom = 104.dp + navBarBottom)
        ) {
            // 1. Compact Overview Card
            item(key = "homework_hero") {
                val totalCount = visibleHomeworkList.size
                val uncompletedCount = remember(visibleHomeworkList) { visibleHomeworkList.count { !it.isDone } }
                val statusSummary = when {
                    uncompletedCount == 0 && totalCount > 0 -> "Все задания выполнены"
                    totalCount == 0 -> "Нет активных заданий"
                    else -> "Осталось сдать: $uncompletedCount из $totalCount"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = statusSummary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { showStudyTrackerSheet = true },
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Box(
                                modifier = Modifier.size(36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = "Трекер учёбы и D-Day",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Surface(
                            onClick = { showFilesVaultSheet = true },
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Box(
                                modifier = Modifier.size(36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = "Сейф файлов",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Box {
                            Surface(
                                onClick = { showCdzBankSheet = true },
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Box(
                                    modifier = Modifier.size(36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MenuBook,
                                        contentDescription = "Банк ответов ЦДЗ",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (cdzBankEntries.isNotEmpty()) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 3.dp, y = (-3).dp)
                                ) {
                                    Text(
                                        text = if (cdzBankEntries.size > 99) "99+" else cdzBankEntries.size.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondary,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Box {
                            Surface(
                                onClick = { showCdzStatsSheet = true },
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Box(
                                    modifier = Modifier.size(36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = "История ЦДЗ",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (cdzSolvedRecords.isNotEmpty()) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 3.dp, y = (-3).dp)
                                ) {
                                    Text(
                                        text = if (cdzSolvedRecords.size > 99) "99+" else cdzSolvedRecords.size.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        if (tomorrowHomeworkList.isNotEmpty()) {
                            Surface(
                                onClick = {
                                    val dateLabel = nextSchoolDayInfo.targetReadable.ifBlank { "завтра" }
                                    val formatted = ru.mesh.expressive.util.StudentToolsHelper.formatHomeworkShareText(
                                        dateLabel = dateLabel,
                                        items = tomorrowHomeworkList,
                                        includeCompleted = true
                                    )
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("ДЗ на $dateLabel", formatted))
                                    copiedTomorrow = true
                                    Toast.makeText(context, "ДЗ на $dateLabel скопировано", Toast.LENGTH_SHORT).show()
                                },
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Box(
                                    modifier = Modifier.size(36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (copiedTomorrow) Icons.Rounded.CheckCircleOutline else Icons.Rounded.ContentCopy,
                                        contentDescription = "Скопировать ДЗ на завтра",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 1.5. Прогресс закрытия ДЗ недели с волной M3 Expressive (v5.7.0)
            val weekHwTotal = visibleHomeworkList.size
            val weekHwDone = visibleHomeworkList.count { it.isDone }
            if (weekHwTotal > 0) {
                item(key = "homework_week_wave_progress") {
                    val ratio = (weekHwDone.toFloat() / weekHwTotal.toFloat()).coerceIn(0f, 1f)
                    val pct = (ratio * 100f).toInt()
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (pct >= 100) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (pct >= 100) "Все ДЗ закрыты!" else "Прогресс ДЗ: $weekHwDone из $weekHwTotal",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            ru.mesh.expressive.ui.components.ExpressiveWavyProgressBar(
                                progress = ratio,
                                animate = pct in 1..99
                            )
                        }
                    }
                }
            }

            // 2. M3 Connected Button Group Filters
            item(key = "homework_filters") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    M3ConnectedButtonGroup(
                        items = filters,
                        selectedItem = filter,
                        onItemSelected = { filter = it },
                        label = { it },
                        icon = { f ->
                            when (f) {
                                "На завтра", "На сегодня" -> Icons.Rounded.Today
                                "Все" -> Icons.Rounded.Checklist
                                "Прошлые" -> Icons.Rounded.History
                                "Активные" -> Icons.Rounded.PendingActions
                                else -> Icons.AutoMirrored.Rounded.FactCheck
                            }
                        },
                        showCheckmark = true,
                        scrollable = true
                    )
                }
            }

            if (subjectCustomization.hiddenSubjects.isNotEmpty()) {
                item(key = "homework_hidden_subjects_pill") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        HiddenSubjectsBannerPill(
                            hiddenCount = subjectCustomization.hiddenSubjects.size,
                            onClick = { showSubjectsSheet = true }
                        )
                    }
                }
            }

            // 3. Empty State or Segmented Date-Grouped Lists
            if (entries.isEmpty()) {
                item(key = "homework_empty") {
                    val emptySubtitle = when (filter) {
                        "На завтра" -> "На ближайший учебный день заданий не найдено"
                        "На сегодня" -> "На сегодня заданий не найдено"
                        "Прошлые" -> "Заданий за прошлые дни не найдено"
                        "Активные" -> "Все домашние задания выполнены"
                        "с ЦДЗ" -> "Заданий с ЦДЗ не найдено"
                        else -> "Домашние задания отсутствуют"
                    }
                    ExpressiveEmptyState(
                        title = "Здесь ничего нет",
                        subtitle = emptySubtitle,
                        icon = if (filter == "Активные") Icons.Rounded.CheckCircleOutline else Icons.Rounded.Inbox
                    )
                }
            } else {
                items(
                    items = entries,
                    key = { it.key },
                    contentType = { entry ->
                        when (entry) {
                            is HomeworkListEntry.Header -> "hw_header"
                            is HomeworkListEntry.Item -> "hw_item"
                        }
                    }
                ) { entry ->
                    when (entry) {
                        is HomeworkListEntry.Header -> {
                            val isOutdatedGroup = entry.dateIso != null &&
                                entry.dateIso.length >= 10 &&
                                entry.dateIso.take(10) < todayIso &&
                                entry.dateIso.first().isDigit()
                            val headerAlpha by animateFloatAsState(
                                targetValue = if (isOutdatedGroup) 0.62f else 1f,
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "hwHeaderAlpha"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItemPlacement(
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                    .alpha(headerAlpha)
                                    .padding(top = 12.dp, bottom = 6.dp, start = 6.dp, end = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (isOutdatedGroup) {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                        ) {
                                            Text(
                                                text = "Прошло",
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (entry.dateIso != null && entry.pendingCdzItems.isNotEmpty()) {
                                        Surface(
                                            onClick = { launchBatchCdz(entry.dateIso, entry.pendingCdzItems) },
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.tertiaryContainer
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayArrow,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = "ЦДЗ (${entry.pendingCdzItems.size})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                            }
                                        }
                                    }
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)),
                                        modifier = Modifier.cardBackdropBlur(PillShape)
                                    ) {
                                        Text(
                                            text = "${entry.count}",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        is HomeworkListEntry.Item -> {
                            val shape = expressiveSheetSegmentShape(entry.indexInGroup, entry.groupSize)
                            val highlightRadius = if (entry.groupSize == 1 || entry.indexInGroup == 0 || entry.indexInGroup == entry.groupSize - 1) 20.dp else 6.dp
                            val bottomSpacer = if (entry.indexInGroup == entry.groupSize - 1) 4.dp else 0.dp
                            val hw = entry.homework
                            val visualHw = if (hw.id.isNotBlank()) {
                                pendingVisualDone[hw.id]?.let { hw.copy(isDone = it) } ?: hw
                            } else {
                                hw
                            }
                            val shouldDelayListMove = filter == "На завтра" || filter == "Активные" || hideCompletedHomework
                            val triggerHomeworkToggle: () -> Unit = {
                                if (!shouldDelayListMove || hw.id.isBlank()) {
                                    onToggleHomework(hw.id)
                                } else if (hw.id !in pendingVisualDone) {
                                    pendingVisualDone[hw.id] = !hw.isDone
                                    toggleScope.launch {
                                        delay(340L)
                                        pendingVisualDone.remove(hw.id)
                                        onToggleHomework(hw.id)
                                    }
                                }
                            }
                            val dismissState = rememberSwipeToDismissBoxState(
                                confirmValueChange = { target ->
                                    if (target == SwipeToDismissBoxValue.StartToEnd) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        triggerHomeworkToggle()
                                    }
                                    false
                                }
                            )
                            SwipeToDismissBox(
                                state = dismissState,
                                modifier = Modifier
                                    .animateItemPlacement(
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                    .padding(bottom = bottomSpacer),
                                enableDismissFromStartToEnd = true,
                                enableDismissFromEndToStart = false,
                                backgroundContent = {
                                    val isSwiping = dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd ||
                                        dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                                    val bgColor = when {
                                        !isSwiping -> androidx.compose.ui.graphics.Color.Transparent
                                        visualHw.isDone -> MaterialTheme.colorScheme.secondaryContainer
                                        else -> ScoreGreen.copy(alpha = 0.22f)
                                    }
                                    val fgColor = if (visualHw.isDone) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        ScoreGreen
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(shape)
                                            .background(bgColor)
                                            .padding(horizontal = 20.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (isSwiping) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (visualHw.isDone) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = fgColor
                                                )
                                                Text(
                                                    text = if (visualHw.isDone) "Вернуть в активные" else "Выполнено",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = fgColor
                                                )
                                            }
                                        }
                                    }
                                }
                            ) {
                                val hwIso = hw.resolvedIsoDate()
                                val isOutdated = hwIso.isNotBlank() && hwIso < todayIso
                                val subjectAccent = homeworkSubjectAccentColor(hw.subject)
                                val targetCardBg = when {
                                    isOutdated -> MaterialTheme.colorScheme.surfaceContainerLowest
                                    visualHw.isDone -> MaterialTheme.colorScheme.surfaceContainerLow
                                    else -> MaterialTheme.colorScheme.surfaceContainer
                                }
                                val cardBg by animateColorAsState(
                                    targetValue = targetCardBg,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "hwCardBg"
                                )
                                val itemAlpha by animateFloatAsState(
                                    targetValue = when {
                                        isOutdated && visualHw.isDone -> 0.42f
                                        isOutdated -> 0.56f
                                        visualHw.isDone -> 0.74f
                                        else -> 1f
                                    },
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "hwItemAlpha"
                                )
                                Surface(
                                    shape = shape,
                                    color = cardBg,
                                    border = BorderStroke(
                                        width = 0.75.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(
                                            alpha = if (isOutdated) 0.16f else 0.26f
                                        )
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(itemAlpha)
                                        .searchHighlight(highlightedHomeworkId == hw.id, cornerRadius = highlightRadius)
                                ) {
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(start = 3.dp, top = 16.dp)
                                                .width(3.5.dp)
                                                .height(26.dp)
                                                .clip(PillShape)
                                                .background(
                                                    subjectAccent.copy(
                                                        alpha = if (visualHw.isDone) 0.42f else 0.88f
                                                    )
                                                )
                                        )
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 4.dp, end = 2.dp, top = 2.dp, bottom = 4.dp)
                                                .animateContentSize(
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioLowBouncy,
                                                        stiffness = Spring.StiffnessMediumLow
                                                    )
                                                )
                                        ) {
                                            val displaySubject = remember(visualHw.subject, subjectCustomization) {
                                                SubjectCustomizationStore.formatDisplayName(visualHw.subject, subjectCustomization)
                                            }
                                            ExpressiveHomeworkSegmentCard(
                                                homework = visualHw.copy(subject = displaySubject),
                                                shape = RoundedCornerShape(0.dp),
                                                onClick = { onOpenHomeworkDetails(hw) },
                                                onToggle = triggerHomeworkToggle,
                                                maxDescriptionLines = 3,
                                                showDateBadge = entry.showDateBadge
                                            )
                                            val hwNoteKeyId = remember(hw.id, hw.subject, hw.rawTargetDate, hw.rawDueDate) {
                                                hw.id.ifBlank { "${hw.resolvedIsoDate()}_${hw.subject}_${hw.description.take(24)}" }
                                            }
                                            val hwNoteText = ru.mesh.expressive.util.StudyNotesStore.getNoteFromMap(
                                                studyNotesMap,
                                                ru.mesh.expressive.util.StudyNoteScope.HOMEWORK,
                                                hwNoteKeyId
                                            )
                                            if (hwNoteText.isNotBlank()) {
                                                Surface(
                                                    onClick = {
                                                        homeworkNoteDraft = hwNoteText
                                                        editingNoteHomework = hw
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(start = 52.dp, end = 16.dp, bottom = 8.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Rounded.StickyNote2,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Text(
                                                            text = hwNoteText,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 52.dp, end = 16.dp, bottom = 12.dp),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                SubjectExpressiveIconBadge(
                                                    subjectName = hw.subject,
                                                    state = subjectCustomization,
                                                    size = 24.dp
                                                )
                                                Surface(
                                                    onClick = {
                                                        flashcardsLaunchTarget = FlashcardsLaunchTarget(
                                                            subject = hw.subject,
                                                            topic = hw.description.take(120),
                                                            openCreateByDefault = true
                                                        )
                                                    },
                                                    shape = PillShape,
                                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(
                                                        alpha = if (visualHw.isDone) 0.55f else 0.85f
                                                    )
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Style,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Text(
                                                            text = "Карточки",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            maxLines = 1
                                                        )
                                                    }
                                                }
                                                Surface(
                                                    onClick = {
                                                        homeworkNoteDraft = hwNoteText
                                                        editingNoteHomework = hw
                                                    },
                                                    shape = PillShape,
                                                    color = if (hwNoteText.isNotBlank()) {
                                                        MaterialTheme.colorScheme.primaryContainer.copy(
                                                            alpha = if (visualHw.isDone) 0.6f else 0.92f
                                                        )
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceContainerHighest.copy(
                                                            alpha = if (visualHw.isDone) 0.55f else 0.85f
                                                        )
                                                    }
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = if (hwNoteText.isNotBlank()) Icons.AutoMirrored.Rounded.StickyNote2 else Icons.Rounded.EditNote,
                                                            contentDescription = null,
                                                            tint = if (hwNoteText.isNotBlank()) {
                                                                MaterialTheme.colorScheme.onPrimaryContainer
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            },
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Text(
                                                            text = "Заметка",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (hwNoteText.isNotBlank()) {
                                                                MaterialTheme.colorScheme.onPrimaryContainer
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            },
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
                    }
                }
            }

            // 4. Авторешение ЦДЗ на дату / промежуток (внизу экрана, не мешает списку ДЗ)
            item(key = "homework_bottom_cdz_auto") {
                var selectedRangeDays by remember { mutableStateOf(7) }
                val rangePendingItems = remember(visibleHomeworkList, todayIso, selectedRangeDays) {
                    filterNextDaysPendingHomeworks(visibleHomeworkList, todayIso, daysAhead = selectedRangeDays)
                        .filter { it.isPendingCdz() }
                }
                val cdzCardHighlightBrush = Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
                        Color.Transparent
                    )
                )
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                        .cardBackdropBlur(ExpressiveCardShape),
                    shape = ExpressiveCardShape,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cdzCardHighlightBrush)
                            .padding(16.dp),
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
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesomeMotion,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "Авторешение ЦДЗ",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                listOf(3, 7, 14).forEach { days ->
                                    val selected = selectedRangeDays == days
                                    Surface(
                                        onClick = { selectedRangeDays = days },
                                        shape = PillShape,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                                        },
                                        border = if (selected) {
                                            BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                        } else {
                                            BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f))
                                        }
                                    ) {
                                        Text(
                                            text = "$days дн.",
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { showBatchCdzDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = PillShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Today,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (cdzPendingCount > 0) "На дату ($cdzPendingCount)" else "На дату",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            FilledTonalButton(
                                onClick = {
                                    if (rangePendingItems.isEmpty()) {
                                        Toast.makeText(
                                            context,
                                            "Нет нерешённых ЦДЗ на ближайшие $selectedRangeDays дн.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        openBgCollageJsonForItems(rangePendingItems)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = PillShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DateRange,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "За $selectedRangeDays дн. (${rangePendingItems.size})",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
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

    if (showEveningPlanner) {
        val studyQueue = remember(visibleHomeworkList, nextSchoolDayInfo) {
            FocusTimerManager.buildEveningStudyQueue(visibleHomeworkList, nextSchoolDayInfo.targetIso)
        }
        EveningStudyPlannerSheet(
            queue = studyQueue,
            onStartFocus = { subj, desc, mins ->
                showEveningPlanner = false
                startFocusWithPermission(subj, desc, mins)
            },
            onDismiss = { showEveningPlanner = false }
        )
    }

    if (showBatchCdzDialog) {
        BatchCdzDatePickerDialog(
            groups = cdzDateGroups,
            activeFilterGroup = activeFilterCdzGroup,
            next7DaysCdzCount = next7DaysCdzCount,
            magicSettings = magicSettings,
            onMagicSettingsChange = { updated ->
                magicSettings = updated
                CdzAccuracyErrorInjector.save(context, updated)
            },
            onConfirmNext7Days = {
                showBatchCdzDialog = false
                launchBatchCdzNext7Days()
            },
            onLaunchBackgroundCollageJson = { itemsToSolve ->
                showBatchCdzDialog = false
                openBgCollageJsonForItems(itemsToSolve)
            },
            onConfirm = { group ->
                showBatchCdzDialog = false
                launchBatchCdz(group.dateIso, group.items)
            },
            onDismiss = { showBatchCdzDialog = false }
        )
    }

    bgCollageJsonItems?.let { itemsForBg ->
        CdzBgCollageJsonDialog(
            itemsCount = itemsForBg.size,
            isGiftsPack = false,
            itemTitles = itemsForBg.map { it.title },
            onStartExportCollages = {
                CdzBackgroundSolveService.startExportCollagesForItems(
                    context = context,
                    items = itemsForBg,
                )
                Toast.makeText(
                    context,
                    "Сбор коллажей 2×2 и промпта запущен в фоне (${itemsForBg.size}) — следите в статус-баре",
                    Toast.LENGTH_LONG,
                ).show()
            },
            onSubmitAnswers = { rawAnswers ->
                CdzBackgroundSolveService.startSubmitPrefilledAnswers(
                    context = context,
                    items = itemsForBg,
                    rawAnswersText = rawAnswers,
                    isGiftsPack = false,
                )
                bgCollageJsonItems = null
                Toast.makeText(
                    context,
                    "Сдача ответов запущена в фоне (${itemsForBg.size}) — итог в статус-баре",
                    Toast.LENGTH_LONG,
                ).show()
            },
            onDismiss = { bgCollageJsonItems = null },
        )
    }

    if (showDirectCdzDialog) {
        DirectCdzUrlDialog(
            onConfirm = { url ->
                showDirectCdzDialog = false
                onOpenTestExecution(url, "ЦДЗ по ссылке")
            },
            onDismiss = { showDirectCdzDialog = false }
        )
    }

    if (showTtsSheet) {
        HomeworkTtsSheet(
            homeworkList = homeworkList,
            onDismiss = { showTtsSheet = false }
        )
    }

    if (showFormulasSheet) {
        ru.mesh.expressive.ui.components.OfflineFormulasSheet(
            onDismiss = { showFormulasSheet = false }
        )
    }

    editingNoteHomework?.let { targetHw ->
        val hwNoteKeyId = targetHw.id.ifBlank {
            "${targetHw.resolvedIsoDate()}_${targetHw.subject}_${targetHw.description.take(24)}"
        }
        val existingHwNote = ru.mesh.expressive.util.StudyNotesStore.getNoteFromMap(
            studyNotesMap,
            ru.mesh.expressive.util.StudyNoteScope.HOMEWORK,
            hwNoteKeyId
        )
        AlertDialog(
            onDismissRequest = { editingNoteHomework = null },
            icon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.StickyNote2,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = "Заметка к ДЗ · ${SubjectCustomizationStore.formatDisplayName(targetHw.subject, subjectCustomization)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = targetHw.description.take(120),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = homeworkNoteDraft,
                        onValueChange = { homeworkNoteDraft = it },
                        placeholder = { Text("Офлайн-заметка: подсказка, номер задачи, что уточнить...") },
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
                            context = context,
                            scope = ru.mesh.expressive.util.StudyNoteScope.HOMEWORK,
                            identifier = hwNoteKeyId,
                            text = homeworkNoteDraft
                        )
                        editingNoteHomework = null
                    }
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (existingHwNote.isNotBlank()) {
                        TextButton(
                            onClick = {
                                ru.mesh.expressive.util.StudyNotesStore.deleteNote(
                                    context = context,
                                    scope = ru.mesh.expressive.util.StudyNoteScope.HOMEWORK,
                                    identifier = hwNoteKeyId
                                )
                                editingNoteHomework = null
                            }
                        ) {
                            Text("Удалить", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { editingNoteHomework = null }) {
                        Text("Отмена")
                    }
                }
            }
        )
    }

    flashcardsLaunchTarget?.let { target ->
        FlashcardsSheet(
            onDismiss = { flashcardsLaunchTarget = null },
            initialSubject = target.subject,
            initialTopic = target.topic,
            openCreateTabByDefault = target.openCreateByDefault,
            sessionManager = sessionManager
        )
    }

    if (showCdzArchiveSheet) {
        val historyStore = remember(context, cdzHistoryScopeKey) {
            CdzHistoryStore(context, scopeKey = cdzHistoryScopeKey)
        }
        CdzHistoryArchiveSheet(
            historyStore = historyStore,
            onOpenUrl = { url, title ->
                showCdzArchiveSheet = false
                onOpenTestExecution(url, title)
            },
            onOpenResult = { resultUrl, title ->
                showCdzArchiveSheet = false
                onOpenCdzResult(resultUrl, title)
            },
            onDismiss = { showCdzArchiveSheet = false }
        )
    }

    if (showCdzStatsSheet) {
        CdzSolvedStatsBottomSheet(
            onOpenResult = { url, title ->
                showCdzStatsSheet = false
                onOpenCdzResult(url, title)
            },
            onOpenCdz = { url, title ->
                showCdzStatsSheet = false
                onOpenTestExecution(url, title)
            },
            onDismiss = { showCdzStatsSheet = false }
        )
    }

    if (showCdzBankSheet) {
        CdzAnswersBankSheet(
            onDismiss = { showCdzBankSheet = false }
        )
    }

    if (showFilesVaultSheet) {
        ru.mesh.expressive.ui.components.OfflineFilesVaultSheet(
            homeworks = homeworkList,
            onDismiss = { showFilesVaultSheet = false }
        )
    }

    if (showStudyTrackerSheet) {
        ru.mesh.expressive.ui.components.StudyTrackerSheet(
            subjects = subjectSummaries.map { it.subject }.ifEmpty { homeworkList.map { it.subject } }.distinct(),
            onDismiss = { showStudyTrackerSheet = false }
        )
    }

    if (showSubjectsSheet) {
        SubjectCustomizationSheet(
            subjectSummaries = subjectSummaries,
            weekSchedule = weekSchedule,
            extraSubjects = homeworkList.map { it.subject },
            onDismiss = { showSubjectsSheet = false }
        )
    }
}

private data class DirectCdzUrlValidation(
    val normalizedUrl: String? = null,
    val error: String? = null,
    val isKnownMeshOrFizikon: Boolean = false
)

private fun validateDirectCdzUrl(rawInput: String): DirectCdzUrlValidation {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) {
        return DirectCdzUrlValidation(error = "Вставьте или введите ссылку на тест")
    }
    val candidate = if (trimmed.startsWith("https://", ignoreCase = true)) {
        "https://" + trimmed.substring(8)
    } else {
        trimmed
    }
    if (!candidate.startsWith("https://")) {
        return DirectCdzUrlValidation(error = "Ссылка должна начинаться с https://")
    }
    if (candidate.any { it.isWhitespace() }) {
        return DirectCdzUrlValidation(error = "Ссылка не должна содержать пробелы")
    }
    val parsed = runCatching { URI(candidate) }.getOrNull()
    val host = parsed?.host?.lowercase(Locale.ROOT).orEmpty()
    if (host.isBlank() || !host.contains('.') || host.startsWith('.') || host.endsWith('.')) {
        return DirectCdzUrlValidation(error = "Некорректный адрес сайта в HTTPS-ссылке")
    }
    val low = candidate.lowercase(Locale.ROOT)
    val isKnown = host.contains("uchebnik.mos.ru") ||
        host.contains("school.mos.ru") ||
        host.contains("mos.ru") ||
        host.contains("mosreg.ru") ||
        host.contains("physicon") ||
        host.contains("fizikon") ||
        host.contains("oblakoz") ||
        low.contains("mes-physicon")
    return DirectCdzUrlValidation(
        normalizedUrl = candidate,
        error = null,
        isKnownMeshOrFizikon = isKnown
    )
}

@Composable
private fun DirectCdzUrlDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var urlInput by remember { mutableStateOf("") }
    var submitAttempted by remember { mutableStateOf(false) }

    val validation = remember(urlInput) { validateDirectCdzUrl(urlInput) }
    val visibleError = if (submitAttempted || urlInput.isNotBlank()) validation.error else null

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "ЦДЗ по ссылке",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Вставьте ссылку на тест uchebnik.mos.ru, school.mos.ru или Облако знаний (Fizikon).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("HTTPS-ссылка на тест") },
                    placeholder = { Text("https://uchebnik.mos.ru/exam/challenge/...") },
                    isError = visibleError != null,
                    supportingText = {
                        when {
                            visibleError != null -> Text(
                                text = visibleError,
                                color = MaterialTheme.colorScheme.error
                            )
                            validation.normalizedUrl != null && validation.isKnownMeshOrFizikon -> Text(
                                text = "Ссылка МЭШ / Облако знаний распознана",
                                color = MaterialTheme.colorScheme.primary
                            )
                            validation.normalizedUrl != null -> Text(
                                text = "Откроется во встроенном просмотре теста",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    trailingIcon = {
                        if (urlInput.isNotEmpty()) {
                            IconButton(onClick = { urlInput = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Очистить",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp)
                )

                Surface(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clipText = clipboard?.primaryClip
                            ?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)
                            ?.coerceToText(context)
                            ?.toString()
                            ?.trim()
                            .orEmpty()
                        if (clipText.isBlank()) {
                            Toast.makeText(context, "Буфер обмена пуст", Toast.LENGTH_SHORT).show()
                        } else {
                            val extracted = LinkUtils.extractLinks(clipText)
                                .firstOrNull { it.targetUrl.startsWith("https://", ignoreCase = true) }
                                ?.targetUrl
                                ?: clipText
                            urlInput = extracted
                            submitAttempted = true
                        }
                    },
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Из буфера",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    submitAttempted = true
                    val validUrl = validation.normalizedUrl
                    if (validUrl != null) {
                        onConfirm(validUrl)
                    }
                },
                shape = PillShape
            ) {
                Text("Открыть")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = PillShape) {
                Text("Отмена")
            }
        },
        shape = ExpressiveCardShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    )
}

@Composable
private fun BatchCdzDatePickerDialog(
    groups: List<BatchCdzDateGroup>,
    activeFilterGroup: BatchCdzDateGroup?,
    next7DaysCdzCount: Int = 0,
    magicSettings: CdzMagicAutoSettings = CdzMagicAutoSettings(),
    onMagicSettingsChange: (CdzMagicAutoSettings) -> Unit = {},
    onConfirmNext7Days: () -> Unit = {},
    onLaunchBackgroundCollageJson: (List<HomeworkItem>) -> Unit = {},
    onConfirm: (BatchCdzDateGroup) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedIso by remember(groups, activeFilterGroup) {
        mutableStateOf(activeFilterGroup?.dateIso ?: groups.firstOrNull()?.dateIso)
    }
    val selectedGroup = remember(groups, selectedIso) {
        groups.firstOrNull { it.dateIso == selectedIso }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.AutoAwesomeMotion,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "ЦДЗ: коллажи и очередь",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            if (groups.isEmpty()) {
                Text(
                    text = "Невыполненных ЦДЗ с прикреплёнными тестами сейчас нет.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CdzMagicSettingsPanel(
                        settings = magicSettings,
                        onSettingsChange = onMagicSettingsChange,
                        title = "Точность и таймер",
                    )

                    Surface(
                        onClick = {
                            val itemsToSolve = selectedGroup?.items ?: groups.flatMap { it.items }
                            onLaunchBackgroundCollageJson(itemsToSolve)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Коллажи + JSON (в фоне)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Собрать 2×2 коллажи и промпт · загрузить JSON из буфера/файла и сдать в фоне",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesomeMotion,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = { onConfirmNext7Days() },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Все ЦДЗ на ближайшие 7 дней",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = if (next7DaysCdzCount > 0) {
                                        "Открыть очередь • $next7DaysCdzCount ЦДЗ"
                                    } else {
                                        "Проверить и открыть очередь на неделю"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (activeFilterGroup != null) {
                        Surface(
                            onClick = { onConfirm(activeFilterGroup) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "Открыть для текущей даты",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${activeFilterGroup.label} • ${activeFilterGroup.items.size} ЦДЗ",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "Выберите дату:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )

                    groups.forEach { group ->
                        val isSelected = group.dateIso == selectedIso
                        val subjectsPreview = remember(group.items) {
                            group.items.map { it.subject }.distinct().joinToString(", ")
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { selectedIso = group.dateIso }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = group.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    if (subjectsPreview.isNotBlank()) {
                                        Text(
                                            text = subjectsPreview,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Surface(
                                    shape = PillShape,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                ) {
                                    Text(
                                        text = "${group.items.size}",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (selectedGroup != null) {
                Button(
                    onClick = { onConfirm(selectedGroup) },
                    shape = PillShape
                ) {
                    Text("Открыть (${selectedGroup.items.size})")
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    shape = PillShape
                ) {
                    Text("Понятно")
                }
            }
        },
        dismissButton = {
            if (selectedGroup != null) {
                TextButton(
                    onClick = onDismiss,
                    shape = PillShape
                ) {
                    Text("Отмена")
                }
            }
        },
        shape = ExpressiveCardShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    )
}

private fun previewHomeworkSample(): List<HomeworkItem> = listOf(
    HomeworkItem(
        id = "1",
        subject = "Алгебра и начала анализа",
        description = "Параграф 14, № 14.1 – 14.8 решить в тетради и пройти цифровой тест",
        targetDate = "Завтра",
        dueDate = "Завтра",
        rawTargetDate = "2026-11-30",
        rawDueDate = "2026-11-30",
        isDone = false,
        hasDigitalTest = true
    ),
    HomeworkItem(
        id = "2",
        subject = "Физика",
        description = "Подготовиться к лабораторной работе № 3: Закон сохранения импульса",
        targetDate = "Завтра",
        dueDate = "Завтра",
        rawTargetDate = "2026-11-30",
        rawDueDate = "2026-11-30",
        isDone = false,
        attachments = listOf(
            HomeworkAttachmentItem(name = "lab_3.pdf", url = "https://example.com/lab_3.pdf"),
            HomeworkAttachmentItem(name = "formulas.png", url = "https://example.com/formulas.png")
        )
    ),
    HomeworkItem(
        id = "3",
        subject = "Русский язык",
        description = "Упр. 142 (письменно), выписать сложноподчинённые предложения",
        targetDate = "Завтра",
        dueDate = "Завтра",
        rawTargetDate = "2026-11-30",
        rawDueDate = "2026-11-30",
        isDone = true
    ),
    HomeworkItem(
        id = "4",
        subject = "История России",
        description = "Подготовить сообщение по реформам первой половины XIX века",
        targetDate = "2 декабря",
        dueDate = "3 декабря",
        rawTargetDate = "2026-12-02",
        rawDueDate = "2026-12-03",
        isDone = false,
        teacherFiles = listOf(LessonMaterialItem(title = "Презентация.pptx", isFile = true))
    ),
    HomeworkItem(
        id = "5",
        subject = "Информатика",
        description = "Решить 5 задач на динамическое программирование в системе МЭШ",
        targetDate = "2 декабря",
        dueDate = "2 декабря",
        rawTargetDate = "2026-12-02",
        rawDueDate = "2026-12-02",
        isDone = false,
        hasDigitalTest = true
    )
)

@Preview(showBackground = true, widthDp = 412, heightDp = 890, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun HomeworkScreenPreviewLight() {
    MeshExpressiveTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            HomeworkContent(
                homeworkList = previewHomeworkSample(),
                isRefreshing = false,
                hideCompletedHomework = false,
                onRefresh = {},
                onToggleHomework = {},
                onOpenHomeworkDetails = {},
                initialFilter = "Все"
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 890, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeworkScreenPreviewDark() {
    MeshExpressiveTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            HomeworkContent(
                homeworkList = previewHomeworkSample(),
                isRefreshing = false,
                hideCompletedHomework = false,
                onRefresh = {},
                onToggleHomework = {},
                onOpenHomeworkDetails = {},
                initialFilter = "Все"
            )
        }
    }
}
