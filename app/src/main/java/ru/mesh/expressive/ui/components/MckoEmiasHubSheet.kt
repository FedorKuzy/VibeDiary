package ru.mesh.expressive.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.model.AttendanceDayRecord
import ru.mesh.expressive.data.model.AttendanceSummary
import ru.mesh.expressive.data.model.EgeOgeExamDTO
import ru.mesh.expressive.data.model.EmiasRecord
import ru.mesh.expressive.data.model.GovExamItem
import ru.mesh.expressive.data.model.PlannedAbsenceItem
import ru.mesh.expressive.data.model.PortfolioDiagnosticItem
import ru.mesh.expressive.ui.theme.ExpressiveBadgeShape
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import kotlin.math.roundToInt

private enum class MckoEmiasTab(val label: String) {
    MCKO("МЦКО / Диагностики"),
    EMIAS("ЕМИАС / Справки"),
}

/**
 * Единый хаб школьных сервисов: «Диагностики МЦКО и ЕМИАС».
 * Использует уже загруженные в [MeshMainViewModel] данные МЭШ без лишних сетевых запросов.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MckoEmiasHubSheet(
    viewModel: MeshMainViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val diagnostics by viewModel.portfolioDiagnostics.collectAsState()
    val govExams by viewModel.govExams.collectAsState()
    val egeOgeExams by viewModel.egeOgeExams.collectAsState()
    val attendance by viewModel.attendance.collectAsState()
    val collegeAttestations by viewModel.collegeAttestations.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()

    var selectedTab by remember { mutableStateOf(MckoEmiasTab.MCKO) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Заголовок листа
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(46.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (selectedTab == MckoEmiasTab.MCKO) {
                                Icons.Rounded.Assessment
                            } else {
                                Icons.Rounded.MedicalServices
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Диагностики МЦКО и ЕМИАС",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Независимые работы, аттестация и медицинские справки",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            M3ConnectedButtonGroup(
                items = MckoEmiasTab.entries,
                selectedItem = selectedTab,
                onItemSelected = { selectedTab = it },
                label = { it.label },
                showCheckmark = true,
                scrollable = false,
                modifier = Modifier.fillMaxWidth(),
            )

            when (selectedTab) {
                MckoEmiasTab.MCKO -> {
                    MckoDiagnosticsTabContent(
                        diagnostics = diagnostics,
                        govExams = govExams,
                        egeOgeExams = egeOgeExams,
                        collegeAttestationCount = collegeAttestations.size,
                        isRefreshing = isRefreshing,
                        onRefresh = { viewModel.refreshData() },
                    )
                }

                MckoEmiasTab.EMIAS -> {
                    EmiasCertificatesTabContent(
                        attendance = attendance,
                        isRefreshing = isRefreshing,
                        onRefresh = { viewModel.refreshData() },
                    )
                }
            }
        }
    }
}

@Composable
private fun MckoDiagnosticsTabContent(
    diagnostics: List<PortfolioDiagnosticItem>,
    govExams: List<GovExamItem>,
    egeOgeExams: List<EgeOgeExamDTO>,
    collegeAttestationCount: Int,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val hasAnyData = diagnostics.isNotEmpty() ||
        govExams.isNotEmpty() ||
        egeOgeExams.isNotEmpty() ||
        collegeAttestationCount > 0

    if (!hasAnyData) {
        HubEmptyStateCard(
            icon = Icons.Rounded.Assessment,
            title = "Диагностик МЦКО пока нет",
            description = "Когда в МЭШ появятся результаты независимых диагностик МЦКО, пробных работ или ГИА, они автоматически отобразятся в этом разделе.",
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
        )
        return
    }

    // Сводные счётчики
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HubStatPill(
            label = "МЦКО",
            value = diagnostics.size.toString(),
            modifier = Modifier.weight(1f),
        )
        HubStatPill(
            label = "ГИА / ОГЭ / ЕГЭ",
            value = (govExams.size + egeOgeExams.size).toString(),
            modifier = Modifier.weight(1f),
        )
        if (collegeAttestationCount > 0) {
            HubStatPill(
                label = "Аттестации",
                value = collegeAttestationCount.toString(),
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (diagnostics.isNotEmpty()) {
        HubSectionTitle(title = "Независимые диагностики МЦКО")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            diagnostics.forEach { item ->
                DiagnosticItemCard(item = item)
            }
        }
    }

    if (govExams.isNotEmpty()) {
        HubSectionTitle(title = "Результаты ГИА, ОГЭ и ЕГЭ")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            govExams.forEach { exam ->
                GovExamCard(exam = exam)
            }
        }
    }

    if (egeOgeExams.isNotEmpty()) {
        HubSectionTitle(title = "Экзамены и тренировочные материалы")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            egeOgeExams.forEach { exam ->
                Surface(
                    shape = ExpressiveCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.School,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = exam.examName.ifBlank { "Экзамен" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val subtitle = listOfNotNull(
                                exam.levelName?.takeIf { it.isNotBlank() },
                                exam.tasks?.size?.takeIf { it > 0 }?.let { "Заданий: $it" },
                            ).joinToString(" · ")
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (exam.examRequired == true) {
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = "Обязательный",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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
private fun DiagnosticItemCard(item: PortfolioDiagnosticItem) {
    val pctClamped = item.percent.coerceIn(0.0, 100.0)
    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.subject.ifBlank { "Диагностика МЦКО" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (item.learningYear.isNotBlank()) {
                        Text(
                            text = "Учебный год: ${item.learningYear}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (item.level.isNotBlank()) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = item.level,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Результат: ${item.resultMark} из ${item.maxResult.roundToInt()}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${pctClamped.roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            LinearProgressIndicator(
                progress = { (pctClamped / 100.0).toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(PillShape),
                strokeCap = StrokeCap.Round,
            )

            val ranks = buildList {
                item.classPlace?.let { add("Класс: #$it") }
                item.schoolPlace?.let { add("Школа: #$it") }
                item.regionPlace?.let { add("Город: #$it") }
            }
            if (ranks.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ranks.forEach { badge ->
                        Surface(
                            shape = ExpressiveBadgeShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GovExamCard(exam: GovExamItem) {
    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                    ) {
                        Text(
                            text = exam.tagLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    if (exam.date.isNotBlank()) {
                        Text(
                            text = exam.date,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = exam.name.ifBlank { "Аттестация" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                val primaryScore = exam.primaryMarkValue?.let { value ->
                    val basis = exam.primaryMarkBasis?.takeIf { it > 0 }
                    if (basis != null) "Первичный балл: $value / $basis" else "Первичный балл: $value"
                }
                if (!primaryScore.isNullOrBlank()) {
                    Text(
                        text = primaryScore,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val displayScore = when {
                exam.normalizedMarkValue.isNotBlank() -> exam.normalizedMarkValue
                exam.percentMarkValue != null -> "${exam.percentMarkValue}%"
                exam.isCredit -> "Зачёт"
                else -> "—"
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = displayScore,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun EmiasCertificatesTabContent(
    attendance: AttendanceSummary,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val illnessDays = remember(attendance.days) {
        attendance.days.filter { it.hasIllness || it.missedLessons.isNotEmpty() }.take(10)
    }
    val hasAttendanceStats = attendance.totalLessons > 0 || attendance.totalAbsenceLessons > 0
    val hasAnyEmiasOrAbsences = attendance.emiasCertificates.isNotEmpty() ||
        attendance.plannedAbsences.isNotEmpty() ||
        illnessDays.isNotEmpty() ||
        hasAttendanceStats

    if (!hasAnyEmiasOrAbsences) {
        HubEmptyStateCard(
            icon = Icons.Rounded.MedicalServices,
            title = "Справок ЕМИАС пока нет",
            description = "Медицинские справки из поликлиники ЕМИАС и уведомления об отсутствии автоматически синхронизируются с МЭШ.",
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
        )
        return
    }

    if (hasAttendanceStats) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HubStatPill(
                label = "Посещаемость",
                value = "${attendance.percentage.roundToInt()}%",
                modifier = Modifier.weight(1f),
            )
            HubStatPill(
                label = "По болезни",
                value = attendance.illnessAbsences.toString(),
                modifier = Modifier.weight(1f),
            )
            HubStatPill(
                label = "Уваж.",
                value = attendance.excusedAbsences.toString(),
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (attendance.emiasCertificates.isNotEmpty()) {
        HubSectionTitle(title = "Медицинские справки ЕМИАС (${attendance.emiasCertificates.size})")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            attendance.emiasCertificates.forEach { cert ->
                EmiasCertificateCard(cert = cert)
            }
        }
    } else {
        Surface(
            shape = ExpressiveCardShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column {
                    Text(
                        text = "Активных справок ЕМИАС нет",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "При оформлении справки в поликлинике она появится здесь автоматически.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (attendance.plannedAbsences.isNotEmpty()) {
        HubSectionTitle(title = "Уведомления об отсутствии")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            attendance.plannedAbsences.forEach { planned ->
                PlannedAbsenceCard(item = planned)
            }
        }
    }

    if (illnessDays.isNotEmpty()) {
        HubSectionTitle(title = "Последние пропуски")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            illnessDays.forEach { day ->
                AbsenceDayCard(day = day)
            }
        }
    }
}

@Composable
private fun EmiasCertificateCard(cert: EmiasRecord) {
    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        imageVector = Icons.Rounded.LocalHospital,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = if (cert.certificateNumber.isNotBlank()) {
                            "Справка №${cert.certificateNumber}"
                        } else {
                            "Медицинская справка ЕМИАС"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (cert.status.isNotBlank()) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = cert.status,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            val periodText = listOf(cert.startDate, cert.endDate)
                .filter { it.isNotBlank() }
                .joinToString(" — ")
            if (periodText.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Период: $periodText",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (cert.clinicName.isNotBlank()) {
                Text(
                    text = cert.clinicName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (cert.diagnosis.isNotBlank()) {
                Text(
                    text = "Причина: ${cert.diagnosis}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (cert.physicalCultureExemptionUntil.isNotBlank()) {
                Surface(
                    shape = ExpressiveBadgeShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                ) {
                    Text(
                        text = "Освобождение от физкультуры до ${cert.physicalCultureExemptionUntil}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlannedAbsenceCard(item: PlannedAbsenceItem) {
    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.EventNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.dateFormatted.ifBlank { item.date.ifBlank { "Запланированный пропуск" } },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                val details = listOf(item.reasonName, item.lessonsCountFormatted, item.description)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (details.isNotBlank()) {
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun AbsenceDayCard(day: AttendanceDayRecord) {
    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (day.hasIllness) Icons.Rounded.LocalHospital else Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = if (day.hasIllness) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = listOf(day.dateFormatted.ifBlank { day.rawDate }, day.dayOfWeek)
                        .filter { it.isNotBlank() }
                        .joinToString(", "),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                val sub = day.summary.ifBlank {
                    when {
                        day.hasIllness -> "Болезнь · уроков пропущено: ${day.missedLessons.size}"
                        day.missedLessons.isNotEmpty() -> "Пропущено уроков: ${day.missedLessons.size}"
                        else -> "Уважительная причина"
                    }
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = PillShape,
                color = if (day.isExcused) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.errorContainer
                },
            ) {
                Text(
                    text = if (day.hasIllness) "Болезнь" else if (day.isExcused) "Уваж." else "Пропуск",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (day.isExcused) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun HubSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun HubStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HubEmptyStateCard(
    icon: ImageVector,
    title: String,
    description: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Surface(
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            FilledTonalButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
                shape = PillShape,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isRefreshing) "Обновление..." else "Обновить данные")
            }
        }
    }
}
