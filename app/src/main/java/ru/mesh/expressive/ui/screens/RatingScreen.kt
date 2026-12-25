package ru.mesh.expressive.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.GamificationProfile
import ru.mesh.expressive.data.model.PrivacyMaskCategory
import ru.mesh.expressive.data.model.StarLeaderItem
import ru.mesh.expressive.feature.marks.ClassmateRatingDelta
import ru.mesh.expressive.feature.marks.ClassmateRatingDeltaStore
import ru.mesh.expressive.feature.marks.ManualMarkAnchor
import ru.mesh.expressive.feature.marks.RatingDeltaPeriod
import ru.mesh.expressive.feature.marks.StudentHistoryChangeEvent
import ru.mesh.expressive.feature.marks.SubjectMarksDeanonResult
import ru.mesh.expressive.ui.components.ClassmateDiarySheet
import ru.mesh.expressive.ui.components.ClassmateDuelEngine
import ru.mesh.expressive.ui.components.ClassmateDuelSheet
import ru.mesh.expressive.ui.components.ExpressiveEmptyState
import ru.mesh.expressive.ui.components.ExpressivePullToRefreshBox
import ru.mesh.expressive.ui.components.M3ConnectedButtonGroup
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.components.privacyCategoryBlur
import ru.mesh.expressive.ui.components.rememberExpressiveHaptics
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MainTab
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.ui.viewmodel.RatingPeriodMode
import ru.mesh.expressive.util.RatingHistoryStore
import ru.mesh.expressive.util.WeeklyRankPoint
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

val CLASSMATE_DIARY_AVAILABLE_DATE: LocalDate = LocalDate.of(2027, 9, 1)

/**
 * «Дневник одноклассника» (реконструкция оценок по снимкам) скрыт в UI до начала
 * следующего учебного года (2027-09-01), пока фоновый сбор ежедневных снимков продолжает работать.
 */
fun isClassmateDiaryAvailableForCurrentAcademicYear(
    today: LocalDate = LocalDate.now()
): Boolean = !today.isBefore(CLASSMATE_DIARY_AVAILABLE_DATE)

private val ARCHIVE_ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

data class ArchiveVsTodayDiff(
    val liveRank: Int,
    val liveAvg: Double,
    val rankDiffVsToday: Int,
    val avgDiffVsToday: Double,
    val formattedLabel: String
)

data class ArchiveMonthGroup(
    val yearMonthKey: String,
    val title: String,
    val datesDesc: List<String>
)

/**
 * Возвращает предыдущую доступную сохранённую дату строго раньше [currentDateIso]
 * (или последнюю сохранённую дату строго раньше [todayIso], если сейчас открыт live-режим «Сегодня»).
 */
fun prevAvailableDate(
    storedDatesAsc: List<String>,
    currentDateIso: String?,
    todayIso: String = LocalDate.now().toString()
): String? {
    val cleanDates = storedDatesAsc
        .asSequence()
        .map { it.substringBefore("T").trim() }
        .filter { ARCHIVE_ISO_DATE_REGEX.matches(it) }
        .distinct()
        .sorted()
        .toList()
    if (cleanDates.isEmpty()) return null
    val anchor = currentDateIso?.substringBefore("T")?.trim()?.takeIf { ARCHIVE_ISO_DATE_REGEX.matches(it) }
        ?: todayIso.substringBefore("T").trim()
    return cleanDates.lastOrNull { it < anchor }
}

/**
 * Возвращает следующую доступную сохранённую дату строго позже [currentDateIso] и строго раньше [todayIso].
 * Возвращает `null`, если пора вернуться к live-режиму «Сегодня» (или уже открыт live-режим).
 */
fun nextAvailableDate(
    storedDatesAsc: List<String>,
    currentDateIso: String?,
    todayIso: String = LocalDate.now().toString()
): String? {
    val anchor = currentDateIso?.substringBefore("T")?.trim()?.takeIf { ARCHIVE_ISO_DATE_REGEX.matches(it) }
        ?: return null
    val cleanToday = todayIso.substringBefore("T").trim()
    return storedDatesAsc
        .asSequence()
        .map { it.substringBefore("T").trim() }
        .filter { ARCHIVE_ISO_DATE_REGEX.matches(it) }
        .distinct()
        .sorted()
        .firstOrNull { it > anchor && it < cleanToday }
}

/**
 * Считает разницу места и балла между архивным снимком и текущим рейтингом «сегодня».
 * Положительный [ArchiveVsTodayDiff.rankDiffVsToday] означает рост к сегодняшнему дню (например, #5 → #3 => +2).
 */
fun computeArchiveVsTodayDiff(
    archiveItem: AcademicClassRankItem,
    liveItem: AcademicClassRankItem?
): ArchiveVsTodayDiff? {
    if (liveItem == null) return null
    val liveRank = liveItem.rankPlace
    val archiveRank = archiveItem.rankPlace
    if (liveRank <= 0) return null
    val rankDiff = if (archiveRank > 0) archiveRank - liveRank else 0
    val avgDiff = if (liveItem.averageMark.isFinite() && liveItem.averageMark > 0.0 &&
        archiveItem.averageMark.isFinite() && archiveItem.averageMark > 0.0
    ) {
        liveItem.averageMark - archiveItem.averageMark
    } else {
        0.0
    }
    val label = when {
        archiveRank <= 0 -> "сейчас #$liveRank"
        rankDiff > 0 -> "сейчас #$liveRank (+$rankDiff)"
        rankDiff < 0 -> "сейчас #$liveRank ($rankDiff)"
        else -> "сейчас #$liveRank"
    }
    return ArchiveVsTodayDiff(
        liveRank = liveRank,
        liveAvg = liveItem.averageMark,
        rankDiffVsToday = rankDiff,
        avgDiffVsToday = avgDiff,
        formattedLabel = label
    )
}

/**
 * Группирует сохранённые ISO-даты (`YYYY-MM-DD`) по месяцам (`YYYY-MM`) от новых к старым.
 */
fun groupArchiveDatesByMonth(storedDates: Collection<String>): List<ArchiveMonthGroup> {
    val cleanDesc = storedDates
        .asSequence()
        .map { it.substringBefore("T").trim() }
        .filter { ARCHIVE_ISO_DATE_REGEX.matches(it) }
        .distinct()
        .sortedDescending()
        .toList()
    if (cleanDesc.isEmpty()) return emptyList()

    val monthNames = arrayOf(
        "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
        "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
    )
    return cleanDesc
        .groupBy { it.substring(0, 7) }
        .entries
        .sortedByDescending { it.key }
        .map { (ym, dates) ->
            val parts = ym.split("-")
            val year = parts.getOrNull(0).orEmpty()
            val monthIdx = (parts.getOrNull(1)?.toIntOrNull() ?: 1).coerceIn(1, 12) - 1
            ArchiveMonthGroup(
                yearMonthKey = ym,
                title = "${monthNames[monthIdx]} $year",
                datesDesc = dates
            )
        }
}

private fun formatFullIsoDate(iso: String): String {
    val clean = iso.substringBefore("T").trim()
    val parts = clean.split("-")
    return if (parts.size == 3) "${parts[2]}.${parts[1]}.${parts[0]}" else clean
}

private data class RatingGapPill(
    val text: String,
    val isAchievement: Boolean = false
)

private data class PodiumTonalStyle(
    val badgeBg: Color,
    val badgeFg: Color,
    val badgeBorder: Color?,
    val rowTint: Color?,
    val rowBorder: Color?
)

@Composable
private fun resolvePodiumTonalStyle(
    rankPlace: Int,
    isMe: Boolean
): PodiumTonalStyle {
    val isDark = LocalIsDarkTheme.current
    return when (rankPlace) {
        1 -> PodiumTonalStyle(
            badgeBg = if (isDark) Color(0xFF3D3114) else Color(0xFFFFF3CC),
            badgeFg = if (isDark) Color(0xFFF6C851) else Color(0xFF8A6200),
            badgeBorder = (if (isDark) Color(0xFFF6C851) else Color(0xFFC89300)).copy(alpha = 0.42f),
            rowTint = if (isMe) null else (if (isDark) Color(0xFF3D3114).copy(alpha = 0.26f) else Color(0xFFFFF3CC).copy(alpha = 0.42f)),
            rowBorder = if (isMe) null else (if (isDark) Color(0xFFF6C851) else Color(0xFFC89300)).copy(alpha = 0.30f)
        )
        2 -> PodiumTonalStyle(
            badgeBg = if (isDark) Color(0xFF2D333B) else Color(0xFFECEFF4),
            badgeFg = if (isDark) Color(0xFFD0D7E2) else Color(0xFF475569),
            badgeBorder = (if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)).copy(alpha = 0.36f),
            rowTint = if (isMe) null else (if (isDark) Color(0xFF2D333B).copy(alpha = 0.24f) else Color(0xFFECEFF4).copy(alpha = 0.48f)),
            rowBorder = if (isMe) null else (if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)).copy(alpha = 0.26f)
        )
        3 -> PodiumTonalStyle(
            badgeBg = if (isDark) Color(0xFF3B271B) else Color(0xFFF7E7DA),
            badgeFg = if (isDark) Color(0xFFE5A477) else Color(0xFF8C4A22),
            badgeBorder = (if (isDark) Color(0xFFE5A477) else Color(0xFFB46331)).copy(alpha = 0.38f),
            rowTint = if (isMe) null else (if (isDark) Color(0xFF3B271B).copy(alpha = 0.24f) else Color(0xFFF7E7DA).copy(alpha = 0.42f)),
            rowBorder = if (isMe) null else (if (isDark) Color(0xFFE5A477) else Color(0xFFB46331)).copy(alpha = 0.26f)
        )
        else -> PodiumTonalStyle(
            badgeBg = if (isMe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            badgeFg = if (isMe) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            badgeBorder = null,
            rowTint = null,
            rowBorder = null
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvidenceTablePillsRow(
    evidenceTables: List<String>,
    modifier: Modifier = Modifier,
    includeFallback: Boolean = false
) {
    val chips = remember(evidenceTables, includeFallback) {
        val cleaned = evidenceTables
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        if (cleaned.isEmpty() && includeFallback) listOf("Снимок рейтинга") else cleaned
    }
    if (chips.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        chips.forEach { chip ->
            Surface(
                shape = PillShape,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.56f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
            ) {
                Text(
                    text = chip,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

private data class RatingGapAnalytics(
    val pills: List<RatingGapPill>,
    val classAverage: Double?,
    val encouragingMessage: String?
)

private fun computeRatingGapAnalytics(
    currentRanks: List<AcademicClassRankItem>,
    effectiveClassRank: Int,
    effectiveAvg: Double,
    totalRanked: Int,
    rankChange: Int,
    isAntiStressMode: Boolean
): RatingGapAnalytics {
    val ratedPeers = currentRanks.filter { it.averageMark.isFinite() && it.averageMark > 0.0 }
    val classAvg = if (ratedPeers.isNotEmpty()) ratedPeers.map { it.averageMark }.average().takeIf { it.isFinite() } else null
    if (effectiveClassRank <= 0 || !effectiveAvg.isFinite() || effectiveAvg <= 0.0 || ratedPeers.isEmpty()) {
        return RatingGapAnalytics(
            pills = emptyList(),
            classAverage = classAvg,
            encouragingMessage = if (isAntiStressMode && effectiveClassRank > 5) {
                "У каждого свой темп — двигайтесь шаг за шагом!"
            } else null
        )
    }

    val pills = mutableListOf<RatingGapPill>()

    // 1. Ближайший сосед сверху
    val peersAbove = ratedPeers.filter { peer ->
        !peer.isCurrentUser && (
            (peer.rankPlace in 1 until effectiveClassRank) ||
                (peer.averageMark > effectiveAvg + 0.0001)
            )
    }
    val nextAbove = if (effectiveClassRank > 1) {
        peersAbove
            .filter { it.rankPlace in 1 until effectiveClassRank }
            .maxWithOrNull(
                compareBy<AcademicClassRankItem> { it.rankPlace }
                    .thenByDescending { it.averageMark }
            )
            ?: peersAbove.minByOrNull { (it.averageMark - effectiveAvg).coerceAtLeast(0.0) }
    } else {
        null
    }

    val nextTargetPlace = nextAbove?.rankPlace?.takeIf { it > 0 } ?: (effectiveClassRank - 1)
    val nextGap = nextAbove?.let { (it.averageMark - effectiveAvg).coerceAtLeast(0.0) }

    when {
        effectiveClassRank == 1 -> {
            pills.add(RatingGapPill("Лидер класса (1-е место)", isAchievement = true))
        }
        nextGap != null -> {
            val nextLabel = when {
                nextTargetPlace == 3 && nextGap >= 0.005 -> {
                    "+${String.format(Locale.US, "%.2f", nextGap)} до 3-го места"
                }
                nextTargetPlace == 5 && nextGap >= 0.005 -> {
                    "+${String.format(Locale.US, "%.2f", nextGap)} до 5-го места"
                }
                nextGap >= 0.005 -> {
                    "+${String.format(Locale.US, "%.2f", nextGap)} до следующего места"
                }
                else -> {
                    "Наравне с $nextTargetPlace-м местом"
                }
            }
            pills.add(RatingGapPill(nextLabel))
        }
    }

    // 2. Дельта до Топ-3
    val top3Peer = ratedPeers.firstOrNull { it.rankPlace == 3 } ?: ratedPeers.getOrNull(2)
    if (effectiveClassRank in 2..3) {
        pills.add(RatingGapPill("Вы в Топ-3 класса", isAchievement = true))
        val firstPeer = ratedPeers.firstOrNull { it.rankPlace == 1 } ?: ratedPeers.firstOrNull()
        if (firstPeer != null && !firstPeer.isCurrentUser && nextTargetPlace != 1) {
            val gapTop1 = (firstPeer.averageMark - effectiveAvg).coerceAtLeast(0.0)
            if (gapTop1 >= 0.005) {
                pills.add(RatingGapPill("+${String.format(Locale.US, "%.2f", gapTop1)} до 1-го места"))
            }
        }
    } else if (effectiveClassRank > 3 && top3Peer != null && nextTargetPlace != 3) {
        val gapTop3 = (top3Peer.averageMark - effectiveAvg).coerceAtLeast(0.0)
        val text = if (gapTop3 >= 0.005) {
            "+${String.format(Locale.US, "%.2f", gapTop3)} до 3-го места"
        } else {
            "Вплотную к Топ-3"
        }
        pills.add(RatingGapPill(text))
    }

    // 3. Дельта до Топ-5
    val top5Peer = ratedPeers.firstOrNull { it.rankPlace == 5 } ?: ratedPeers.getOrNull(4)
    if (effectiveClassRank in 4..5) {
        pills.add(RatingGapPill("Вы в Топ-5 класса", isAchievement = true))
    } else if (effectiveClassRank > 5 && top5Peer != null && nextTargetPlace != 5) {
        val gapTop5 = (top5Peer.averageMark - effectiveAvg).coerceAtLeast(0.0)
        val text = if (gapTop5 >= 0.005) {
            "+${String.format(Locale.US, "%.2f", gapTop5)} до 5-го места"
        } else {
            "Вплотную к Топ-5"
        }
        pills.add(RatingGapPill(text))
    }

    val isLowerHalf = totalRanked > 0 && effectiveClassRank > (totalRanked / 2.0)
    val encouraging = when {
        !isAntiStressMode -> null
        effectiveClassRank in 1..5 -> "Спокойный режим: отличный результат без лишней гонки"
        nextGap != null && nextGap <= 0.15 -> {
            "Ближайшая цель совсем рядом (+${String.format(Locale.US, "%.2f", nextGap)}) — вы уверенно справляетесь!"
        }
        rankChange > 0 -> "Отличный шаг вперёд! Продолжайте в комфортном темпе"
        isLowerHalf -> "Место в рейтинге не определяет ваши знания — фокус на ближайшем шаге вверх"
        else -> "Комфортный темп: каждая хорошая оценка приближает к новой ступени"
    }

    return RatingGapAnalytics(
        pills = pills,
        classAverage = classAvg,
        encouragingMessage = encouraging
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun RatingScreen(viewModel: MeshMainViewModel) {
    val rating by viewModel.ratingInfo.collectAsState()
    val academicRanks by viewModel.academicClassRanks.collectAsState()
    val semesterAcademicRanks by viewModel.semesterAcademicRanks.collectAsState()
    val classmates by viewModel.classmates.collectAsState()
    val profile by viewModel.studentProfile.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val isAntiStressMode by viewModel.isAntiStressMode.collectAsState()
    val showWeightedGpa by viewModel.showWeightedGpa.collectAsState()
    val studyPeriodMode by viewModel.studyPeriodMode.collectAsState()

    val subjectSummaries by viewModel.subjectSummaries.collectAsState()
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val homeworkList by viewModel.homeworkList.collectAsState()
    val selectedRatingSubjectId by viewModel.selectedRatingSubjectId.collectAsState()
    val subjectAcademicRanks by viewModel.subjectAcademicRanks.collectAsState()
    val isSubjectRankLoading by viewModel.isSubjectRankLoading.collectAsState()
    val selectedRatingArchiveDate by viewModel.selectedRatingArchiveDate.collectAsState()
    val archiveRatingRanks by viewModel.archiveRatingRanks.collectAsState()
    val isArchiveRatingLoading by viewModel.isArchiveRatingLoading.collectAsState()
    val archiveRatingError by viewModel.archiveRatingError.collectAsState()
    val ratingPeriodMode by viewModel.ratingPeriodMode.collectAsState()
    val lastRatingUpdatedMs by viewModel.lastRatingUpdatedMs.collectAsState()
    val ratingBackfillProgress by viewModel.ratingBackfillProgress.collectAsState()
    val activeGpa by viewModel.activeGpa.collectAsState()
    val gamificationProfile by viewModel.gamificationProfile.collectAsState()
    val starLeaders by viewModel.starLeaders.collectAsState()
    val context = LocalContext.current
    val haptics = rememberExpressiveHaptics()
    var showGpaInfoDialog by remember { mutableStateOf(false) }
    var weeklyHistory by remember { mutableStateOf(RatingHistoryStore.listHistory(context)) }
    var deltaStoreVersion by remember { mutableStateOf(0) }
    var wasBackfillRunning by remember { mutableStateOf(false) }
    LaunchedEffect(ratingBackfillProgress.done, ratingBackfillProgress.isRunning) {
        val finishedNow = wasBackfillRunning && !ratingBackfillProgress.isRunning
        wasBackfillRunning = ratingBackfillProgress.isRunning
        if (ratingBackfillProgress.done > 0 || finishedNow) {
            deltaStoreVersion += 1
        }
    }
    LaunchedEffect(archiveRatingRanks, selectedRatingArchiveDate) {
        if (selectedRatingArchiveDate != null && archiveRatingRanks.isNotEmpty()) {
            deltaStoreVersion += 1
        }
    }
    var showArchiveDateSheet by remember { mutableStateOf(false) }
    var showClassDeltasSheet by remember { mutableStateOf(false) }
    var selectedDeltaClassmate by remember { mutableStateOf<AcademicClassRankItem?>(null) }
    var selectedDuelClassmate by remember { mutableStateOf<AcademicClassRankItem?>(null) }
    var selectedDiaryClassmate by remember { mutableStateOf<AcademicClassRankItem?>(null) }
    val uiScope = rememberCoroutineScope()
    var isScanningAllSubjects by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var scanStatusNote by remember { mutableStateOf<String?>(null) }

    val isClassmateDiaryAvailable = remember { isClassmateDiaryAvailableForCurrentAcademicYear() }
    val effectiveRatingPeriodMode = if (selectedRatingSubjectId != null) {
        RatingPeriodMode.YEAR
    } else {
        ratingPeriodMode
    }

    val activeDeltaPeriod = remember(effectiveRatingPeriodMode) {
        when (effectiveRatingPeriodMode) {
            RatingPeriodMode.YEAR -> RatingDeltaPeriod.YEAR
            RatingPeriodMode.SEMESTER -> RatingDeltaPeriod.SEMESTER
            RatingPeriodMode.MONTH -> RatingDeltaPeriod.MONTH
        }
    }
    val activeSubjectKey = remember(selectedRatingSubjectId) {
        ClassmateRatingDeltaStore.subjectKeyFor(selectedRatingSubjectId)
    }

    val rawRanks = remember(selectedRatingSubjectId, effectiveRatingPeriodMode, subjectAcademicRanks, semesterAcademicRanks, academicRanks) {
        when {
            selectedRatingSubjectId != null -> subjectAcademicRanks
            effectiveRatingPeriodMode == RatingPeriodMode.SEMESTER && semesterAcademicRanks.isNotEmpty() -> semesterAcademicRanks
            else -> academicRanks
        }
    }

    val liveRanks = remember(rawRanks, effectiveRatingPeriodMode) {
        if (effectiveRatingPeriodMode == RatingPeriodMode.MONTH) {
            rawRanks
                .filter { (it.averageMark30.isFinite() && it.averageMark30 > 0.0) || it.rankPlace30 > 0 }
                .map { item ->
                    item.copy(
                        rankPlace = item.rankPlace30,
                        averageMark = item.averageMark30.takeIf { it.isFinite() } ?: 0.0,
                        rankStatus = item.rankStatus30
                    )
                }
                .sortedWith(
                    compareBy<AcademicClassRankItem> {
                        if (it.rankPlace > 0) it.rankPlace else Int.MAX_VALUE
                    }.thenByDescending { it.averageMark }
                )
        } else {
            rawRanks
        }
    }

    val isViewingArchive = selectedRatingArchiveDate != null
    val currentRanks = if (isViewingArchive) archiveRatingRanks else liveRanks
    val liveRanksByKey = remember(liveRanks) {
        liveRanks.associateBy { ClassmateRatingDeltaStore.studentKey(it) }
    }
    val todayIso = remember { LocalDate.now().toString() }
    val storedArchiveDatesAsc = remember(deltaStoreVersion, activeDeltaPeriod, activeSubjectKey) {
        ClassmateRatingDeltaStore.getStoredDates(
            context = context,
            period = activeDeltaPeriod,
            subjectKey = activeSubjectKey
        ).sorted()
    }
    val prevArchiveDate = remember(storedArchiveDatesAsc, selectedRatingArchiveDate, todayIso) {
        prevAvailableDate(storedArchiveDatesAsc, selectedRatingArchiveDate, todayIso)
    }
    val nextArchiveDate = remember(storedArchiveDatesAsc, selectedRatingArchiveDate, todayIso) {
        nextAvailableDate(storedArchiveDatesAsc, selectedRatingArchiveDate, todayIso)
    }

    val unratedStudents = remember(classmates, currentRanks) {
        val ratedPids = currentRanks.map { it.profileId }.filter { it > 0 }.toSet()
        val ratedGamifs = currentRanks.map { it.gamificationId }.filter { it.isNotBlank() }.toSet()
        classmates.filter { it.profileId !in ratedPids && it.gamificationId !in ratedGamifs && !it.isCurrentUser }
    }

    LaunchedEffect(Unit) {
        if (academicRanks.isEmpty()) {
            viewModel.refreshData()
        } else if (lastRatingUpdatedMs == 0L || (System.currentTimeMillis() - lastRatingUpdatedMs) > 60_000L) {
            viewModel.refreshRatingOnly()
        }
    }

    val myRankItem = remember(currentRanks) { currentRanks.find { it.isCurrentUser } }
    val effectiveClassRank = myRankItem?.rankPlace?.takeIf { it > 0 }
        ?: if (selectedRatingSubjectId == null) rating.classRank else 0
    val effectiveAvg = when (effectiveRatingPeriodMode) {
        RatingPeriodMode.MONTH -> myRankItem?.averageMark?.takeIf { it.isFinite() && it > 0.0 }
            ?: myRankItem?.averageMark30?.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
        else -> myRankItem?.averageMark?.takeIf { it.isFinite() && it > 0.0 }
            ?: (rating.score / 20.0).takeIf { selectedRatingSubjectId == null && it.isFinite() && it > 0.0 }
            ?: 0.0
    }
    val effectiveRankChange = if (myRankItem != null) {
        if (myRankItem.rankStatus.equals("up", ignoreCase = true)) 1
        else if (myRankItem.rankStatus.equals("down", ignoreCase = true)) -1
        else 0
    } else {
        if (selectedRatingSubjectId == null) rating.rankChange else 0
    }
    val totalRanked = currentRanks.size.takeIf { it > 0 }
        ?: if (selectedRatingSubjectId == null) rating.totalInClass else 0

    val gapAnalytics = remember(currentRanks, effectiveClassRank, effectiveAvg, totalRanked, effectiveRankChange, isAntiStressMode) {
        computeRatingGapAnalytics(
            currentRanks = currentRanks,
            effectiveClassRank = effectiveClassRank,
            effectiveAvg = effectiveAvg,
            totalRanked = totalRanked,
            rankChange = effectiveRankChange,
            isAntiStressMode = isAntiStressMode
        )
    }

    val selectedSubjectSummary = remember(subjectSummaries, selectedRatingSubjectId) {
        selectedRatingSubjectId?.let { id -> subjectSummaries.find { it.subjectId == id } }
    }

    LaunchedEffect(liveRanks, rawRanks, activeDeltaPeriod, activeSubjectKey) {
        if (liveRanks.isNotEmpty()) {
            ClassmateRatingDeltaStore.recordSnapshot(
                context = context,
                period = activeDeltaPeriod,
                subjectKey = activeSubjectKey,
                ranks = liveRanks
            )
            if (activeDeltaPeriod != RatingDeltaPeriod.MONTH) {
                val monthRanks = rawRanks.filter { it.averageMark30 > 0.0 || it.rankPlace30 > 0 }
                if (monthRanks.isNotEmpty()) {
                    ClassmateRatingDeltaStore.recordSnapshot(
                        context = context,
                        period = RatingDeltaPeriod.MONTH,
                        subjectKey = activeSubjectKey,
                        ranks = monthRanks
                    )
                }
            }
            deltaStoreVersion += 1
        }
    }

    val subjectNamesByLongId = remember(subjectSummaries, weekSchedule, homeworkList) {
        buildMap<Long, String> {
            subjectSummaries.forEach { subj ->
                if (subj.subjectId > 0L && subj.subject.isNotBlank()) {
                    put(subj.subjectId, subj.subject.trim())
                }
            }
            weekSchedule.values.forEach { lessons ->
                lessons.forEach { lesson ->
                    if (lesson.subjectId > 0L && lesson.subject.isNotBlank()) {
                        putIfAbsent(lesson.subjectId, lesson.subject.trim())
                    }
                }
            }
            homeworkList.forEach { hw ->
                if (hw.subjectId > 0L && hw.subject.isNotBlank()) {
                    putIfAbsent(hw.subjectId, hw.subject.trim())
                }
            }
        }
    }
    val subjectNamesById = remember(subjectNamesByLongId) {
        buildMap<String, String> {
            subjectNamesByLongId.forEach { (id, name) ->
                put(ClassmateRatingDeltaStore.subjectKeyFor(id), name)
                put(id.toString(), name)
            }
        }
    }
    val userOverallAvgByPeriod = remember(academicRanks, semesterAcademicRanks) {
        buildMap<RatingDeltaPeriod, Double> {
            academicRanks.firstOrNull { it.isCurrentUser }?.let { me ->
                if (me.averageMark.isFinite() && me.averageMark >= 1.95) {
                    put(RatingDeltaPeriod.YEAR, me.averageMark)
                }
                if (me.averageMark30.isFinite() && me.averageMark30 >= 1.95) {
                    put(RatingDeltaPeriod.MONTH, me.averageMark30)
                }
            }
            semesterAcademicRanks.firstOrNull { it.isCurrentUser }?.let { me ->
                if (me.averageMark.isFinite() && me.averageMark >= 1.95) {
                    put(RatingDeltaPeriod.SEMESTER, me.averageMark)
                }
            }
        }
    }
    val overallRanksByKey = remember(academicRanks) {
        academicRanks.associateBy { ClassmateRatingDeltaStore.studentKey(it) }
    }
    val userSubjectWeightSums = remember(subjectSummaries, activeDeltaPeriod) {
        buildMap<String, Int> {
            subjectSummaries.forEach { subj ->
                if (subj.subjectId > 0L) {
                    val weightSum = ClassmateRatingDeltaStore.computeUserSubjectWeightSum(subj, activeDeltaPeriod)
                    if (weightSum > 0) {
                        put(ClassmateRatingDeltaStore.subjectKeyFor(subj.subjectId), weightSum)
                        put(subj.subjectId.toString(), weightSum)
                    }
                }
            }
        }
    }
    val storedSubjectsCount = remember(deltaStoreVersion, activeDeltaPeriod) {
        ClassmateRatingDeltaStore.countStoredSubjects(context, activeDeltaPeriod)
    }
    val storedYearDaysCount = remember(deltaStoreVersion) {
        ClassmateRatingDeltaStore.getStoredDates(
            context = context,
            period = RatingDeltaPeriod.YEAR,
            subjectKey = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL
        ).size
    }

    var comparisonDates by remember { mutableStateOf<Pair<String, String>?>(null) }
    var classmateDeltas by remember { mutableStateOf<List<ClassmateRatingDelta>>(emptyList()) }
    LaunchedEffect(
        deltaStoreVersion,
        activeDeltaPeriod,
        activeSubjectKey,
        subjectSummaries,
        subjectNamesById,
        userOverallAvgByPeriod
    ) {
        val (dates, deltas) = withContext(Dispatchers.Default) {
            val latestContinuousDates = ClassmateRatingDeltaStore.getLatestContinuousComparisonDates(
                context = context,
                period = activeDeltaPeriod,
                subjectKey = activeSubjectKey
            )
            val computedDeltas = ClassmateRatingDeltaStore.computeMultiTableClassmateDeltas(
                context = context,
                period = activeDeltaPeriod,
                subjectKey = activeSubjectKey,
                subjectSummaries = subjectSummaries,
                subjectNamesById = subjectNamesById,
                userOverallAvgByPeriod = userOverallAvgByPeriod
            )
            latestContinuousDates to computedDeltas
        }
        comparisonDates = dates
        classmateDeltas = deltas
    }
    val classmateDeltasByKey = remember(classmateDeltas) {
        classmateDeltas.associateBy { it.studentKey }
    }

    var subjectDeanonByKey by remember { mutableStateOf<Map<String, SubjectMarksDeanonResult>>(emptyMap()) }
    LaunchedEffect(
        selectedRatingSubjectId,
        currentRanks,
        activeDeltaPeriod,
        subjectSummaries,
        subjectNamesById,
        userOverallAvgByPeriod,
        deltaStoreVersion
    ) {
        val subjId = selectedRatingSubjectId
        if (subjId == null || subjId <= 0L || currentRanks.isEmpty()) {
            subjectDeanonByKey = emptyMap()
        } else {
            subjectDeanonByKey = withContext(Dispatchers.Default) {
                ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableForClass(
                    context = context,
                    subjectId = subjId,
                    ranks = currentRanks,
                    period = activeDeltaPeriod,
                    subjectSummaries = subjectSummaries,
                    subjectNamesById = subjectNamesById,
                    userOverallAvgByPeriod = userOverallAvgByPeriod
                )
            }
        }
    }

    val triggerScanAllSubjects: () -> Unit = {
        if (!isScanningAllSubjects) {
            val subjectsToScan = subjectSummaries
                .filter { it.subjectId > 0L }
                .distinctBy { it.subjectId }
            if (subjectsToScan.isEmpty()) {
                scanStatusNote = "Нет предметов для проверки — сначала обновите журнал оценок"
            } else {
                isScanningAllSubjects = true
                scanProgress = 0 to subjectsToScan.size
                scanStatusNote = null
                uiScope.launch {
                    val completedCounter = java.util.concurrent.atomic.AtomicInteger(0)
                    try {
                        val succeeded = withContext(Dispatchers.IO) {
                            val semaphore = Semaphore(4)
                            val results = supervisorScope {
                                subjectsToScan.map { subj ->
                                    async {
                                        semaphore.withPermit {
                                            val list = runCatching {
                                                viewModel.repository.fetchSubjectClassRank(
                                                    subjectId = subj.subjectId,
                                                    subjectName = subj.subject,
                                                    targetDate = null,
                                                    forceRefresh = false
                                                )
                                            }.getOrDefault(emptyList())
                                            val done = completedCounter.incrementAndGet()
                                            withContext(Dispatchers.Main) {
                                                scanProgress = done to subjectsToScan.size
                                            }
                                            subj to list
                                        }
                                    }
                                }.awaitAll()
                            }
                            var okCount = 0
                            results.forEach { (subj, list) ->
                                if (list.isNotEmpty()) {
                                    okCount += 1
                                    val subjKey = ClassmateRatingDeltaStore.subjectKeyFor(subj.subjectId)
                                    ClassmateRatingDeltaStore.recordSnapshot(
                                        context = context,
                                        period = activeDeltaPeriod,
                                        subjectKey = subjKey,
                                        ranks = list
                                    )
                                    if (activeDeltaPeriod != RatingDeltaPeriod.MONTH) {
                                        val monthItems = list.filter { it.averageMark30 > 0.0 || it.rankPlace30 > 0 }
                                        if (monthItems.isNotEmpty()) {
                                            ClassmateRatingDeltaStore.recordSnapshot(
                                                context = context,
                                                period = RatingDeltaPeriod.MONTH,
                                                subjectKey = subjKey,
                                                ranks = monthItems
                                            )
                                        }
                                    }
                                }
                            }
                            okCount
                        }
                        deltaStoreVersion += 1
                        scanStatusNote = if (succeeded > 0) {
                            "Проверено предметов: $succeeded из ${subjectsToScan.size}"
                        } else {
                            "Сервер МЭШ не вернул рейтинги по предметам"
                        }
                    } catch (_: Exception) {
                        scanStatusNote = "Не удалось завершить проверку предметов"
                    } finally {
                        isScanningAllSubjects = false
                        scanProgress = null
                    }
                }
            }
        }
    }

    val overallMyRankItem = remember(academicRanks) { academicRanks.find { it.isCurrentUser } }
    val overallClassRank = overallMyRankItem?.rankPlace?.takeIf { it > 0 } ?: rating.classRank
    val overallAvg = overallMyRankItem?.averageMark?.takeIf { it.isFinite() && it > 0.0 }
        ?: (rating.score / 20.0).takeIf { it.isFinite() && it > 0.0 }
        ?: effectiveAvg.takeIf { it.isFinite() && it > 0.0 }
        ?: 0.0

    LaunchedEffect(overallClassRank, overallAvg) {
        if (overallClassRank > 0) {
            weeklyHistory = RatingHistoryStore.recordSnapshot(
                context = context,
                rank = overallClassRank,
                averageMark = overallAvg
            )
        }
    }

    val weeklyRankDelta = remember(weeklyHistory) {
        RatingHistoryStore.computeRankDelta(weeklyHistory)
    }

    val myStarLeader = remember(starLeaders) {
        starLeaders.find { it.isCurrentUser }
    }

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refreshData() },
        modifier = Modifier.fillMaxSize()
    ) {
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 104.dp + navBarBottom)
        ) {
            // 1. Hero Rating Card
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cardBackdropBlur(ExpressiveHeroShape),
                    shape = ExpressiveHeroShape,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (selectedRatingSubjectId != null) {
                                        "Рейтинг по предмету • ${effectiveRatingPeriodMode.title}"
                                    } else {
                                        "Рейтинг учащегося • ${effectiveRatingPeriodMode.title}"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                                Text(
                                    text = if (effectiveClassRank > 0) "$effectiveClassRank место в классе" else "Рейтинг не рассчитан",
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                val updatedLabel = remember(lastRatingUpdatedMs) {
                                    if (lastRatingUpdatedMs > 0L) {
                                        val timeStr = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                                            .format(java.util.Date(lastRatingUpdatedMs))
                                        " • Обновлено в $timeStr"
                                    } else ""
                                }
                                Text(
                                    text = "Всего в рейтинге класса: $totalRanked учеников$updatedLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                                )
                                if (selectedRatingSubjectId == null && activeGpa > 0.0) {
                                    Text(
                                        text = "Ваш текущий расчётный балл: ${String.format(Locale.US, "%.2f", activeGpa)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier
                                            .padding(top = 4.dp)
                                            .privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = RoundedCornerShape(6.dp),
                                                blurRadius = 8.dp
                                            )
                                    )
                                } else if (selectedSubjectSummary != null) {
                                    val subjJournalAvg = selectedSubjectSummary.getCurrentPeriodAverage(showWeightedGpa, periodMode = studyPeriodMode)
                                    if (subjJournalAvg > 0.0) {
                                        Text(
                                            text = "Ваш балл в журнале (${selectedSubjectSummary.subject}): ${String.format(Locale.US, "%.2f", subjJournalAvg)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier
                                                .padding(top = 4.dp)
                                                .privacyCategoryBlur(
                                                    category = PrivacyMaskCategory.MARKS,
                                                    shape = RoundedCornerShape(6.dp),
                                                    blurRadius = 8.dp
                                                )
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(M3Cookie7Shape(7))
                                    .background(StarGold),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EmojiEvents,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        if (effectiveClassRank > 0) {
                            Spacer(modifier = Modifier.height(14.dp))

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val avgMarkFormatted = if (effectiveAvg > 0.0) String.format(Locale.US, "%.2f", effectiveAvg) else "—"
                                Surface(
                                    shape = PillShape,
                                    color = ScoreGreenContainer,
                                    modifier = Modifier
                                        .clickable { showGpaInfoDialog = true }
                                        .privacyCategoryBlur(
                                            category = PrivacyMaskCategory.MARKS,
                                            shape = PillShape,
                                            blurRadius = 8.dp
                                        )
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "Средний балл: $avgMarkFormatted",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = ScoreGreen
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = "О сервере МЭШ",
                                            tint = ScoreGreen,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    val statusText = when {
                                        effectiveRankChange > 0 -> "Динамика: ▲"
                                        effectiveRankChange < 0 && isAntiStressMode -> "Темп: свой ритм"
                                        effectiveRankChange < 0 -> "Динамика: ▼"
                                        else -> "Динамика: —"
                                    }
                                    val statusColor = when {
                                        effectiveRankChange > 0 -> ScoreGreen
                                        effectiveRankChange < 0 && isAntiStressMode -> MaterialTheme.colorScheme.secondary
                                        effectiveRankChange < 0 -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Text(
                                        text = statusText,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = statusColor
                                    )
                                }

                                gapAnalytics.classAverage?.takeIf { it > 0.0 && effectiveAvg > 0.0 }?.let { clsAvg ->
                                    val diffToClass = effectiveAvg - clsAvg
                                    val diffText = if (diffToClass >= 0) {
                                        "+${String.format(Locale.US, "%.2f", diffToClass)}"
                                    } else {
                                        String.format(Locale.US, "%.2f", diffToClass)
                                    }
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.surface
                                    ) {
                                        Text(
                                            text = "Ср. класса: ${String.format(Locale.US, "%.2f", clsAvg)} ($diffText)",
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.Medium,
                                            color = when {
                                                diffToClass >= 0 -> ScoreGreen
                                                isAntiStressMode -> MaterialTheme.colorScheme.onSurfaceVariant
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }

                            // GAP-аналитика до Топ-3 / Топ-5 / ближайшего соседа
                            if (gapAnalytics.pills.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    gapAnalytics.pills.forEach { pill ->
                                        val containerCol = when {
                                            pill.isAchievement -> ScoreGreenContainer
                                            isAntiStressMode -> MaterialTheme.colorScheme.secondaryContainer
                                            else -> MaterialTheme.colorScheme.surface
                                        }
                                        val contentCol = when {
                                            pill.isAchievement -> ScoreGreen
                                            isAntiStressMode -> MaterialTheme.colorScheme.onSecondaryContainer
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                        Surface(
                                            shape = PillShape,
                                            color = containerCol
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (pill.isAchievement) Icons.Rounded.EmojiEvents else Icons.AutoMirrored.Rounded.TrendingUp,
                                                    contentDescription = null,
                                                    tint = contentCol,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(5.dp))
                                                Text(
                                                    text = pill.text,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = contentCol
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (!gapAnalytics.encouragingMessage.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Spa,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = gapAnalytics.encouragingMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        // Compact academic-year backfill status strip
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (ratingBackfillProgress.isRunning) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = if (ratingBackfillProgress.total > 0) {
                                                "Выгрузка с 1 сент.: ${ratingBackfillProgress.done}/${ratingBackfillProgress.total} дн."
                                            } else {
                                                "Выгрузка с 1 сент.…"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (ratingBackfillProgress.total > 0) {
                                            val pct = ((ratingBackfillProgress.done * 100) / ratingBackfillProgress.total)
                                                .coerceIn(0, 100)
                                            Text(
                                                text = "$pct%",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    if (ratingBackfillProgress.total > 0) {
                                        LinearProgressIndicator(
                                            progress = {
                                                (ratingBackfillProgress.done.toFloat() / ratingBackfillProgress.total.toFloat())
                                                    .coerceIn(0f, 1f)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(PillShape),
                                            color = MaterialTheme.colorScheme.primary,
                                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(PillShape),
                                            color = MaterialTheme.colorScheme.primary,
                                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "История за год: $storedYearDaysCount дн.",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        ratingBackfillProgress.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                                            Text(
                                                text = err,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                        modifier = Modifier
                                            .clip(PillShape)
                                            .combinedClickable(
                                                onClick = { viewModel.startRatingBackfill(force = storedYearDaysCount < 60) },
                                                onLongClick = { viewModel.startRatingBackfill(force = true) }
                                            )
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = "Обновить с 1 сент.",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = "Обновить с 1 сент.",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 1.2. Weekly Class Rank History Chart
            item {
                WeeklyRankHistoryCard(
                    history = weeklyHistory,
                    weeklyDelta = weeklyRankDelta,
                    isAntiStressMode = isAntiStressMode
                )
            }

            // 1.3. Star Tournaments Info / Launcher Card
            item {
                StarTournamentsCard(
                    gamificationProfile = gamificationProfile,
                    myStarLeader = myStarLeader,
                    totalParticipants = starLeaders.size,
                    isRefreshing = isRefreshing,
                    onOpenStarQuests = { viewModel.selectTab(MainTab.GIFTS) },
                    onRefreshRating = { viewModel.refreshRatingOnly(force = true) }
                )
            }

            // 1.4. Archive Date Control Bar («Архив рейтингов»)
            item {
                RatingArchiveDateBar(
                    selectedDateIso = selectedRatingArchiveDate,
                    storedDatesCount = storedArchiveDatesAsc.size,
                    canStepPrev = prevArchiveDate != null,
                    canStepNext = isViewingArchive,
                    onStepPrev = {
                        prevArchiveDate?.let { prev ->
                            haptics.tap()
                            viewModel.selectRatingArchiveDate(
                                dateIso = prev,
                                period = activeDeltaPeriod,
                                subjectId = selectedRatingSubjectId
                            )
                        }
                    },
                    onOpenPickerSheet = {
                        haptics.tap()
                        showArchiveDateSheet = true
                    },
                    onStepNext = {
                        if (isViewingArchive) {
                            haptics.tap()
                            viewModel.selectRatingArchiveDate(
                                dateIso = nextArchiveDate,
                                period = activeDeltaPeriod,
                                subjectId = selectedRatingSubjectId
                            )
                        }
                    }
                )
            }

            if (selectedRatingArchiveDate != null) {
                item {
                    val archiveDateLabel = formatFullIsoDate(selectedRatingArchiveDate!!)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .cardBackdropBlur(ExpressiveCardShape),
                        shape = ExpressiveCardShape,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "Архив за $archiveDateLabel",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = archiveRatingError ?: "Сравнение позиций с текущим рейтингом",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                onClick = {
                                    haptics.tap()
                                    viewModel.selectRatingArchiveDate(null)
                                },
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "К сегодня",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }
            }

            // 1.5. Rating Period Selector (Полугодие / Месяц / Год) — только для общего рейтинга;
            // по отдельным предметам МЭШ отдаёт только годовой рейтинг.
            if (selectedRatingSubjectId == null) {
                item {
                    M3ConnectedButtonGroup(
                        items = listOf(RatingPeriodMode.SEMESTER, RatingPeriodMode.MONTH, RatingPeriodMode.YEAR),
                        selectedItem = ratingPeriodMode,
                        onItemSelected = { viewModel.selectRatingPeriodMode(it) },
                        label = { mode ->
                            when (mode) {
                                RatingPeriodMode.SEMESTER -> "Полугодие"
                                RatingPeriodMode.MONTH -> "Месяц"
                                RatingPeriodMode.YEAR -> "Год"
                            }
                        },
                        scrollable = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 1.6. Classmate De-anonymization Entry Card («Рассекретить оценки класса»)
            item {
                val deltaSubtitle = buildString {
                    append(activeDeltaPeriod.title)
                    val cmpDates = comparisonDates
                    if (cmpDates != null) {
                        val range = "${formatShortIsoDate(cmpDates.first)} → ${formatShortIsoDate(cmpDates.second)}"
                        append(" • $range")
                    }
                    when {
                        classmateDeltas.isNotEmpty() -> append(" • Изменилось: ${classmateDeltas.size}")
                        selectedRatingSubjectId != null && subjectDeanonByKey.isNotEmpty() -> {
                            append(" • Расчёт кол-ва и состава оценок")
                        }
                        storedSubjectsCount > 0 -> append(" • Проверено предметов: $storedSubjectsCount")
                        else -> append(" • Анализ динамики и состава оценок")
                    }
                }
                val hasHighlights = classmateDeltas.isNotEmpty()
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cardBackdropBlur(ExpressiveCardShape)
                        .clip(ExpressiveCardShape)
                        .clickable { showClassDeltasSheet = true },
                    shape = ExpressiveCardShape,
                    border = BorderStroke(
                        width = 0.75.dp,
                        color = if (hasHighlights) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.30f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f)
                        }
                    ),
                    colors = CardDefaults.cardColors(
                        containerColor = if (hasHighlights) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        }
                    )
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
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Calculate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Рассекретить оценки класса",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = deltaSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = PillShape,
                            color = if (classmateDeltas.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = if (classmateDeltas.isNotEmpty()) {
                                    "${classmateDeltas.size} изм."
                                } else {
                                    "Открыть"
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (classmateDeltas.isNotEmpty()) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            // 2. Subject Filter Row
            if (subjectSummaries.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(
                            text = "Фильтр по предмету",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item {
                                FilterChip(
                                    selected = selectedRatingSubjectId == null,
                                    onClick = { viewModel.selectRatingSubject(null) },
                                    label = { Text("Все предметы") },
                                    shape = PillShape
                                )
                            }
                            itemsIndexed(subjectSummaries, key = { idx, subj -> "subj_${idx}_${subj.subjectId}_${subj.subject}" }) { _, subj ->
                                FilterChip(
                                    selected = subj.subjectId > 0L && selectedRatingSubjectId == subj.subjectId,
                                    onClick = { viewModel.selectRatingSubject(subj.subjectId) },
                                    label = { Text(subj.subject) },
                                    shape = PillShape
                                )
                            }
                        }
                    }
                }
            }

            // 3. Leaderboard List
            if (isSubjectRankLoading || (isViewingArchive && isArchiveRatingLoading)) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(36.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 3.dp
                        )
                    }
                }
            } else if (currentRanks.isEmpty()) {
                item {
                    if (isViewingArchive) {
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
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Нет снимка за ${formatFullIsoDate(selectedRatingArchiveDate.orEmpty())}",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = archiveRatingError
                                        ?: "Сервер МЭШ не вернул рейтинг класса за выбранную дату.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilledTonalButton(
                                    onClick = {
                                        haptics.tap()
                                        viewModel.selectRatingArchiveDate(null)
                                    },
                                    shape = PillShape
                                ) {
                                    Text(
                                        text = "Вернуться к сегодня",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    } else if (selectedRatingSubjectId != null) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .cardBackdropBlur(ExpressiveCardShape),
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Пока нет оценок",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "По выбранному предмету за этот период ещё не выставлено оценок ни одному ученику класса.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (isRefreshing) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(36.dp),
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 3.dp
                            )
                        }
                    } else {
                        val subtitleText = if (effectiveRatingPeriodMode == RatingPeriodMode.MONTH && rawRanks.isNotEmpty()) {
                            "Данные за последние 30 дней ещё пересчитываются сервером МЭШ — переключитесь на «За год» или «За полугодие»"
                        } else {
                            "Сервер МЭШ ещё не рассчитал рейтинг успеваемости для вашего класса"
                        }
                        ExpressiveEmptyState(
                            title = "Рейтинг не сформирован",
                            subtitle = subtitleText,
                            icon = Icons.Rounded.EmojiEvents
                        )
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val activeSubjName = subjectSummaries.find { it.subjectId == selectedRatingSubjectId }?.subject
                        Text(
                            text = if (activeSubjName != null) "Рейтинг: $activeSubjName" else "Места в классе (Общий)",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = "${currentRanks.size} учеников",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                val hasAnonymousPeersOnly = currentRanks.any { !it.isCurrentUser } &&
                    currentRanks.filter { !it.isCurrentUser }.all {
                        it.displayName.isBlank() ||
                            it.displayName.startsWith("Ученик ") ||
                            it.displayName == "Одноклассник"
                    }
                if (hasAnonymousPeersOnly) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .cardBackdropBlur(ExpressiveCardShape),
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Имена одноклассников недоступны: сервер вашего региона не передаёт данные профиля учеников.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    currentRanks,
                    key = { index, rankItem -> "rank_${index}_${rankItem.personId}_${rankItem.profileId}" }
                ) { index, rankItem ->
                    val isMe = rankItem.isCurrentUser
                    val rowStudentKey = ClassmateRatingDeltaStore.studentKey(rankItem)
                    val rowDelta = if (isViewingArchive) null else classmateDeltasByKey[rowStudentKey]
                    val rowDeanon = if (isViewingArchive) null else subjectDeanonByKey[rowStudentKey]
                    val archiveVsTodayDiff = if (isViewingArchive) {
                        computeArchiveVsTodayDiff(rankItem, liveRanksByKey[rowStudentKey])
                    } else {
                        null
                    }
                    val hasValidMark = rankItem.averageMark.isFinite() && rankItem.averageMark > 0.0
                    val hasValidPlace = rankItem.rankPlace > 0
                    val podiumStyle = resolvePodiumTonalStyle(rankPlace = rankItem.rankPlace, isMe = isMe)
                    val rowBorder = when {
                        isMe -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        podiumStyle.rowBorder != null -> BorderStroke(0.75.dp, podiumStyle.rowBorder)
                        else -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f))
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .cardBackdropBlur(ExpressiveCardShape)
                            .clip(ExpressiveCardShape)
                            .clickable { selectedDeltaClassmate = rankItem },
                        shape = ExpressiveCardShape,
                        border = rowBorder,
                        colors = CardDefaults.cardColors(
                            containerColor = if (isMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (podiumStyle.rowTint != null) {
                                        Modifier.background(
                                            Brush.horizontalGradient(
                                                colors = listOf(podiumStyle.rowTint, Color.Transparent)
                                            )
                                        )
                                    } else Modifier
                                )
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = podiumStyle.badgeBg,
                                    border = podiumStyle.badgeBorder?.let { BorderStroke(0.75.dp, it) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (hasValidPlace) "${rankItem.rankPlace}" else "—",
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = podiumStyle.badgeFg
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column {
                                    Text(
                                        text = if (isMe) "${profile.lastName} ${profile.firstName} (Вы)" else rankItem.displayName.ifBlank { "Ученик ${index + 1}" },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (isMe) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isMe) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        modifier = if (isMe) {
                                            Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.NAME,
                                                shape = RoundedCornerShape(6.dp),
                                                blurRadius = 9.dp
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    val isDown = hasValidMark && rankItem.rankStatus.equals("down", ignoreCase = true)
                                    val isUp = hasValidMark && rankItem.rankStatus.equals("up", ignoreCase = true)
                                    if (!hasValidMark || isUp || isDown) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            val statusIcon = when {
                                                isUp -> Icons.Rounded.ArrowUpward
                                                isDown -> Icons.Rounded.ArrowDownward
                                                else -> Icons.Rounded.Remove
                                            }
                                            val statusColor = when {
                                                isUp -> ScoreGreen
                                                isDown && isAntiStressMode -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                                isDown -> MaterialTheme.colorScheme.error
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                            }
                                            Icon(
                                                imageVector = statusIcon,
                                                contentDescription = null,
                                                tint = statusColor,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = when {
                                                    !hasValidMark -> "Пока без оценок"
                                                    isUp -> "Поднялся"
                                                    isDown && isAntiStressMode -> "Сменил позицию"
                                                    else -> "Опустился"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = statusColor
                                            )
                                        }
                                    }
                                }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (selectedRatingSubjectId != null && rowDeanon != null && rowDeanon.isValid && hasValidMark) {
                                        val isHighConf = rowDeanon.confidence == ClassmateRatingDeltaStore.CONFIDENCE_EXACT ||
                                            rowDeanon.confidence == ClassmateRatingDeltaStore.CONFIDENCE_HIGH
                                        Surface(
                                            shape = PillShape,
                                            color = if (isHighConf) ScoreBlueContainer else MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = if (isMe) {
                                                Modifier.privacyCategoryBlur(
                                                    category = PrivacyMaskCategory.MARKS,
                                                    shape = PillShape,
                                                    blurRadius = 8.dp
                                                )
                                            } else {
                                                Modifier
                                            }
                                        ) {
                                            Text(
                                                text = "≈${rowDeanon.estimatedWeightSum} оц.",
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isHighConf) ScoreBlue else MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = PillShape,
                                        color = if (hasValidMark && rankItem.averageMark >= 4.5) ScoreGreenContainer else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = if (isMe) {
                                            Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = PillShape,
                                                blurRadius = 8.dp
                                            )
                                        } else {
                                            Modifier
                                        }
                                    ) {
                                        val markFormatted = if (hasValidMark) {
                                            String.format(Locale.US, "%.2f", rankItem.averageMark)
                                        } else {
                                            "—"
                                        }
                                        Text(
                                            text = markFormatted,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = if (hasValidMark && rankItem.averageMark >= 4.5) ScoreGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (archiveVsTodayDiff != null) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val (diffBg, diffFg) = when {
                                        archiveVsTodayDiff.rankDiffVsToday > 0 -> ScoreGreenContainer to ScoreGreen
                                        archiveVsTodayDiff.rankDiffVsToday < 0 && isAntiStressMode -> {
                                            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                                        }
                                        archiveVsTodayDiff.rankDiffVsToday < 0 -> ScoreRedContainer to ScoreRed
                                        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Surface(
                                        shape = PillShape,
                                        color = diffBg
                                    ) {
                                        Text(
                                            text = archiveVsTodayDiff.formattedLabel,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = diffFg
                                        )
                                    }
                                }
                                if (rowDelta != null) {
                                    val isNeutralRowDelta = kotlin.math.abs(rowDelta.delta) < ClassmateRatingDeltaStore.DELTA_EPS
                                    val isPositiveDelta = rowDelta.delta > 0.0
                                    val deltaBadgeText = when {
                                        isNeutralRowDelta -> "нейтр. •"
                                        isPositiveDelta -> "+${String.format(Locale.US, "%.2f", rowDelta.delta)} ↑"
                                        else -> "${String.format(Locale.US, "%.2f", rowDelta.delta)} ↓"
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Surface(
                                        shape = PillShape,
                                        color = when {
                                            isNeutralRowDelta -> ScoreBlueContainer
                                            isPositiveDelta -> ScoreGreenContainer
                                            else -> ScoreRedContainer
                                        },
                                        modifier = if (isMe) {
                                            Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = PillShape,
                                                blurRadius = 8.dp
                                            )
                                        } else {
                                            Modifier
                                        }
                                    ) {
                                        Text(
                                            text = deltaBadgeText,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = when {
                                                isNeutralRowDelta -> ScoreBlue
                                                isPositiveDelta -> ScoreGreen
                                                else -> ScoreRed
                                            }
                                        )
                                    }
                                }
                                if (!isMe && effectiveAvg > 0.0 && hasValidMark) {
                                    val diff = rankItem.averageMark - effectiveAvg
                                    if (kotlin.math.abs(diff) >= 0.005) {
                                        val deltaLabel = if (diff > 0) {
                                            "+${String.format(Locale.US, "%.2f", diff)}"
                                        } else {
                                            String.format(Locale.US, "%.2f", diff)
                                        }
                                        Text(
                                            text = deltaLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = if (diff > 0) {
                                                if (isAntiStressMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            },
                                            modifier = Modifier.padding(top = 2.dp, end = 4.dp)
                                        )
                                    }
                                }
                                if (isClassmateDiaryAvailable) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Surface(
                                        onClick = {
                                            android.util.Log.d(
                                                "ClassmateDiary",
                                                "Opening diary for ${rankItem.displayName} pid=${rankItem.personId} period=$activeDeltaPeriod"
                                            )
                                            selectedDiaryClassmate = rankItem
                                        },
                                        shape = PillShape,
                                        color = if (isMe) {
                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                                contentDescription = "Открыть дневник",
                                                tint = if (isMe) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                },
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "Дневник",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isMe) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (unratedStudents.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Пока без оценок в четверти",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = "${unratedStudents.size} уч.",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    itemsIndexed(
                        unratedStudents,
                        key = { idx, cm -> "unrated_${idx}_${cm.profileId}_${cm.gamificationId}" }
                    ) { _, cm ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .cardBackdropBlur(ExpressiveCardShape),
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f))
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
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "—",
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column {
                                        Text(
                                            text = "${cm.firstName} ${cm.lastName}".trim(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Не аттестован(а)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                        )
                                    }
                                }

                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                ) {
                                    Text(
                                        text = "—",
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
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
                Text(
                    text = "Рейтинг и средний балл учащегося подтягиваются напрямую с серверов МЭШ без локальных расчётов.\n\nИз-за особенностей инфраструктуры МЭШ эти показатели обновляются централизованно достаточно редко и нестабильно (как правило, один раз в сутки ночью). Свежие оценки, выставленные учителями в течение дня, учитываются сервером с задержкой.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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

    if (showClassDeltasSheet) {
        ClassmateRatingDeltasBottomSheet(
            period = activeDeltaPeriod,
            subjectName = selectedSubjectSummary?.subject,
            comparisonDates = comparisonDates,
            deltas = classmateDeltas,
            currentRanks = currentRanks,
            subjectDeanonByKey = subjectDeanonByKey,
            myDisplayName = "${profile.lastName} ${profile.firstName}".trim(),
            isScanningAllSubjects = isScanningAllSubjects,
            scanProgress = scanProgress,
            storedSubjectsCount = storedSubjectsCount,
            totalSubjectsCount = subjectSummaries.count { it.subjectId > 0L },
            scanStatusNote = scanStatusNote,
            onScanAllSubjects = triggerScanAllSubjects,
            onSelectClassmate = { classmate ->
                showClassDeltasSheet = false
                selectedDeltaClassmate = classmate
            },
            onSelectDelta = { delta ->
                val matched = currentRanks.firstOrNull {
                    ClassmateRatingDeltaStore.studentKey(it) == delta.studentKey
                } ?: AcademicClassRankItem(
                    rankPlace = delta.rankAfter,
                    averageMark = delta.afterAvg,
                    isCurrentUser = delta.isCurrentUser,
                    personId = delta.personId,
                    displayName = delta.displayName,
                    profileId = delta.profileId
                )
                showClassDeltasSheet = false
                selectedDeltaClassmate = matched
            },
            onDismiss = { showClassDeltasSheet = false }
        )
    }

    selectedDeltaClassmate?.let { classmate ->
        val selectedKey = ClassmateRatingDeltaStore.studentKey(classmate)
        val selectedDelta = classmateDeltasByKey[selectedKey]
        val selectedSubjectDeanon = subjectDeanonByKey[selectedKey]
        var scannedSubjectsDeanon by remember(selectedKey, activeDeltaPeriod) {
            mutableStateOf<List<Pair<String, SubjectMarksDeanonResult>>>(emptyList())
        }
        var historyTimeline30d by remember(selectedKey, activeDeltaPeriod, activeSubjectKey) {
            mutableStateOf<List<StudentHistoryChangeEvent>>(emptyList())
        }
        LaunchedEffect(
            selectedKey,
            deltaStoreVersion,
            activeDeltaPeriod,
            activeSubjectKey,
            subjectSummaries,
            subjectNamesById,
            userOverallAvgByPeriod,
            userSubjectWeightSums
        ) {
            val (subjectsList, timeline) = withContext(Dispatchers.Default) {
                val allSnapshots = ClassmateRatingDeltaStore.listAllSnapshots(context)
                val subjectPeriod = RatingDeltaPeriod.YEAR
                val histories = ClassmateRatingDeltaStore.collectStudentSubjectHistories(
                    context = context,
                    period = subjectPeriod,
                    studentKey = selectedKey,
                    profileId = classmate.profileId,
                    displayName = classmate.displayName
                ).ifEmpty {
                    ClassmateRatingDeltaStore.collectStudentSubjectHistories(
                        context = context,
                        period = activeDeltaPeriod,
                        studentKey = selectedKey,
                        profileId = classmate.profileId,
                        displayName = classmate.displayName
                    )
                }
                val computedSubjects = histories.mapNotNull { (subjKey, avgs) ->
                    val subjId = ClassmateRatingDeltaStore.subjectIdFromKey(subjKey)
                    val deanon = if (subjId != null && subjId > 0L) {
                        ClassmateRatingDeltaStore.deAnonymizeSubjectMultiTableFromSnapshots(
                            allSnapshots = allSnapshots,
                            subjectId = subjId,
                            studentKey = selectedKey,
                            profileId = classmate.profileId,
                            displayName = classmate.displayName,
                            period = subjectPeriod,
                            subjectSummaries = subjectSummaries,
                            subjectNamesById = subjectNamesById,
                            userOverallAvgByPeriod = userOverallAvgByPeriod,
                            fallbackCurrentAvg = avgs.lastOrNull() ?: 0.0
                        )
                    } else {
                        ClassmateRatingDeltaStore.deAnonymizeSubjectMarks(
                            historyAvgs = avgs,
                            userSubjectWeightSum = userSubjectWeightSums[subjKey] ?: 0
                        )
                    }
                    if (!deanon.isValid) return@mapNotNull null
                    val name = ClassmateRatingDeltaStore.sanitizeSubjectDisplayName(
                        subjectNamesById[subjKey],
                        fallback = "Профильный предмет"
                    )
                    name to deanon
                }.sortedBy { it.first }

                val computedTimeline = ClassmateRatingDeltaStore.extractMultiTableStudentHistoryTimeline(
                    allSnapshots = allSnapshots,
                    period = activeDeltaPeriod,
                    subjectKey = activeSubjectKey,
                    studentKey = selectedKey,
                    profileId = classmate.profileId,
                    displayName = classmate.displayName,
                    subjectSummaries = subjectSummaries,
                    subjectNamesById = subjectNamesById,
                    userOverallAvgByPeriod = userOverallAvgByPeriod,
                    maxDays = 30
                )
                computedSubjects to computedTimeline
            }
            scannedSubjectsDeanon = subjectsList
            historyTimeline30d = timeline
        }
        ClassmateRatingDeltaDetailSheet(
            classmate = classmate,
            delta = selectedDelta,
            subjectDeanon = selectedSubjectDeanon,
            scannedSubjectsDeanon = scannedSubjectsDeanon,
            historyTimeline30d = historyTimeline30d,
            userCurrentAvg = effectiveAvg,
            period = activeDeltaPeriod,
            subjectName = selectedSubjectSummary?.subject,
            activeSubjectKey = activeSubjectKey,
            subjectNamesById = subjectNamesById,
            deltaStoreVersion = deltaStoreVersion,
            comparisonDates = comparisonDates,
            myDisplayName = "${profile.lastName} ${profile.firstName}".trim(),
            totalClassDeltasCount = classmateDeltas.size,
            isScanningAllSubjects = isScanningAllSubjects,
            scanProgress = scanProgress,
            storedSubjectsCount = storedSubjectsCount,
            totalSubjectsCount = subjectSummaries.count { it.subjectId > 0L },
            scanStatusNote = scanStatusNote,
            onScanAllSubjects = triggerScanAllSubjects,
            onDeltaStoreMutated = { deltaStoreVersion += 1 },
            onOpenDiary = if (isClassmateDiaryAvailable) {
                {
                    android.util.Log.d(
                        "ClassmateDiary",
                        "Opening diary for ${classmate.displayName} pid=${classmate.personId} period=$activeDeltaPeriod"
                    )
                    selectedDeltaClassmate = null
                    selectedDiaryClassmate = classmate
                }
            } else {
                null
            },
            onStartDuel = if (!classmate.isCurrentUser) {
                {
                    haptics.tap()
                    selectedDeltaClassmate = null
                    selectedDuelClassmate = classmate
                }
            } else {
                null
            },
            onOpenAllClassDeltas = {
                selectedDeltaClassmate = null
                showClassDeltasSheet = true
            },
            onDismiss = { selectedDeltaClassmate = null }
        )
    }

    if (showArchiveDateSheet) {
        RatingArchiveDateSheet(
            selectedDateIso = selectedRatingArchiveDate,
            storedDatesAsc = storedArchiveDatesAsc,
            periodTitle = activeDeltaPeriod.title,
            subjectName = selectedSubjectSummary?.subject,
            onSelectToday = {
                haptics.tap()
                viewModel.selectRatingArchiveDate(null)
                showArchiveDateSheet = false
            },
            onSelectDate = { iso ->
                haptics.tap()
                viewModel.selectRatingArchiveDate(
                    dateIso = iso,
                    period = activeDeltaPeriod,
                    subjectId = selectedRatingSubjectId
                )
                showArchiveDateSheet = false
            },
            onDismiss = { showArchiveDateSheet = false }
        )
    }

    selectedDuelClassmate?.let { opponent ->
        val oppKey = ClassmateRatingDeltaStore.studentKey(opponent)
        val oppOverallPeer = overallRanksByKey[oppKey]
        val opponentOverallRank = oppOverallPeer?.rankPlace?.takeIf { it > 0 } ?: opponent.rankPlace
        val opponentOverallAvg = oppOverallPeer?.averageMark?.takeIf { it.isFinite() && it > 0.0 }
            ?: opponent.averageMark
        var opponentSubjectAvgs by remember(oppKey, deltaStoreVersion) {
            mutableStateOf<Map<Long, Double>>(emptyMap())
        }
        LaunchedEffect(oppKey, deltaStoreVersion) {
            opponentSubjectAvgs = withContext(Dispatchers.Default) {
                val histories = ClassmateRatingDeltaStore.collectStudentSubjectHistories(
                    context = context,
                    period = RatingDeltaPeriod.YEAR,
                    studentKey = oppKey,
                    profileId = opponent.profileId,
                    displayName = opponent.displayName
                )
                ClassmateDuelEngine.latestSubjectAvgsFromHistories(histories)
            }
        }
        val duelReport = remember(
            subjectSummaries,
            studyPeriodMode,
            showWeightedGpa,
            overallClassRank,
            overallAvg,
            opponent.displayName,
            opponentOverallRank,
            opponentOverallAvg,
            opponentSubjectAvgs
        ) {
            ClassmateDuelEngine.computeDuel(
                userSummaries = subjectSummaries,
                studyPeriodMode = studyPeriodMode,
                showWeightedGpa = showWeightedGpa,
                userOverallRank = overallClassRank,
                userOverallAvg = overallAvg,
                opponentName = opponent.displayName.ifBlank { "Одноклассник" },
                opponentOverallRank = opponentOverallRank,
                opponentOverallAvg = opponentOverallAvg,
                opponentSubjectAvgs = opponentSubjectAvgs
            )
        }
        ClassmateDuelSheet(
            report = duelReport,
            myDisplayName = "${profile.lastName} ${profile.firstName}".trim(),
            isAntiStressMode = isAntiStressMode,
            isScanningAllSubjects = isScanningAllSubjects,
            onScanAllSubjects = triggerScanAllSubjects,
            onDismiss = { selectedDuelClassmate = null }
        )
    }

    if (isClassmateDiaryAvailable) {
        selectedDiaryClassmate?.let { classmate ->
            val key = ClassmateRatingDeltaStore.studentKey(classmate)
            val overallPeer = overallRanksByKey[key]
            val diaryDisplayName = if (classmate.isCurrentUser) {
                "${profile.lastName} ${profile.firstName}".trim().ifBlank {
                    classmate.displayName.ifBlank { "Вы" }
                } + " (Вы)"
            } else {
                classmate.displayName.ifBlank { "Одноклассник" }
            }
            ClassmateDiarySheet(
                personId = classmate.personId,
                profileId = classmate.profileId,
                displayName = diaryDisplayName,
                isCurrentUser = classmate.isCurrentUser,
                overallRank = overallPeer?.rankPlace?.takeIf { it > 0 } ?: classmate.rankPlace,
                overallAvg = overallPeer?.averageMark?.takeIf { it.isFinite() && it > 0.0 }
                    ?: if (selectedRatingSubjectId == null) classmate.averageMark else 0.0,
                period = activeDeltaPeriod,
                subjectNamesById = subjectNamesByLongId,
                storeVersion = deltaStoreVersion,
                isBackfillRunning = ratingBackfillProgress.isRunning || isScanningAllSubjects,
                backfillProgress = if (ratingBackfillProgress.isRunning && ratingBackfillProgress.total > 0) {
                    ratingBackfillProgress.done to ratingBackfillProgress.total
                } else {
                    scanProgress
                },
                backfillDoneCount = ratingBackfillProgress.done,
                onRequestScanAllSubjects = triggerScanAllSubjects,
                onDismiss = { selectedDiaryClassmate = null }
            )
        }
    }
}

@Composable
private fun WeeklyRankHistoryCard(
    history: List<WeeklyRankPoint>,
    weeklyDelta: Int?,
    isAntiStressMode: Boolean,
) {
    val visiblePoints = remember(history) { history.takeLast(8) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val surfaceHighColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val textMeasurer = rememberTextMeasurer()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f)),
        colors = CardDefaults.cardColors(
            containerColor = surfaceColor
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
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
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Динамика места в рейтинге по неделям",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = onSurfaceColor
                        )
                        val subtitle = when {
                            history.isEmpty() -> "История начнёт собираться автоматически"
                            history.size == 1 -> "Записана 1 неделя • #1 наверху"
                            else -> "Недель в истории: ${history.size} • #1 наверху"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = onSurfaceVariantColor
                        )
                    }
                }

                if (weeklyDelta != null) {
                    val deltaText = when {
                        weeklyDelta > 0 -> "▲ +$weeklyDelta за неделю"
                        weeklyDelta < 0 && isAntiStressMode -> "$weeklyDelta за неделю"
                        weeklyDelta < 0 -> "▼ $weeklyDelta за неделю"
                        else -> "— 0 за неделю"
                    }
                    val deltaBg = when {
                        weeklyDelta > 0 -> ScoreGreenContainer
                        weeklyDelta < 0 && isAntiStressMode -> MaterialTheme.colorScheme.secondaryContainer
                        weeklyDelta < 0 -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    val deltaFg = when {
                        weeklyDelta > 0 -> ScoreGreen
                        weeklyDelta < 0 && isAntiStressMode -> MaterialTheme.colorScheme.onSecondaryContainer
                        weeklyDelta < 0 -> MaterialTheme.colorScheme.onErrorContainer
                        else -> onSurfaceVariantColor
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = PillShape,
                        color = deltaBg
                    ) {
                        Text(
                            text = deltaText,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = deltaFg
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (visiblePoints.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Как только загрузится ваш рейтинг класса, здесь появится еженедельный график позиций.",
                        style = MaterialTheme.typography.bodySmall,
                        color = onSurfaceVariantColor,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                val badgeTextStyle = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
                val axisTextStyle = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = onSurfaceVariantColor,
                )

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                ) {
                    val topPadding = 32.dp.toPx()
                    val bottomPadding = 26.dp.toPx()
                    val leftPadding = 34.dp.toPx()
                    val rightPadding = 20.dp.toPx()

                    val chartWidth = (size.width - leftPadding - rightPadding).coerceAtLeast(1f)
                    val chartHeight = (size.height - topPadding - bottomPadding).coerceAtLeast(1f)
                    val chartBottom = topPadding + chartHeight

                    val minRank = visiblePoints.minOf { it.rank }
                    val maxRank = visiblePoints.maxOf { it.rank }
                    val hasRange = maxRank > minRank
                    val rankSpan = (maxRank - minRank).coerceAtLeast(1)

                    // Inverted Y-axis: smaller rank (#1) is at the top (topPadding)
                    fun yForRank(rank: Int): Float {
                        if (!hasRange) return topPadding + chartHeight * 0.48f
                        val norm = (rank - minRank).toFloat() / rankSpan.toFloat()
                        return topPadding + norm * chartHeight
                    }

                    // Horizontal subtle gridlines & Y-axis rank labels (#1 at top)
                    val gridRanks = if (hasRange) {
                        val mid = (minRank + maxRank) / 2
                        listOf(minRank, mid, maxRank).distinct()
                    } else {
                        listOf(minRank)
                    }
                    gridRanks.forEach { gridRank ->
                        val gy = yForRank(gridRank)
                        drawLine(
                            color = outlineColor.copy(alpha = 0.45f),
                            start = Offset(leftPadding, gy),
                            end = Offset(size.width - rightPadding, gy),
                            strokeWidth = 1.dp.toPx()
                        )
                        val yLabel = textMeasurer.measure("#$gridRank", style = axisTextStyle)
                        drawText(
                            textLayoutResult = yLabel,
                            topLeft = Offset(
                                x = (leftPadding - yLabel.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                                y = (gy - yLabel.size.height / 2f).coerceIn(0f, size.height - yLabel.size.height)
                            )
                        )
                    }

                    val coords = visiblePoints.mapIndexed { idx, pt ->
                        val x = if (visiblePoints.size == 1) {
                            leftPadding + chartWidth / 2f
                        } else {
                            leftPadding + (idx.toFloat() / (visiblePoints.size - 1)) * chartWidth
                        }
                        Offset(x, yForRank(pt.rank))
                    }

                    if (coords.size >= 2) {
                        val linePath = Path().apply {
                            moveTo(coords.first().x, coords.first().y)
                            for (i in 0 until coords.lastIndex) {
                                val p0 = coords[i]
                                val p1 = coords[i + 1]
                                val cx = (p0.x + p1.x) / 2f
                                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                            }
                        }
                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(coords.last().x, chartBottom)
                            lineTo(coords.first().x, chartBottom)
                            close()
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    primaryColor.copy(alpha = 0.24f),
                                    primaryColor.copy(alpha = 0.0f)
                                ),
                                startY = topPadding,
                                endY = chartBottom
                            )
                        )
                        drawPath(
                            path = linePath,
                            color = primaryColor,
                            style = Stroke(
                                width = 3.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }

                    val dotRadius = 5.dp.toPx()
                    val latestDotRadius = 6.5.dp.toPx()
                    val badgePadH = 5.dp.toPx()
                    val badgePadV = 2.dp.toPx()
                    var lastXLabelRight = Float.NEGATIVE_INFINITY

                    coords.forEachIndexed { idx, offset ->
                        val pt = visiblePoints[idx]
                        val isLatest = idx == coords.lastIndex
                        val r = if (isLatest) latestDotRadius else dotRadius

                        if (isLatest) {
                            drawCircle(
                                color = primaryColor.copy(alpha = 0.2f),
                                radius = r + 4.dp.toPx(),
                                center = offset
                            )
                        }
                        drawCircle(
                            color = surfaceColor,
                            radius = r + 1.5.dp.toPx(),
                            center = offset
                        )
                        drawCircle(
                            color = if (pt.rank == 1) StarGold else primaryColor,
                            radius = r,
                            center = offset
                        )

                        // Rank badge (#5, #3, etc.) above the point
                        val badgeFg = if (isLatest) onPrimaryColor else onSurfaceColor
                        val badgeBg = if (isLatest) primaryColor else surfaceHighColor
                        val rankLayout = textMeasurer.measure(
                            text = "#${pt.rank}",
                            style = badgeTextStyle.copy(color = badgeFg)
                        )
                        val pillW = rankLayout.size.width + badgePadH * 2f
                        val pillH = rankLayout.size.height + badgePadV * 2f
                        val pillX = (offset.x - pillW / 2f).coerceIn(2f, size.width - pillW - 2f)
                        val pillY = (offset.y - r - pillH - 5.dp.toPx()).coerceAtLeast(2f)

                        drawRoundRect(
                            color = badgeBg,
                            topLeft = Offset(pillX, pillY),
                            size = Size(pillW, pillH),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                        drawText(
                            textLayoutResult = rankLayout,
                            topLeft = Offset(pillX + badgePadH, pillY + badgePadV)
                        )

                        // Week label along the bottom X-axis
                        val dateLayout = textMeasurer.measure(pt.label, style = axisTextStyle)
                        val dateX = (offset.x - dateLayout.size.width / 2f)
                            .coerceIn(leftPadding - 6.dp.toPx(), size.width - dateLayout.size.width - 2f)
                        val minGap = 4.dp.toPx()
                        if (isLatest || dateX >= lastXLabelRight + minGap) {
                            drawText(
                                textLayoutResult = dateLayout,
                                topLeft = Offset(dateX, chartBottom + 8.dp.toPx())
                            )
                            lastXLabelRight = dateX + dateLayout.size.width
                        }
                    }
                }

                if (visiblePoints.size == 1) {
                    Text(
                        text = "Первая точка (#${visiblePoints.first().rank}) сохранена за неделю ${visiblePoints.first().label} — на следующей неделе появится линия прогресса.",
                        style = MaterialTheme.typography.bodySmall,
                        color = onSurfaceVariantColor,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StarTournamentsCard(
    gamificationProfile: GamificationProfile,
    myStarLeader: StarLeaderItem?,
    totalParticipants: Int,
    isRefreshing: Boolean,
    onOpenStarQuests: () -> Unit,
    onRefreshRating: () -> Unit,
) {
    val starsBalance = gamificationProfile.coinsCount
    val starRank = myStarLeader?.rank?.takeIf { it > 0 }
    val statusHeadline = when {
        starRank != null -> "#$starRank место в звёздном турнире"
        gamificationProfile.level > 1 || starsBalance > 0 -> "Уровень ${gamificationProfile.level} • $starsBalance ★ на балансе"
        else -> "Участвуйте в звёздных турнирах МЭШ"
    }
    val statusSubtitle = when {
        starRank != null -> {
            val spent = myStarLeader.spentStars
            "Баланс: $starsBalance ★ • Потрачено: $spent ★ • Участников: $totalParticipants"
        }
        totalParticipants > 0 -> "Участников в рейтинге: $totalParticipants • Выполняйте квесты за звёзды"
        else -> "Выполняйте звёздные квесты, собирайте звёзды и открывайте награды"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(M3Cookie7Shape(7))
                        .background(StarGold),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Звёздные турниры МЭШ",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        if (starsBalance > 0) {
                            Surface(
                                shape = PillShape,
                                color = StarGoldContainer
                            ) {
                                Text(
                                    text = "$starsBalance ★",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF7A4F00)
                                )
                            }
                        }
                    }
                    Text(
                        text = statusHeadline,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Text(
                        text = statusSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenStarQuests,
                    shape = PillShape,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Звёздные квесты",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = onRefreshRating,
                    enabled = !isRefreshing,
                    shape = PillShape
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Обновить рейтинг",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Обновить",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

private fun formatShortIsoDate(iso: String): String {
    val clean = iso.substringBefore("T").trim()
    val parts = clean.split("-")
    return if (parts.size == 3) "${parts[2]}.${parts[1]}" else clean
}

@Composable
private fun ScanAllSubjectsActionCard(
    isScanning: Boolean,
    scanProgress: Pair<Int, Int>?,
    storedSubjectsCount: Int,
    totalSubjectsCount: Int,
    scanStatusNote: String?,
    onScanAllSubjects: () -> Unit
) {
    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Кросс-предметный скан класса",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val desc = when {
                        isScanning && scanProgress != null -> {
                            "Проверяем предметы: ${scanProgress.first} из ${scanProgress.second}…"
                        }
                        !scanStatusNote.isNullOrBlank() -> scanStatusNote
                        storedSubjectsCount > 0 -> {
                            "В базе снимки по $storedSubjectsCount из ${totalSubjectsCount.coerceAtLeast(storedSubjectsCount)} предметов — обновит анализ оценок"
                        }
                        else -> {
                            "Соберёт рейтинги по всем предметам в фоне для анализа состава оценок"
                        }
                    }
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isScanning && scanProgress != null && scanProgress.second > 0) {
                LinearProgressIndicator(
                    progress = { (scanProgress.first.toFloat() / scanProgress.second.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(PillShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            FilledTonalButton(
                onClick = onScanAllSubjects,
                enabled = !isScanning,
                shape = PillShape,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isScanning && scanProgress != null) {
                        "Проверка предметов (${scanProgress.first}/${scanProgress.second})…"
                    } else {
                        "Проверить все предметы"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubjectDeanonSummaryCard(
    title: String,
    deanon: SubjectMarksDeanonResult,
    isMe: Boolean
) {
    val confidenceBg = when (deanon.confidence) {
        ClassmateRatingDeltaStore.CONFIDENCE_EXACT -> ScoreGreenContainer
        ClassmateRatingDeltaStore.CONFIDENCE_HIGH -> ScoreBlueContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val confidenceFg = when (deanon.confidence) {
        ClassmateRatingDeltaStore.CONFIDENCE_EXACT -> ScoreGreen
        ClassmateRatingDeltaStore.CONFIDENCE_HIGH -> ScoreBlue
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = ExpressiveSheetCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Оценок (сумма весов N): ≈ ${deanon.estimatedWeightSum} • Допустимые N: ${deanon.feasibleNFormatted}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = if (isMe) {
                            Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.MARKS,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 8.dp
                            )
                        } else {
                            Modifier
                        }
                    )
                }
                Surface(
                    shape = PillShape,
                    color = confidenceBg
                ) {
                    Text(
                        text = deanon.confidence,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = confidenceFg
                    )
                }
            }

            // Typical composition
            Text(
                text = "Вероятный состав: ${deanon.typicalComposition}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = if (isMe) {
                    Modifier.privacyCategoryBlur(
                        category = PrivacyMaskCategory.MARKS,
                        shape = RoundedCornerShape(6.dp),
                        blurRadius = 8.dp
                    )
                } else {
                    Modifier
                }
            )

            deanon.composition?.let { comp ->
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val chips = listOf(
                        Triple("5", comp.count5, ScoreGreenContainer to ScoreGreen),
                        Triple("4", comp.count4, ScoreBlueContainer to ScoreBlue),
                        Triple("3", comp.count3, ScoreOrangeContainer to ScoreOrange),
                        Triple("2", comp.count2, ScoreRedContainer to ScoreRed)
                    )
                    chips.forEach { (grade, count, colors) ->
                        Surface(
                            shape = PillShape,
                            color = if (count > 0) colors.first else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = if (isMe) {
                                Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.MARKS,
                                    shape = PillShape,
                                    blurRadius = 8.dp
                                )
                            } else {
                                Modifier
                            }
                        ) {
                            Text(
                                text = "«$grade»: $count",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (count > 0) FontWeight.Bold else FontWeight.Medium,
                                color = if (count > 0) colors.second else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Text(
                text = "Строгие границы для N=${deanon.estimatedWeightSum}: «5» от ${deanon.minFives} до ${deanon.maxFives} • «2» от ${deanon.minTwos} до ${deanon.maxTwos} (снимков: ${deanon.snapshotsUsed})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (deanon.evidenceTables.isNotEmpty()) {
                EvidenceTablePillsRow(
                    evidenceTables = deanon.evidenceTables,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (deanon.skippedLargeGapsCount > 0 && !deanon.continuousWindowStartDate.isNullOrBlank()) {
                Text(
                    text = "Непрерывное окно с ${formatShortIsoDate(deanon.continuousWindowStartDate)} (пропуски >5 дн. исключены)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (deanon.inferredTransitionSteps.isNotEmpty()) {
                Text(
                    text = "Сужение по переходам: ${deanon.inferredTransitionSteps.joinToString(" • ")}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = ScoreGreen,
                    modifier = if (isMe) {
                        Modifier.privacyCategoryBlur(
                            category = PrivacyMaskCategory.MARKS,
                            shape = RoundedCornerShape(6.dp),
                            blurRadius = 8.dp
                        )
                    } else {
                        Modifier
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ClassmateRatingDeltasBottomSheet(
    period: RatingDeltaPeriod,
    subjectName: String?,
    comparisonDates: Pair<String, String>?,
    deltas: List<ClassmateRatingDelta>,
    currentRanks: List<AcademicClassRankItem>,
    subjectDeanonByKey: Map<String, SubjectMarksDeanonResult>,
    myDisplayName: String,
    isScanningAllSubjects: Boolean,
    scanProgress: Pair<Int, Int>?,
    storedSubjectsCount: Int,
    totalSubjectsCount: Int,
    scanStatusNote: String?,
    onScanAllSubjects: () -> Unit,
    onSelectClassmate: (AcademicClassRankItem) -> Unit,
    onSelectDelta: (ClassmateRatingDelta) -> Unit,
    onDismiss: () -> Unit
) {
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Calculate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Рассекретить оценки класса",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val metaParts = buildList {
                        add(period.title)
                        if (!subjectName.isNullOrBlank()) add(subjectName)
                        if (comparisonDates != null) {
                            add("${formatShortIsoDate(comparisonDates.first)} → ${formatShortIsoDate(comparisonDates.second)}")
                        }
                    }
                    Text(
                        text = metaParts.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Cross-subject background scan button
            ScanAllSubjectsActionCard(
                isScanning = isScanningAllSubjects,
                scanProgress = scanProgress,
                storedSubjectsCount = storedSubjectsCount,
                totalSubjectsCount = totalSubjectsCount,
                scanStatusNote = scanStatusNote,
                onScanAllSubjects = onScanAllSubjects
            )

            if (comparisonDates == null) {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Снимок за сегодня сохранён",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Рейтинг МЭШ обновляется ночью. После следующего обновления здесь появятся дельты и полученные оценки за «${period.title}», а количество и состав оценок по выбранному предмету рассчитываются уже сейчас.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (deltas.isEmpty()) {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Изменений балла не обнаружено",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "С ${formatShortIsoDate(comparisonDates.first)} по ${formatShortIsoDate(comparisonDates.second)} средний балл в периоде «${period.title}» ни у кого в классе не сдвинулся.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Text(
                    text = "Изменения оценок (${deltas.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                deltas.forEach { delta ->
                    val isNeutralDelta = kotlin.math.abs(delta.delta) < ClassmateRatingDeltaStore.DELTA_EPS
                    val isPositive = delta.delta > 0.0
                    val deltaText = when {
                        isNeutralDelta -> "≈0.00 •"
                        isPositive -> "+${String.format(Locale.US, "%.2f", delta.delta)} ↑"
                        else -> "${String.format(Locale.US, "%.2f", delta.delta)} ↓"
                    }
                    val displayName = if (delta.isCurrentUser) {
                        myDisplayName.ifBlank { delta.displayName.ifBlank { "Вы" } } + " (Вы)"
                    } else {
                        delta.displayName.ifBlank { "Одноклассник" }
                    }
                    val rowDeanon = subjectDeanonByKey[delta.studentKey]
                    val evidenceSummary = ClassmateRatingDeltaStore.formatEvidenceTablesSummary(delta.evidenceTables)
                    val attributedLabel = if (subjectName.isNullOrBlank() && delta.attributedSubjects.isNotEmpty()) {
                        delta.attributedSubjects.joinToString(", ")
                    } else {
                        null
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ExpressiveSheetCardShape)
                            .clickable { onSelectDelta(delta) },
                        shape = ExpressiveSheetCardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = if (delta.isCurrentUser) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = if (delta.isCurrentUser) {
                                            Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.NAME,
                                                shape = RoundedCornerShape(6.dp),
                                                blurRadius = 9.dp
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    val subLine = buildString {
                                        append("${String.format(Locale.US, "%.2f", delta.beforeAvg)} → ${String.format(Locale.US, "%.2f", delta.afterAvg)}")
                                        if (!attributedLabel.isNullOrBlank()) {
                                            append(" • $attributedLabel")
                                        }
                                        if (rowDeanon != null && rowDeanon.isValid) {
                                            append(" • ≈${rowDeanon.estimatedWeightSum} оц.")
                                        }
                                    }
                                    Text(
                                        text = subLine,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = if (delta.isCurrentUser) {
                                            Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = RoundedCornerShape(6.dp),
                                                blurRadius = 8.dp
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                }
                                Surface(
                                    shape = PillShape,
                                    color = when {
                                        isNeutralDelta -> ScoreBlueContainer
                                        isPositive -> ScoreGreenContainer
                                        else -> ScoreRedContainer
                                    },
                                    modifier = if (delta.isCurrentUser) {
                                        Modifier.privacyCategoryBlur(
                                            category = PrivacyMaskCategory.MARKS,
                                            shape = PillShape,
                                            blurRadius = 8.dp
                                        )
                                    } else {
                                        Modifier
                                    }
                                ) {
                                    Text(
                                        text = deltaText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            isNeutralDelta -> ScoreBlue
                                            isPositive -> ScoreGreen
                                            else -> ScoreRed
                                        }
                                    )
                                }
                            }

                            if (delta.inference.candidates.isNotEmpty()) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    delta.inference.candidates.forEachIndexed { idx, candidate ->
                                        Surface(
                                            shape = PillShape,
                                            color = if (idx == 0) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            modifier = if (delta.isCurrentUser) {
                                                Modifier.privacyCategoryBlur(
                                                    category = PrivacyMaskCategory.MARKS,
                                                    shape = PillShape,
                                                    blurRadius = 8.dp
                                                )
                                            } else {
                                                Modifier
                                            }
                                        ) {
                                            Text(
                                                text = candidate.label,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Medium,
                                                color = if (idx == 0) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            if (evidenceSummary.isNotBlank()) {
                                Text(
                                    text = "Сверка: $evidenceSummary",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Subject-level marks count & composition overview (works even from Day 1!)
            if (!subjectName.isNullOrBlank() && subjectDeanonByKey.isNotEmpty()) {
                Text(
                    text = "Количество и состав оценок: $subjectName",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                currentRanks.forEach { item ->
                    val key = ClassmateRatingDeltaStore.studentKey(item)
                    val deanon = subjectDeanonByKey[key] ?: return@forEach
                    val displayName = if (item.isCurrentUser) {
                        myDisplayName.ifBlank { item.displayName.ifBlank { "Вы" } } + " (Вы)"
                    } else {
                        item.displayName.ifBlank { "Одноклассник" }
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ExpressiveSheetCardShape)
                            .clickable { onSelectClassmate(item) },
                        shape = ExpressiveSheetCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(
                                            if (item.isCurrentUser) {
                                                Modifier.privacyCategoryBlur(
                                                    category = PrivacyMaskCategory.NAME,
                                                    shape = RoundedCornerShape(6.dp),
                                                    blurRadius = 9.dp
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                )
                                Surface(
                                    shape = PillShape,
                                    color = ScoreBlueContainer,
                                    modifier = if (item.isCurrentUser) {
                                        Modifier.privacyCategoryBlur(
                                            category = PrivacyMaskCategory.MARKS,
                                            shape = PillShape,
                                            blurRadius = 8.dp
                                        )
                                    } else {
                                        Modifier
                                    }
                                ) {
                                    Text(
                                        text = "${String.format(Locale.US, "%.2f", item.averageMark)} • ≈${deanon.estimatedWeightSum} оц.",
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ScoreBlue
                                    )
                                }
                            }
                            Text(
                                text = "${deanon.typicalComposition} (N: ${deanon.feasibleNFormatted} • ${deanon.confidence})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = if (item.isCurrentUser) {
                                    Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.MARKS,
                                        shape = RoundedCornerShape(6.dp),
                                        blurRadius = 8.dp
                                    )
                                } else {
                                    Modifier
                                }
                            )
                        }
                    }
                }
            }

            Text(
                text = ClassmateRatingDeltaStore.GENERAL_DISCLAIMER,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ClassmateRatingDeltaDetailSheet(
    classmate: AcademicClassRankItem,
    delta: ClassmateRatingDelta?,
    subjectDeanon: SubjectMarksDeanonResult?,
    scannedSubjectsDeanon: List<Pair<String, SubjectMarksDeanonResult>>,
    historyTimeline30d: List<StudentHistoryChangeEvent>,
    userCurrentAvg: Double,
    period: RatingDeltaPeriod,
    subjectName: String?,
    activeSubjectKey: String,
    subjectNamesById: Map<String, String>,
    deltaStoreVersion: Int,
    comparisonDates: Pair<String, String>?,
    myDisplayName: String,
    totalClassDeltasCount: Int,
    isScanningAllSubjects: Boolean,
    scanProgress: Pair<Int, Int>?,
    storedSubjectsCount: Int,
    totalSubjectsCount: Int,
    scanStatusNote: String?,
    onScanAllSubjects: () -> Unit,
    onDeltaStoreMutated: () -> Unit,
    onOpenDiary: (() -> Unit)?,
    onStartDuel: (() -> Unit)? = null,
    onOpenAllClassDeltas: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val studentKey = remember(classmate) { ClassmateRatingDeltaStore.studentKey(classmate) }
    val manualAnchors = remember(studentKey, deltaStoreVersion) {
        ClassmateRatingDeltaStore.getManualAnchors(context, studentKey = studentKey)
    }
    var selectedEvidenceEvent by remember(studentKey) {
        mutableStateOf<StudentHistoryChangeEvent?>(null)
    }
    val isMe = classmate.isCurrentUser
    val hasValidMark = classmate.averageMark.isFinite() && classmate.averageMark > 0.0
    val comparisonWithUser = remember(classmate.averageMark, userCurrentAvg, isMe) {
        ClassmateRatingDeltaStore.formatComparisonWithUser(
            classmateAvg = classmate.averageMark,
            userAvg = userCurrentAvg,
            isCurrentUser = isMe
        )
    }
    val titleName = if (isMe) {
        myDisplayName.ifBlank { classmate.displayName.ifBlank { "Вы" } } + " (Вы)"
    } else {
        classmate.displayName.ifBlank { "Одноклассник" }
    }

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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            val detailPodiumStyle = resolvePodiumTonalStyle(rankPlace = classmate.rankPlace, isMe = isMe)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = detailPodiumStyle.badgeBg,
                    border = detailPodiumStyle.badgeBorder?.let { BorderStroke(0.75.dp, it) },
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (classmate.rankPlace > 0) "#${classmate.rankPlace}" else "—",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.Bold,
                            color = detailPodiumStyle.badgeFg
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = if (isMe) {
                            Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.NAME,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 9.dp
                            )
                        } else {
                            Modifier
                        }
                    )
                    val subtitle = buildList {
                        add("Период: ${period.title}")
                        if (!subjectName.isNullOrBlank()) add(subjectName)
                        if (delta != null) {
                            add("${formatShortIsoDate(delta.dateBefore)} → ${formatShortIsoDate(delta.dateAfter)}")
                        } else if (comparisonDates != null) {
                            add("${formatShortIsoDate(comparisonDates.first)} → ${formatShortIsoDate(comparisonDates.second)}")
                        }
                    }.joinToString(" • ")
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1-tap «Дуэль: Я vs Одноклассник» for any non-current-user classmate
            if (onStartDuel != null) {
                FilledTonalButton(
                    onClick = onStartDuel,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Дуэль: Я vs Одноклассник",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Entry point to full Classmate Diary («Дневник одноклассника») — hidden until 2027-09-01
            if (onOpenDiary != null) {
                FilledTonalButton(
                    onClick = onOpenDiary,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isMe) "Открыть дневник (реконструкция)" else "Открыть дневник одноклассника",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Block 1: Rating Delta (before -> after) & probable marks for Year / Semester / Month
            if (delta != null) {
                val isNeutralDelta = kotlin.math.abs(delta.delta) < ClassmateRatingDeltaStore.DELTA_EPS
                val isPositive = delta.delta > 0.0
                val deltaBadgeText = when {
                    isNeutralDelta -> "≈0.00 •"
                    isPositive -> "+${String.format(Locale.US, "%.2f", delta.delta)} ↑"
                    else -> "${String.format(Locale.US, "%.2f", delta.delta)} ↓"
                }

                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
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
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Изменение балла (${period.title})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", delta.beforeAvg)} → ${String.format(Locale.US, "%.2f", delta.afterAvg)}",
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = if (isMe) {
                                        Modifier.privacyCategoryBlur(
                                            category = PrivacyMaskCategory.MARKS,
                                            shape = RoundedCornerShape(8.dp),
                                            blurRadius = 9.dp
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                if (subjectName.isNullOrBlank() && delta.attributedSubjects.isNotEmpty()) {
                                    Text(
                                        text = "Предмет: ${delta.attributedSubjects.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (delta.rankBefore > 0 && delta.rankAfter > 0 && delta.rankDelta != 0) {
                                    val rankText = if (delta.rankDelta > 0) {
                                        "Место: #${delta.rankBefore} → #${delta.rankAfter} (+${delta.rankDelta})"
                                    } else {
                                        "Место: #${delta.rankBefore} → #${delta.rankAfter} (${delta.rankDelta})"
                                    }
                                    Text(
                                        text = rankText,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = if (delta.rankDelta > 0) ScoreGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Surface(
                                shape = PillShape,
                                color = when {
                                    isNeutralDelta -> ScoreBlueContainer
                                    isPositive -> ScoreGreenContainer
                                    else -> ScoreRedContainer
                                },
                                modifier = if (isMe) {
                                    Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.MARKS,
                                        shape = PillShape,
                                        blurRadius = 8.dp
                                    )
                                } else {
                                    Modifier
                                }
                            ) {
                                Text(
                                    text = deltaBadgeText,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isNeutralDelta -> ScoreBlue
                                        isPositive -> ScoreGreen
                                        else -> ScoreRed
                                    }
                                )
                            }
                        }
                        if (delta.evidenceTables.isNotEmpty()) {
                            EvidenceTablePillsRow(
                                evidenceTables = delta.evidenceTables,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (delta.inference.candidates.isNotEmpty()) {
                    Text(
                        text = "Вероятные полученные оценки",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        delta.inference.candidates.forEachIndexed { index, candidate ->
                            Surface(
                                shape = ExpressiveSheetCardShape,
                                color = if (index == 0) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = candidate.label,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (index == 0) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            modifier = if (isMe) {
                                                Modifier.privacyCategoryBlur(
                                                    category = PrivacyMaskCategory.MARKS,
                                                    shape = RoundedCornerShape(6.dp),
                                                    blurRadius = 8.dp
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        Text(
                                            text = "Оценка при ~${candidate.estimatedPriorWeight} весах → ${String.format(Locale.US, "%.2f", candidate.predictedAfterAvg)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (index == 0) {
                                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                    Surface(
                                        shape = PillShape,
                                        color = if (candidate.isExactRound2Match) {
                                            ScoreGreenContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    ) {
                                        Text(
                                            text = if (candidate.isExactRound2Match) "Точно" else "Близко",
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (candidate.isExactRound2Match) {
                                                ScoreGreen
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

                if (delta.inference.includesUnwrittenWorkHint && !delta.inference.unwrittenWorkNote.isNullOrBlank()) {
                    Surface(
                        shape = ExpressiveSheetCardShape,
                        color = ScoreOrangeContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = ScoreOrange,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = delta.inference.unwrittenWorkNote,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = ScoreOrange
                                )
                                Text(
                                    text = "Например, вы отсутствовали в этот день, работа была у другой подгруппы, на пересдаче или по дополнительному опросу.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScoreOrange.copy(alpha = 0.88f)
                                )
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (hasValidMark) {
                                "Текущий средний балл: ${String.format(Locale.US, "%.2f", classmate.averageMark)}"
                            } else {
                                "Текущий средний балл: —"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = if (isMe) {
                                Modifier.privacyCategoryBlur(
                                    category = PrivacyMaskCategory.MARKS,
                                    shape = RoundedCornerShape(6.dp),
                                    blurRadius = 8.dp
                                )
                            } else {
                                Modifier
                            }
                        )
                        val infoText = when {
                            !hasValidMark -> {
                                "У ученика пока нет выставленных оценок в периоде «${period.title}»."
                            }
                            comparisonDates == null -> {
                                "Снимок рейтинга за сегодня сохранён. После следующего обновления МЭШ появятся изменения балла, а расчёт числа и состава оценок доступен уже ниже."
                            }
                            else -> {
                                "С ${formatShortIsoDate(comparisonDates.first)} по ${formatShortIsoDate(comparisonDates.second)} средний балл этого ученика за период «${period.title}» не изменился."
                            }
                        }
                        Text(
                            text = infoText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Compact Block: «История динамики (30 дней)» + сравнение с пользователем (#273)
            Text(
                text = "История динамики (30 дней)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Surface(
                shape = ExpressiveSheetCardShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!comparisonWithUser.isNullOrBlank()) {
                        val isAhead = comparisonWithUser.startsWith("Обгоняет")
                        val isBehind = comparisonWithUser.startsWith("Отстаёт")
                        Surface(
                            shape = PillShape,
                            color = when {
                                isAhead -> ScoreOrangeContainer
                                isBehind -> ScoreGreenContainer
                                else -> ScoreBlueContainer
                            }
                        ) {
                            Text(
                                text = comparisonWithUser,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isAhead -> ScoreOrange
                                    isBehind -> ScoreGreen
                                    else -> ScoreBlue
                                }
                            )
                        }
                    }

                    if (historyTimeline30d.isEmpty()) {
                        Text(
                            text = "Изменений за последние 30 дней пока не зафиксировано — хронология оценок накапливается автоматически с каждым обновлением рейтинга.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Нажмите на день, чтобы открыть паспорт доказательства или закрепить точную оценку",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        historyTimeline30d.take(10).forEach { ev ->
                            val isNeutralEv = ev.isNeutralConfirmed || kotlin.math.abs(ev.delta) < ClassmateRatingDeltaStore.DELTA_EPS
                            val isUp = ev.delta > 0.0
                            val evDeltaStr = when {
                                isNeutralEv -> "нейтр."
                                isUp -> "+${String.format(Locale.US, "%.2f", ev.delta)} ↑"
                                else -> "${String.format(Locale.US, "%.2f", ev.delta)} ↓"
                            }
                            val matchedAnchor = findManualAnchorForTimelineEvent(
                                ev = ev,
                                anchors = manualAnchors,
                                activeSubjectKey = activeSubjectKey,
                                subjectNamesById = subjectNamesById
                            )
                            val hasAnchor = ev.hasManualAnchor || matchedAnchor != null
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (hasAnchor) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                                } else {
                                    Color.Transparent
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedEvidenceEvent = ev }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            if (hasAnchor) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PushPin,
                                                    contentDescription = "Закреплён факт",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            Text(
                                                text = "${formatShortIsoDate(ev.dateBefore)} → ${formatShortIsoDate(ev.dateAfter)} • ${String.format(Locale.US, "%.2f", ev.beforeAvg)} → ${String.format(Locale.US, "%.2f", ev.afterAvg)}",
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = if (isMe) {
                                                    Modifier.privacyCategoryBlur(
                                                        category = PrivacyMaskCategory.MARKS,
                                                        shape = RoundedCornerShape(6.dp),
                                                        blurRadius = 8.dp
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                        }
                                        val markLine = buildString {
                                            if (!ev.attributedSubjectName.isNullOrBlank() && subjectName.isNullOrBlank()) {
                                                append("${ev.attributedSubjectName} • ")
                                            }
                                            val anchor = matchedAnchor ?: ev.manualAnchor
                                            if (anchor != null) {
                                                val weightSuffix = if (anchor.weight > 1) " ×${anchor.weight}" else ""
                                                append("Факт: ${anchor.markValue}$weightSuffix")
                                            } else {
                                                append("Вероятно: ${ev.inferredMarksSummary}")
                                            }
                                        }
                                        Text(
                                            text = markLine,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = if (isMe) {
                                                Modifier.privacyCategoryBlur(
                                                    category = PrivacyMaskCategory.MARKS,
                                                    shape = RoundedCornerShape(6.dp),
                                                    blurRadius = 8.dp
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        if (ev.evidenceTables.isNotEmpty()) {
                                            EvidenceTablePillsRow(
                                                evidenceTables = ev.evidenceTables,
                                                modifier = Modifier.padding(top = 4.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = PillShape,
                                        color = when {
                                            isNeutralEv -> ScoreBlueContainer
                                            isUp -> ScoreGreenContainer
                                            else -> ScoreRedContainer
                                        },
                                        modifier = if (isMe) {
                                            Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = PillShape,
                                                blurRadius = 8.dp
                                            )
                                        } else {
                                            Modifier
                                        }
                                    ) {
                                        Text(
                                            text = evDeltaStr,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = when {
                                                isNeutralEv -> ScoreBlue
                                                isUp -> ScoreGreen
                                                else -> ScoreRed
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ScanAllSubjectsActionCard(
                isScanning = isScanningAllSubjects,
                scanProgress = scanProgress,
                storedSubjectsCount = storedSubjectsCount,
                totalSubjectsCount = totalSubjectsCount,
                scanStatusNote = scanStatusNote,
                onScanAllSubjects = onScanAllSubjects
            )

            // Block 3: Subject marks count (N) & composition (5 / 4 / 3 / 2)
            Text(
                text = "Количество и состав оценок по предмету",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (subjectDeanon != null && subjectDeanon.isValid && hasValidMark) {
                SubjectDeanonSummaryCard(
                    title = subjectName ?: "Выбранный предмет",
                    deanon = subjectDeanon,
                    isMe = isMe
                )
            } else if (scannedSubjectsDeanon.isNotEmpty()) {
                scannedSubjectsDeanon.take(8).forEach { (subjTitle, deanon) ->
                    SubjectDeanonSummaryCard(
                        title = "$subjTitle (${String.format(Locale.US, "%.2f", deanon.latestAvg)})",
                        deanon = deanon,
                        isMe = isMe
                    )
                }
            } else {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (!hasValidMark) {
                            "Нет оценок для расчёта состава по предмету."
                        } else {
                            "Выберите конкретный предмет в фильтре рейтинга или нажмите «Проверить все предметы», чтобы вычислить число оценок (N), уровень точности и вероятный состав (5 / 4 / 3 / 2)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            Text(
                text = ClassmateRatingDeltaStore.GENERAL_DISCLAIMER,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f)
            )

            FilledTonalButton(
                onClick = onOpenAllClassDeltas,
                shape = PillShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (totalClassDeltasCount > 0) {
                        "Рассекретить весь класс ($totalClassDeltasCount изм.)"
                    } else {
                        "Открыть сводку по классу"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    selectedEvidenceEvent?.let { ev ->
        val existingAnchor = findManualAnchorForTimelineEvent(
            ev = ev,
            anchors = manualAnchors,
            activeSubjectKey = activeSubjectKey,
            subjectNamesById = subjectNamesById
        ) ?: ev.manualAnchor
        val targetSubjectKey = existingAnchor?.subjectKey ?: resolveAnchorSubjectKeyForEvent(
            ev = ev,
            activeSubjectKey = activeSubjectKey,
            subjectNamesById = subjectNamesById
        )
        EvidencePassportDialog(
            event = ev,
            subjectTitle = ev.attributedSubjectName?.takeIf { it.isNotBlank() } ?: subjectName,
            existingAnchor = existingAnchor,
            isMe = isMe,
            onSaveAnchor = { markValue, weight ->
                ClassmateRatingDeltaStore.saveManualAnchor(
                    context = context,
                    anchor = ManualMarkAnchor(
                        studentKey = studentKey,
                        subjectKey = targetSubjectKey,
                        date = ev.dateAfter,
                        markValue = markValue,
                        weight = weight,
                    )
                )
                onDeltaStoreMutated()
                selectedEvidenceEvent = null
            },
            onRemoveAnchor = existingAnchor?.let { anchor ->
                {
                    ClassmateRatingDeltaStore.removeManualAnchor(
                        context = context,
                        studentKey = anchor.studentKey,
                        subjectKey = anchor.subjectKey,
                        date = anchor.date,
                    )
                    onDeltaStoreMutated()
                    selectedEvidenceEvent = null
                }
            },
            onDismiss = { selectedEvidenceEvent = null }
        )
    }
}

private fun resolveAnchorSubjectKeyForEvent(
    ev: StudentHistoryChangeEvent,
    activeSubjectKey: String,
    subjectNamesById: Map<String, String>
): String {
    if (activeSubjectKey != ClassmateRatingDeltaStore.SUBJECT_KEY_ALL) {
        return activeSubjectKey
    }
    val attrName = ev.attributedSubjectName?.trim().orEmpty()
    if (attrName.isNotEmpty()) {
        val exactEntry = subjectNamesById.entries.firstOrNull { (k, v) ->
            k.startsWith("subj_") && v.equals(attrName, ignoreCase = true)
        } ?: subjectNamesById.entries.firstOrNull { (_, v) ->
            v.equals(attrName, ignoreCase = true)
        }
        if (exactEntry != null) {
            return if (exactEntry.key.startsWith("subj_")) {
                exactEntry.key
            } else {
                exactEntry.key.toLongOrNull()?.let { ClassmateRatingDeltaStore.subjectKeyFor(it) }
                    ?: exactEntry.key
            }
        }
    }
    return ClassmateRatingDeltaStore.SUBJECT_KEY_ALL
}

private fun findManualAnchorForTimelineEvent(
    ev: StudentHistoryChangeEvent,
    anchors: List<ManualMarkAnchor>,
    activeSubjectKey: String,
    subjectNamesById: Map<String, String>
): ManualMarkAnchor? {
    if (anchors.isEmpty()) return null
    val sameDay = anchors.filter { it.date == ev.dateAfter }
    if (sameDay.isEmpty()) return null
    val preferredSubjectKey = resolveAnchorSubjectKeyForEvent(ev, activeSubjectKey, subjectNamesById)
    return sameDay.firstOrNull { it.subjectKey == preferredSubjectKey }
        ?: sameDay.firstOrNull()
}

private fun parseInitialMarkGuess(inferredMarksSummary: String): Int {
    val firstGrade = inferredMarksSummary.firstOrNull { it in '2'..'5' }
    return firstGrade?.digitToIntOrNull() ?: 5
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvidencePassportDialog(
    event: StudentHistoryChangeEvent,
    subjectTitle: String?,
    existingAnchor: ManualMarkAnchor?,
    isMe: Boolean,
    onSaveAnchor: (markValue: Int, weight: Int) -> Unit,
    onRemoveAnchor: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var selectedMark by remember(event.dateAfter, existingAnchor) {
        mutableStateOf(existingAnchor?.markValue?.coerceIn(2, 5) ?: parseInitialMarkGuess(event.inferredMarksSummary))
    }
    var selectedWeight by remember(event.dateAfter, existingAnchor) {
        mutableStateOf(existingAnchor?.weight?.coerceIn(1, 3) ?: 1)
    }

    val isNeutral = event.isNeutralConfirmed || kotlin.math.abs(event.delta) < ClassmateRatingDeltaStore.DELTA_EPS
    val isUp = event.delta > 0.0
    val deltaText = when {
        isNeutral -> "нейтр."
        isUp -> "+${String.format(Locale.US, "%.2f", event.delta)} ↑"
        else -> "${String.format(Locale.US, "%.2f", event.delta)} ↓"
    }

    val evidenceChips = remember(event.evidenceTables, existingAnchor) {
        buildList<String> {
            event.evidenceTables.map { it.trim() }.filter { it.isNotBlank() }.distinct().forEach { add(it) }
            if (existingAnchor != null && none { it.equals("Ручной якорь", ignoreCase = true) }) {
                add("Ручной якорь")
            }
            if (isEmpty()) {
                add("Снимок рейтинга")
            }
        }
    }

    val (confidenceLabel, confidenceBg, confidenceFg) = when {
        existingAnchor != null || event.hasManualAnchor -> Triple("Закреплён факт", ScoreGreenContainer, ScoreGreen)
        evidenceChips.size >= 3 -> Triple("Высокая точность", ScoreGreenContainer, ScoreGreen)
        evidenceChips.size == 2 -> Triple("Средняя точность", ScoreBlueContainer, ScoreBlue)
        else -> Triple("Базовая оценка", ScoreOrangeContainer, ScoreOrange)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ExpressiveSheetCardShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (existingAnchor != null) Icons.Rounded.PushPin else Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "Паспорт доказательства",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            append("${formatShortIsoDate(event.dateBefore)} → ${formatShortIsoDate(event.dateAfter)}")
                            if (!subjectTitle.isNullOrBlank()) {
                                append(" • $subjectTitle")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Average before -> after + delta badge
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Средний балл",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${String.format(Locale.US, "%.2f", event.beforeAvg)} → ${String.format(Locale.US, "%.2f", event.afterAvg)}",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = if (isMe) {
                                    Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.MARKS,
                                        shape = RoundedCornerShape(6.dp),
                                        blurRadius = 8.dp
                                    )
                                } else {
                                    Modifier
                                }
                            )
                        }
                        Surface(
                            shape = PillShape,
                            color = when {
                                isNeutral -> ScoreBlueContainer
                                isUp -> ScoreGreenContainer
                                else -> ScoreRedContainer
                            }
                        ) {
                            Text(
                                text = deltaText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isNeutral -> ScoreBlue
                                    isUp -> ScoreGreen
                                    else -> ScoreRed
                                }
                            )
                        }
                    }
                }

                // Inferred marks & confidence badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (existingAnchor != null) "Закреплённая оценка" else "Вычисленные оценки",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val marksText = if (existingAnchor != null) {
                            val w = if (existingAnchor.weight > 1) " ×${existingAnchor.weight}" else ""
                            "${existingAnchor.markValue}$w (расчёт: ${event.inferredMarksSummary})"
                        } else {
                            event.inferredMarksSummary
                        }
                        Text(
                            text = marksText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Surface(
                        shape = PillShape,
                        color = confidenceBg
                    ) {
                        Text(
                            text = confidenceLabel,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = confidenceFg
                        )
                    }
                }

                // Multi-table evidence chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Источники сверки",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    EvidenceTablePillsRow(
                        evidenceTables = evidenceChips,
                        modifier = Modifier.fillMaxWidth(),
                        includeFallback = true
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Manual Fact Anchor section
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Я знаю точную оценку (закрепить факт)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    // 1-tap grade buttons: 2, 3, 4, 5
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(2, 3, 4, 5).forEach { grade ->
                            val isSelected = selectedMark == grade
                            val activeBg = when (grade) {
                                5 -> ScoreGreen
                                4 -> ScoreBlue
                                3 -> ScoreOrange
                                else -> ScoreRed
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) activeBg else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedMark = grade }
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                ) {
                                    Text(
                                        text = grade.toString(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // Weight chips: ×1, ×2, ×3
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Вес:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        listOf(1, 2, 3).forEach { weight ->
                            val isSelected = selectedWeight == weight
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedWeight = weight },
                                label = {
                                    Text(
                                        text = "×$weight",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onRemoveAnchor != null) {
                            OutlinedButton(
                                onClick = onRemoveAnchor,
                                shape = PillShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "Убрать якорь",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Button(
                            onClick = { onSaveAnchor(selectedMark, selectedWeight) },
                            shape = PillShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Закрепить",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        }
    )
}

@Composable
private fun RatingArchiveDateBar(
    selectedDateIso: String?,
    storedDatesCount: Int,
    canStepPrev: Boolean,
    canStepNext: Boolean,
    onStepPrev: () -> Unit,
    onOpenPickerSheet: () -> Unit,
    onStepNext: () -> Unit
) {
    val isArchive = selectedDateIso != null
    val centerLabel = selectedDateIso?.let { formatFullIsoDate(it) } ?: "Сегодня"

    Surface(
        shape = PillShape,
        color = if (isArchive) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 0.75.dp,
            color = if (isArchive) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.36f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(PillShape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onStepPrev,
                enabled = canStepPrev,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = "Предыдущая дата архива",
                    tint = if (canStepPrev) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                    }
                )
            }

            Surface(
                onClick = onOpenPickerSheet,
                shape = PillShape,
                color = if (isArchive) {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
                } else {
                    Color.Transparent
                },
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (isArchive) Icons.Rounded.History else Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = if (isArchive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = centerLabel,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.Bold,
                        color = if (isArchive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    if (!isArchive && storedDatesCount > 0) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = "Архив: $storedDatesCount",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = "Выбрать дату архива",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            IconButton(
                onClick = onStepNext,
                enabled = canStepNext,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Следующая дата архива",
                    tint = if (canStepNext) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RatingArchiveDateSheet(
    selectedDateIso: String?,
    storedDatesAsc: List<String>,
    periodTitle: String,
    subjectName: String?,
    onSelectToday: () -> Unit,
    onSelectDate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberExpressiveHaptics()
    var showMeshDatePicker by remember { mutableStateOf(false) }
    val monthGroups = remember(storedDatesAsc) { groupArchiveDatesByMonth(storedDatesAsc) }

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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Архив рейтингов",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val meta = buildList {
                        add(periodTitle)
                        if (!subjectName.isNullOrBlank()) add(subjectName)
                        add("Сохранённых дней: ${storedDatesAsc.size}")
                    }.joinToString(" • ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Quick Actions: Return to Today + Pick any date directly from MESH
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onSelectToday,
                    shape = PillShape,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (selectedDateIso == null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = if (selectedDateIso == null) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                ) {
                    if (selectedDateIso == null) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = "Сегодня",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        showMeshDatePicker = true
                    },
                    shape = PillShape,
                    modifier = Modifier.weight(1.35f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Выбрать дату в МЭШ",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            // Offline stored dates grouped by month
            if (monthGroups.isEmpty()) {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Локальный архив пока пуст",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Снимки сохраняются автоматически при просмотре рейтинга и выгрузке с 1 сентября. Вы также можете запросить любую прошлую дату напрямую из МЭШ кнопкой выше.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                monthGroups.forEach { group ->
                    Surface(
                        shape = ExpressiveSheetCardShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = group.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = "${group.datesDesc.size} дн.",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                group.datesDesc.forEach { iso ->
                                    val isSelected = iso == selectedDateIso
                                    Surface(
                                        onClick = { onSelectDate(iso) },
                                        shape = PillShape,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                        border = if (isSelected) {
                                            null
                                        } else {
                                            BorderStroke(
                                                0.75.dp,
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                                            )
                                        }
                                    ) {
                                        Text(
                                            text = formatShortIsoDate(iso),
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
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

    if (showMeshDatePicker) {
        val today = remember { LocalDate.now() }
        val todayEndMillis = remember(today) {
            today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() - 1L
        }
        val initialDateMillis = remember(selectedDateIso, today) {
            val parsed = selectedDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
            parsed.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialDateMillis,
            yearRange = (today.year - 2)..today.year,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayEndMillis
                override fun isSelectableYear(year: Int): Boolean = year <= today.year
            }
        )
        DatePickerDialog(
            onDismissRequest = { showMeshDatePicker = false },
            shape = ExpressiveSheetCardShape,
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedMillis = datePickerState.selectedDateMillis
                        showMeshDatePicker = false
                        if (pickedMillis != null) {
                            val pickedIso = Instant.ofEpochMilli(pickedMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .toString()
                            if (pickedIso == today.toString()) {
                                onSelectToday()
                            } else {
                                onSelectDate(pickedIso)
                            }
                        }
                    },
                    enabled = datePickerState.selectedDateMillis != null
                ) {
                    Text(
                        text = "Открыть",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showMeshDatePicker = false }) {
                    Text("Отмена")
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                title = {
                    Text(
                        text = "Запросить рейтинг из МЭШ",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 12.dp)
                    )
                }
            )
        }
    }
}
