package ru.mesh.expressive.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.AttendanceDayRecord
import ru.mesh.expressive.data.model.AttendanceSummary
import ru.mesh.expressive.data.model.EmiasRecord
import ru.mesh.expressive.data.model.PeriodScheduleItemDTO
import ru.mesh.expressive.data.model.SchoolVisitRecord
import ru.mesh.expressive.data.model.StudentProfile
import ru.mesh.expressive.feature.marks.GradeRescueAndPointsHelper
import ru.mesh.expressive.feature.marks.SubjectAbsenceStat
import ru.mesh.expressive.ui.components.ExpressiveEmptyState
import ru.mesh.expressive.ui.components.M3WavyProgressIndicator
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.DateUtils
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

enum class AttendanceFilter {
    ALL, EXCUSED, UNEXCUSED, PLANNED
}

private enum class AttendanceTimelineFilter(val title: String) {
    ALL("Все"),
    TURNSTILE("По турникету"),
    ABSENCES("Пропуски"),
    EMIAS("ЕМИАС")
}

private data class AttendanceAnalytics(
    val attendancePercent: Double,
    val isEstimatedPercent: Boolean,
    val attendedDetailLabel: String,
    val avgSchoolTimeMinutes: Int?,
    val turnstileDaysCount: Int,
    val activeEmiasCount: Int,
    val totalEmiasCount: Int
)

private val durationHoursRegex = Regex("(\\d+)\\s*ч")
private val durationMinutesRegex = Regex("(\\d+)\\s*м")
private val clockTimeRegex = Regex("^(\\d{1,2}):(\\d{2})(?::\\d{2})?$")

private fun parseClockMinutes(raw: String?): Int? {
    val clean = raw?.trim().orEmpty()
    val match = clockTimeRegex.matchEntire(clean) ?: return null
    val h = match.groupValues[1].toIntOrNull() ?: return null
    val m = match.groupValues[2].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h * 60 + m
}

private fun parseVisitDurationMinutes(visit: SchoolVisitRecord): Int? {
    val dur = visit.duration.trim()
    if (dur.isNotEmpty() && dur != "-") {
        val hMatch = durationHoursRegex.find(dur)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val mMatch = durationMinutesRegex.find(dur)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        if (hMatch > 0 || mMatch > 0) {
            return hMatch * 60 + mMatch
        }
        val colonDur = clockTimeRegex.matchEntire(dur)
        if (colonDur != null) {
            val h = colonDur.groupValues[1].toIntOrNull() ?: 0
            val m = colonDur.groupValues[2].toIntOrNull() ?: 0
            val total = h * 60 + m
            if (total > 0) return total
        }
    }
    if (!visit.isCurrentlyInSchool) {
        val inMin = parseClockMinutes(visit.timeIn)
        val outMin = parseClockMinutes(visit.timeOut)
        if (inMin != null && outMin != null && outMin > inMin) {
            return outMin - inMin
        }
    }
    return null
}

private fun formatMinutesAsHoursMinutes(totalMinutes: Int?): String {
    if (totalMinutes == null || totalMinutes <= 0) return "—"
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return when {
        h > 0 && m > 0 -> "$h ч $m мин"
        h > 0 -> "$h ч"
        else -> "$m мин"
    }
}

private fun countEstimatedSchoolWorkdays(
    periodsSchedules: List<PeriodScheduleItemDTO>,
    today: LocalDate
): Int {
    val todayIso = today.toString()
    val academicStartYear = DateUtils.getAcademicStartYear()
    val studyStartIso = "$academicStartYear-09-01"
    val workdaysFromSchedule = periodsSchedules.count { item ->
        val d = item.date.substringBefore("T").trim()
        d.isNotBlank() &&
            d >= studyStartIso &&
            d <= todayIso &&
            item.type.equals("workday", ignoreCase = true)
    }
    if (workdaysFromSchedule > 0) return workdaysFromSchedule

    val startDate = runCatching { LocalDate.parse(studyStartIso) }.getOrNull() ?: return 1
    if (today.isBefore(startDate)) return 1
    var count = 0
    var cursor = startDate
    while (!cursor.isAfter(today)) {
        if (cursor.dayOfWeek != DayOfWeek.SATURDAY && cursor.dayOfWeek != DayOfWeek.SUNDAY) {
            count++
        }
        cursor = cursor.plusDays(1)
    }
    return count.coerceAtLeast(1)
}

private fun computeAttendanceAnalytics(
    attendance: AttendanceSummary,
    periodsSchedules: List<PeriodScheduleItemDTO>
): AttendanceAnalytics {
    val groupedVisitDays: Map<String, List<SchoolVisitRecord>> = when {
        attendance.visits.isNotEmpty() -> {
            attendance.visits.groupBy { it.rawDate.ifBlank { it.date }.ifBlank { "visit" } }
        }
        else -> {
            attendance.days
                .filter { !it.isFuture && it.visits.isNotEmpty() }
                .associate { it.rawDate.ifBlank { it.dateFormatted } to it.visits }
        }
    }

    val dailyCompletedMinutes = groupedVisitDays.values.mapNotNull { dayVisits ->
        val totalMin = dayVisits.sumOf { parseVisitDurationMinutes(it) ?: 0 }
        totalMin.takeIf { it > 0 }
    }
    val avgMinutes = if (dailyCompletedMinutes.isNotEmpty()) {
        dailyCompletedMinutes.average().roundToInt()
    } else {
        null
    }

    val hasExactLessonTotals = attendance.totalLessons > 0 &&
        attendance.totalLessons > attendance.totalAbsenceLessons &&
        attendance.attendedLessons in 0..attendance.totalLessons

    val (percent, isEstimated, detailLabel) = when {
        hasExactLessonTotals -> {
            val pct = (attendance.attendedLessons.toDouble() / attendance.totalLessons.toDouble() * 100.0)
                .coerceIn(0.0, 100.0)
            Triple(pct, false, "${attendance.attendedLessons} из ${attendance.totalLessons} ур.")
        }
        attendance.totalAbsenceLessons == 0 -> {
            val label = if (groupedVisitDays.isNotEmpty()) {
                "${groupedVisitDays.size} дн. по турникету"
            } else {
                "Пропусков не зафиксировано"
            }
            Triple(100.0, false, label)
        }
        else -> {
            val workdays = countEstimatedSchoolWorkdays(periodsSchedules, LocalDate.now())
            val estTotal = maxOf(workdays * 6, attendance.totalAbsenceLessons)
            val estAttended = (estTotal - attendance.totalAbsenceLessons).coerceAtLeast(0)
            val pct = (estAttended.toDouble() / estTotal.toDouble() * 100.0).coerceIn(0.0, 100.0)
            Triple(pct, true, "≈ $estAttended из $estTotal ур.")
        }
    }

    val activeEmias = attendance.emiasCertificates.count {
        it.status.equals("Действительна", ignoreCase = true) ||
            it.status.equals("Активна", ignoreCase = true)
    }

    return AttendanceAnalytics(
        attendancePercent = percent,
        isEstimatedPercent = isEstimated,
        attendedDetailLabel = detailLabel,
        avgSchoolTimeMinutes = avgMinutes,
        turnstileDaysCount = groupedVisitDays.size,
        activeEmiasCount = activeEmias,
        totalEmiasCount = attendance.emiasCertificates.size
    )
}

private fun isDateCoveredByEmias(rawDate: String, certificates: List<EmiasRecord>): Boolean {
    if (rawDate.isBlank() || certificates.isEmpty()) return false
    val clean = rawDate.substringBefore("T").trim()
    return certificates.any { cert ->
        val start = cert.startDate.substringBefore("T").trim()
        val end = cert.endDate.substringBefore("T").trim()
        start.isNotBlank() && end.isNotBlank() && clean in start..end
    }
}

private fun buildAttendanceReportText(
    profile: StudentProfile,
    attendance: AttendanceSummary,
    analytics: AttendanceAnalytics,
    timelineDays: List<AttendanceDayRecord>
): String = buildString {
    val fullName = listOf(profile.lastName, profile.firstName)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    appendLine("Отчёт о посещаемости (${DateUtils.getAcademicYearLabel()})")
    if (fullName.isNotBlank()) {
        val classPart = profile.className.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()
        appendLine("Ученик: $fullName$classPart")
    }
    val pctStr = String.format(Locale.US, "%.1f%%", analytics.attendancePercent)
    val estNote = if (analytics.isEstimatedPercent) " (оценка)" else ""
    appendLine("Посещаемость: $pctStr$estNote • ${analytics.attendedDetailLabel}")
    appendLine(
        "Среднее время в школе: ${formatMinutesAsHoursMinutes(analytics.avgSchoolTimeMinutes)}" +
            if (analytics.turnstileDaysCount > 0) " (${analytics.turnstileDaysCount} дн. по турникету)" else ""
    )
    appendLine(
        "Пропуски уроков: всего ${attendance.totalAbsenceLessons} " +
            "(уваж.: ${attendance.excusedAbsences}, без увед.: ${attendance.unexcusedAbsences}, " +
            "по болезни: ${attendance.illnessAbsences}, запланир. дн.: ${attendance.plannedAbsencesCount})"
    )
    if (attendance.emiasCertificates.isNotEmpty()) {
        appendLine("Справки ЕМИАС (${attendance.emiasCertificates.size}):")
        attendance.emiasCertificates.forEach { cert ->
            appendLine("• ${cert.certificateNumber}: ${cert.startDate} – ${cert.endDate} [${cert.status}]")
        }
    }
    val recentDays = timelineDays.take(10)
    if (recentDays.isNotEmpty()) {
        appendLine("Хроника (последние ${recentDays.size} дн.):")
        recentDays.forEach { day ->
            val visitSummary = if (day.visits.isNotEmpty()) {
                day.visits.joinToString("; ") { v ->
                    val dur = v.duration.takeIf { it.isNotBlank() && it != "-" }?.let { " ($it)" }.orEmpty()
                    "${v.timeIn}–${v.timeOut}$dur"
                }
            } else null
            val missedSummary = when {
                day.hasIllness -> "Болезнь (ЕМИАС), ур.: ${day.missedLessons.size}"
                day.plannedAbsence != null -> "Запланир. пропуск (${day.plannedAbsence.lessonsCount} ур.)"
                day.missedLessons.isNotEmpty() -> "Пропуск ${day.missedLessons.size} ур."
                else -> null
            }
            val details = listOfNotNull(visitSummary, missedSummary).joinToString(" | ").ifBlank { "Нет деталей" }
            appendLine("• ${day.dateFormatted} (${day.dayOfWeek}): $details")
        }
    }
}.trimEnd()

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AttendanceScreen(viewModel: MeshMainViewModel) {
    val attendance by viewModel.attendance.collectAsState()
    val periodsSchedules by viewModel.periodsSchedules.collectAsState()
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val profile by viewModel.studentProfile.collectAsState()
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        VibeAdvancedSettingsStore.load(context)
    }

    val allScheduleLessons = remember(weekSchedule) {
        weekSchedule.values.flatten()
    }
    val subjectAbsenceStats = remember(allScheduleLessons, attendance, advSettings.attendanceWarningPercent) {
        GradeRescueAndPointsHelper.computeSubjectAbsenceStats(
            lessons = allScheduleLessons,
            attendance = attendance,
            warningPercent = advSettings.attendanceWarningPercent,
        )
    }

    var showPlannedSheet by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf(AttendanceFilter.ALL) }
    var timelineFilter by remember { mutableStateOf(AttendanceTimelineFilter.ALL) }

    // Если days пуст, но есть проходы по турникету (например, в демо-режиме), строим дневные карточки из visits
    val effectiveDays = remember(attendance.days, attendance.visits) {
        if (attendance.days.isNotEmpty()) {
            attendance.days
        } else if (attendance.visits.isNotEmpty()) {
            attendance.visits
                .groupBy { it.rawDate.ifBlank { it.date } }
                .map { (key, dayVisits) ->
                    AttendanceDayRecord(
                        rawDate = dayVisits.firstOrNull()?.rawDate.orEmpty().ifBlank { key },
                        dateFormatted = dayVisits.firstOrNull()?.date.orEmpty().ifBlank { key },
                        dayOfWeek = "Турникет",
                        isToday = dayVisits.any { it.date.startsWith("Сегодня", ignoreCase = true) },
                        visits = dayVisits
                    )
                }
        } else {
            emptyList()
        }
    }

    val analytics = remember(attendance, periodsSchedules) {
        computeAttendanceAnalytics(attendance, periodsSchedules)
    }

    val filteredDays = remember(effectiveDays, attendance.emiasCertificates, activeFilter, timelineFilter) {
        val afterAbsenceSubfilter = when (activeFilter) {
            AttendanceFilter.ALL -> effectiveDays
            AttendanceFilter.EXCUSED -> effectiveDays.mapNotNull { day ->
                val matching = day.missedLessons.filter { it.isExcused && !it.isPlanned }
                when {
                    matching.isNotEmpty() -> day.copy(missedLessons = matching)
                    day.hasIllness || (day.missedLessons.isNotEmpty() && day.isExcused) -> day
                    else -> null
                }
            }
            AttendanceFilter.UNEXCUSED -> effectiveDays.mapNotNull { day ->
                val matching = day.missedLessons.filter { !it.isExcused && !it.isPlanned }
                if (matching.isNotEmpty()) day.copy(missedLessons = matching) else null
            }
            AttendanceFilter.PLANNED -> effectiveDays.mapNotNull { day ->
                val matching = day.missedLessons.filter { it.isPlanned }
                when {
                    matching.isNotEmpty() -> day.copy(missedLessons = matching)
                    day.plannedAbsence != null -> day
                    else -> null
                }
            }
        }

        when (timelineFilter) {
            AttendanceTimelineFilter.ALL -> afterAbsenceSubfilter
            AttendanceTimelineFilter.TURNSTILE -> afterAbsenceSubfilter.filter { it.visits.isNotEmpty() }
            AttendanceTimelineFilter.ABSENCES -> afterAbsenceSubfilter.filter {
                it.missedLessons.isNotEmpty() || it.plannedAbsence != null
            }
            AttendanceTimelineFilter.EMIAS -> afterAbsenceSubfilter.filter { day ->
                day.hasIllness || isDateCoveredByEmias(day.rawDate, attendance.emiasCertificates)
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 104.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    ) {
        // 0. Summary KPI Card: % посещаемости, среднее время в школе, пропуски и ЕМИАС + Копировать отчёт
        item {
            val pctColor = when {
                analytics.attendancePercent >= 90.0 -> ScoreGreen
                analytics.attendancePercent >= 75.0 -> ScoreOrange
                else -> ScoreRed
            }
            val pctBgColor = when {
                analytics.attendancePercent >= 90.0 -> ScoreGreenContainer
                analytics.attendancePercent >= 75.0 -> ScoreOrangeContainer
                else -> ScoreRedContainer
            }
            val pctLabel = when {
                analytics.attendancePercent >= 95.0 -> "Отличная"
                analytics.attendancePercent >= 85.0 -> "Хорошая"
                analytics.attendancePercent >= 75.0 -> "Средняя"
                else -> "Низкая"
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .cardBackdropBlur(ExpressiveHeroShape),
                shape = ExpressiveHeroShape,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Сводка посещаемости",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = DateUtils.getAcademicYearLabel(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                val report = buildAttendanceReportText(
                                    profile = profile,
                                    attendance = attendance,
                                    analytics = analytics,
                                    timelineDays = effectiveDays
                                )
                                clipboardManager.setText(AnnotatedString(report))
                                Toast.makeText(
                                    context,
                                    "Отчёт о посещаемости скопирован",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Копировать отчёт",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.1f%%", analytics.attendancePercent),
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold,
                                color = pctColor
                            )
                            Surface(
                                shape = PillShape,
                                color = pctBgColor,
                                modifier = Modifier.padding(bottom = 4.dp)
                            ) {
                                Text(
                                    text = pctLabel,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = pctColor
                                )
                            }
                        }

                        Text(
                            text = analytics.attendedDetailLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    M3WavyProgressIndicator(
                        progress = (analytics.attendancePercent / 100.0).toFloat(),
                        color = pctColor,
                        trackColor = pctColor.copy(alpha = 0.22f)
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AttendanceKpiTile(
                            label = "В школе (сред.)",
                            value = formatMinutesAsHoursMinutes(analytics.avgSchoolTimeMinutes),
                            sublabel = if (analytics.turnstileDaysCount > 0) {
                                "${analytics.turnstileDaysCount} дн. турникет"
                            } else {
                                "Нет данных"
                            },
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        AttendanceKpiTile(
                            label = "Пропуски",
                            value = "${attendance.totalAbsenceLessons} ур.",
                            sublabel = "болезнь: ${attendance.illnessAbsences} ур.",
                            containerColor = if (attendance.unexcusedAbsences > 0) {
                                ScoreRedContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            accentColor = if (attendance.unexcusedAbsences > 0) {
                                ScoreRed
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f)
                        )
                        AttendanceKpiTile(
                            label = "ЕМИАС",
                            value = "${analytics.totalEmiasCount} спр.",
                            sublabel = if (analytics.activeEmiasCount > 0) {
                                "активных: ${analytics.activeEmiasCount}"
                            } else {
                                "закрытых: ${analytics.totalEmiasCount}"
                            },
                            containerColor = if (analytics.activeEmiasCount > 0) {
                                ScoreGreenContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            accentColor = if (analytics.activeEmiasCount > 0) {
                                ScoreGreen
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 1. Запланированные пропуски (Hero Card)
        if (attendance.plannedAbsences.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cardBackdropBlur(ExpressiveHeroShape)
                        .clip(ExpressiveHeroShape)
                        .clickable { showPlannedSheet = true },
                    shape = ExpressiveHeroShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.EventBusy,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            Column {
                                Text(
                                    text = "Запланированные пропуски",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                val count = attendance.plannedAbsences.size
                                val countText = when {
                                    count % 10 == 1 && count % 100 != 11 -> "$count пропуск на согласовании"
                                    count % 10 in 2..4 && (count % 100 < 10 || count % 100 >= 20) -> "$count пропуска на согласовании"
                                    else -> "$count пропусков на согласовании"
                                }
                                Text(
                                    text = countText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "${attendance.plannedAbsences.size}",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }
        }

        // 2. Статистика посещаемости (Честные факты)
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
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Статистика пропусков",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = DateUtils.getAcademicYearLabel(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AttendanceStatChip(
                            title = "Всего",
                            count = "${attendance.totalAbsenceLessons} ур.",
                            color = if (attendance.totalAbsenceLessons > 0) MaterialTheme.colorScheme.primary else ScoreGreen,
                            bgColor = if (attendance.totalAbsenceLessons > 0) MaterialTheme.colorScheme.primaryContainer else ScoreGreenContainer,
                            isSelected = activeFilter == AttendanceFilter.ALL && timelineFilter != AttendanceTimelineFilter.TURNSTILE,
                            onClick = {
                                activeFilter = AttendanceFilter.ALL
                                if (timelineFilter == AttendanceTimelineFilter.TURNSTILE || timelineFilter == AttendanceTimelineFilter.EMIAS) {
                                    timelineFilter = AttendanceTimelineFilter.ALL
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        AttendanceStatChip(
                            title = "Уваж.",
                            count = "${attendance.excusedAbsences} ур.",
                            color = ScoreGreen,
                            bgColor = ScoreGreenContainer,
                            isSelected = activeFilter == AttendanceFilter.EXCUSED,
                            onClick = {
                                if (activeFilter == AttendanceFilter.EXCUSED) {
                                    activeFilter = AttendanceFilter.ALL
                                    timelineFilter = AttendanceTimelineFilter.ALL
                                } else {
                                    activeFilter = AttendanceFilter.EXCUSED
                                    timelineFilter = AttendanceTimelineFilter.ABSENCES
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        AttendanceStatChip(
                            title = "Без увед.",
                            count = "${attendance.unexcusedAbsences} ур.",
                            color = if (attendance.unexcusedAbsences > 0) ScoreRed else MaterialTheme.colorScheme.onSurfaceVariant,
                            bgColor = if (attendance.unexcusedAbsences > 0) ScoreRedContainer else MaterialTheme.colorScheme.surfaceVariant,
                            isSelected = activeFilter == AttendanceFilter.UNEXCUSED,
                            onClick = {
                                if (activeFilter == AttendanceFilter.UNEXCUSED) {
                                    activeFilter = AttendanceFilter.ALL
                                    timelineFilter = AttendanceTimelineFilter.ALL
                                } else {
                                    activeFilter = AttendanceFilter.UNEXCUSED
                                    timelineFilter = AttendanceTimelineFilter.ABSENCES
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        AttendanceStatChip(
                            title = "Запланир.",
                            count = "${attendance.plannedAbsencesCount} дн.",
                            color = ScoreOrange,
                            bgColor = ScoreOrangeContainer,
                            isSelected = activeFilter == AttendanceFilter.PLANNED,
                            onClick = {
                                if (activeFilter == AttendanceFilter.PLANNED) {
                                    activeFilter = AttendanceFilter.ALL
                                    timelineFilter = AttendanceTimelineFilter.ALL
                                } else {
                                    activeFilter = AttendanceFilter.PLANNED
                                    timelineFilter = AttendanceTimelineFilter.ABSENCES
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 2.25. Риск пропусков по предметам (#10)
        item {
            SubjectAbsenceRiskCard(
                stats = subjectAbsenceStats,
                warningPercent = advSettings.attendanceWarningPercent,
                onSelectWarningPercent = { pct ->
                    VibeAdvancedSettingsStore.update(context) { cur ->
                        cur.copy(attendanceWarningPercent = pct)
                    }
                },
            )
        }

        // 2.5 FilterChips: Все / По турникету / Пропуски / ЕМИАС
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(AttendanceTimelineFilter.entries) { filter ->
                    val isSelected = timelineFilter == filter
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            timelineFilter = filter
                            if (filter != AttendanceTimelineFilter.ABSENCES) {
                                activeFilter = AttendanceFilter.ALL
                            }
                        },
                        leadingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
                        label = {
                            Text(
                                text = filter.title,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        shape = PillShape
                    )
                }
            }
        }

        // 3. Справки и освобождения ЕМИАС (при выборе "Все" или "ЕМИАС")
        val showEmiasSection = timelineFilter == AttendanceTimelineFilter.ALL ||
            timelineFilter == AttendanceTimelineFilter.EMIAS
        if (showEmiasSection && (attendance.emiasCertificates.isNotEmpty() || timelineFilter == AttendanceTimelineFilter.EMIAS)) {
            item {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Справки ЕМИАС",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (attendance.emiasCertificates.isEmpty()) {
                item {
                    ExpressiveEmptyState(
                        title = "Справок ЕМИАС нет",
                        subtitle = "Медицинские справки и освобождения от физкультуры появятся здесь",
                        icon = Icons.Rounded.LocalHospital
                    )
                }
            } else {
                items(attendance.emiasCertificates) { cert ->
                    EmiasCertificateCard(cert)
                }
            }
        }

        // 4. Хроника посещаемости по дням (Merged Daily Timeline)
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Хроника по дням",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (filteredDays.isNotEmpty()) {
                    Text(
                        text = "${filteredDays.size} дн.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (filteredDays.isEmpty()) {
            item {
                val emptySubtitle = when {
                    activeFilter == AttendanceFilter.EXCUSED -> "Пропусков по уважительной причине не найдено"
                    activeFilter == AttendanceFilter.UNEXCUSED -> "Пропусков без уважительной причины не найдено"
                    activeFilter == AttendanceFilter.PLANNED -> "Запланированных пропусков не найдено"
                    timelineFilter == AttendanceTimelineFilter.TURNSTILE -> "Проходов через турникеты «Москвёнок» пока не зафиксировано"
                    timelineFilter == AttendanceTimelineFilter.ABSENCES -> "Записей о пропусках уроков не найдено"
                    timelineFilter == AttendanceTimelineFilter.EMIAS -> "Дней посещения поликлиники / болезни ЕМИАС не найдено"
                    else -> "Информация от турникетов «Москвёнок» и пропуски уроков появятся здесь"
                }
                ExpressiveEmptyState(
                    title = "Нет записей",
                    subtitle = emptySubtitle,
                    icon = Icons.Rounded.Schedule
                )
            }
        } else {
            items(filteredDays) { dayRecord ->
                DailyAttendanceTimelineCard(record = dayRecord)
            }
        }
    }

    // BottomSheet детального просмотра запланированных пропусков
    if (showPlannedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPlannedSheet = false },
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.EventBusy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Запланированные пропуски",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Уведомления об отсутствии на уроках",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    attendance.plannedAbsences.forEachIndexed { idx, planned ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = expressiveSheetSegmentShape(idx, attendance.plannedAbsences.size),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = planned.dateFormatted,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = planned.lessonsCountFormatted,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    Surface(
                                        shape = PillShape,
                                        color = ScoreOrangeContainer
                                    ) {
                                        Text(
                                            text = "Согласован",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = ScoreOrange
                                        )
                                    }
                                }

                                if (planned.description.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    ru.mesh.expressive.ui.components.LinkifiedText(
                                        text = planned.description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                if (planned.lessons.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    planned.lessons.forEach { l ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 2.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = l.subjectName,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium
                                            )
                                            if (l.timeStr.isNotBlank()) {
                                                Text(
                                                    text = l.timeStr,
                                                    style = MaterialTheme.typography.labelSmall,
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
            }
        }
    }
}

@Composable
private fun AttendanceKpiTile(
    label: String,
    value: String,
    sublabel: String,
    containerColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = sublabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun DailyAttendanceTimelineCard(record: AttendanceDayRecord) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row: Date + Badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = record.dateFormatted,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = PillShape,
                        color = if (record.isToday) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = record.dayOfWeek,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (record.isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Badges
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (record.plannedAbsence != null) {
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "ЗАПЛАНИРОВАННЫЙ ПРОПУСК  ${record.plannedAbsence.lessonsCount}",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else if (record.hasIllness) {
                        Surface(
                            shape = PillShape,
                            color = ScoreGreenContainer
                        ) {
                            Text(
                                text = "БОЛЕЗНЬ (ЕМИАС)",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = ScoreGreen
                            )
                        }
                    } else if (record.missedLessons.isNotEmpty()) {
                        Surface(
                            shape = PillShape,
                            color = if (record.isExcused) MaterialTheme.colorScheme.surfaceVariant else ScoreRedContainer
                        ) {
                            Text(
                                text = "ПРОПУСК: ${record.missedLessons.size}",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (record.isExcused) MaterialTheme.colorScheme.onSurfaceVariant else ScoreRed
                            )
                        }
                    }
                }
            }

            // Turnstiles (Moskvenok)
            if (record.visits.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    record.visits.forEach { visit ->
                        MoskvenokTurnstileRow(visit = visit)
                    }
                }
            }

            // Missed Lessons / Absence Reasons
            if (record.missedLessons.isNotEmpty() || record.plannedAbsence != null) {
                Spacer(modifier = Modifier.height(12.dp))

                // Description callout if present
                val desc = record.plannedAbsence?.description?.takeIf { it.isNotBlank() }
                    ?: record.missedLessons.mapNotNull { it.description.takeIf { d -> d.isNotBlank() } }.firstOrNull()
                if (!desc.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .padding(top = 2.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Lessons details list
                record.missedLessons.forEach { lesson ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = lesson.subjectName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (lesson.timeStr.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = lesson.timeStr,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                if (lesson.theme.isNotBlank()) {
                                    Text(
                                        text = lesson.theme,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }

                            Surface(
                                shape = PillShape,
                                color = if (lesson.isPlanned) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else if (lesson.isExcused) {
                                    ScoreGreenContainer
                                } else {
                                    ScoreRedContainer
                                }
                            ) {
                                Text(
                                    text = if (lesson.isPlanned) "Запланирован" else lesson.reason,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (lesson.isPlanned) {
                                        MaterialTheme.colorScheme.primary
                                    } else if (lesson.isExcused) {
                                        ScoreGreen
                                    } else {
                                        ScoreRed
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

@Composable
fun MoskvenokTurnstileRow(visit: SchoolVisitRecord) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Time In
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ScoreGreenContainer.copy(alpha = 0.6f),
            modifier = Modifier.weight(1f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Login,
                    contentDescription = null,
                    tint = ScoreGreen,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column {
                    Text(
                        text = "Вход",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        color = ScoreGreen
                    )
                    Text(
                        text = visit.timeIn,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = ScoreGreen
                    )
                }
            }
        }

        // Time In School / Duration
        if (visit.duration.isNotEmpty() && visit.duration != "-") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Column {
                        Text(
                            text = "В школе",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = visit.duration,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Time Out
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (visit.isCurrentlyInSchool) {
                ScoreGreenContainer.copy(alpha = 0.3f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier.weight(1f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = null,
                    tint = if (visit.isCurrentlyInSchool) ScoreGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column {
                    Text(
                        text = "Выход",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = visit.timeOut,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (visit.isCurrentlyInSchool) ScoreGreen else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun EmiasCertificateCard(cert: EmiasRecord) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.LocalHospital,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = cert.certificateNumber,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Surface(
                    shape = PillShape,
                    color = if (cert.status == "Действительна" || cert.status == "Активна") ScoreGreenContainer else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = cert.status,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (cert.status == "Действительна" || cert.status == "Активна") ScoreGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Диагноз: ${cert.diagnosis}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Период: ${cert.startDate} – ${cert.endDate} • ${cert.clinicName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Освобождение от физкультуры: ${cert.physicalCultureExemptionUntil}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun AttendanceStatChip(
    title: String,
    count: String,
    color: Color,
    bgColor: Color,
    isSelected: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = PillShape,
        color = bgColor,
        border = if (isSelected) BorderStroke(1.5.dp, color) else null,
        modifier = modifier
            .clip(PillShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = color,
                maxLines = 1
            )
            Text(
                text = count,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubjectAbsenceRiskCard(
    stats: List<SubjectAbsenceStat>,
    warningPercent: Int,
    onSelectWarningPercent: (Int) -> Unit,
) {
    val warningCount = remember(stats) { stats.count { it.isWarning } }
    var expanded by remember(warningCount > 0) { mutableStateOf(warningCount > 0 || stats.size in 1..4) }
    var showAll by remember { mutableStateOf(false) }
    val thresholds = remember { listOf(10, 15, 20, 25, 30) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = if (warningCount > 0) {
            BorderStroke(1.dp, ScoreRed.copy(alpha = 0.35f))
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = if (warningCount > 0) ScoreRed else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Риск пропусков по предметам",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = when {
                                stats.isEmpty() -> "Пропусков по предметам нет • порог $warningPercent%"
                                warningCount > 0 -> "Превышен порог $warningPercent% по $warningCount предм."
                                else -> "Все ${stats.size} предм. в пределах порога $warningPercent%"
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
                        color = if (warningCount > 0) ScoreRedContainer else MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = if (warningCount > 0) "Риск: $warningCount" else "≤ $warningPercent%",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (warningCount > 0) ScoreRed else MaterialTheme.colorScheme.onSurfaceVariant,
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
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Порог предупреждения:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        thresholds.forEach { pct ->
                            FilterChip(
                                selected = warningPercent == pct,
                                onClick = { onSelectWarningPercent(pct) },
                                label = { Text("$pct%", maxLines = 1, softWrap = false) },
                                shape = PillShape,
                            )
                        }
                    }

                    if (stats.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ScoreGreenContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Пропусков по отдельным предметам не зафиксировано — риск отсутствует.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoreGreen,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    } else {
                        val visibleStats = if (showAll) stats else stats.take(6)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            visibleStats.forEach { stat ->
                                val barColor = when {
                                    stat.isWarning -> ScoreRed
                                    stat.absencePercent >= warningPercent * 0.7 -> ScoreOrange
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                val pctBg = when {
                                    stat.isWarning -> ScoreRedContainer
                                    stat.absencePercent >= warningPercent * 0.7 -> ScoreOrangeContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                }
                                val totalPrefix = if (stat.isEstimatedTotal) "≈" else ""
                                val unexcusedSuffix = if (stat.unexcusedMissed > 0) {
                                    " • без увед.: ${stat.unexcusedMissed}"
                                } else {
                                    ""
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp),
                                            ) {
                                                Text(
                                                    text = stat.subject,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = "Пропущено ${stat.missedLessons} из $totalPrefix${stat.totalLessons} ур.$unexcusedSuffix",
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
                                                if (stat.isWarning) {
                                                    Surface(
                                                        shape = PillShape,
                                                        color = ScoreRed,
                                                    ) {
                                                        Text(
                                                            text = "Риск",
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = Color.White,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                        )
                                                    }
                                                }
                                                Surface(
                                                    shape = PillShape,
                                                    color = pctBg,
                                                ) {
                                                    Text(
                                                        text = String.format(Locale.US, "%.0f%%", stat.absencePercent),
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = barColor,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                        LinearProgressIndicator(
                                            progress = { (stat.absencePercent / 100.0).toFloat().coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(CircleShape),
                                            color = barColor,
                                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        if (stats.size > 6) {
                            TextButton(
                                onClick = { showAll = !showAll },
                                shape = PillShape,
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text(
                                    text = if (showAll) "Свернуть" else "Показать все (${stats.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
