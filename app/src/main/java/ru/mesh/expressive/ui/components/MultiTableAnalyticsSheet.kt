package ru.mesh.expressive.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.local.VisualCustomizationMath
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.analytics.MeshDataIntelligenceEngine
import ru.mesh.expressive.feature.marks.MarkSniperHelper
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.PillShape
import java.util.Locale

/**
 * Сводные аналитические таблицы МЭШ (v5.11.0):
 * 4 интерактивные таблицы в одном чистом окне:
 * 0 — Предметы × Периоды (матрица всех периодов, среднего, кол-ва оценок и прогноза)
 * 1 — Формы контроля и веса (КР / СР / ЦДЗ / Устные / ДЗ)
 * 2 — Сравнение рейтинга класса (Год vs 30 дней + кнопка «Анонимный скрин»)
 * 3 — Таблица «Снайпер и риски» (сколько до 5 / 4 и запас прочности)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiTableAnalyticsSheet(
    subjects: List<SubjectSummary>,
    academicClassRanks: List<AcademicClassRankItem>,
    roundingLimits: RoundingLimits = RoundingLimits(),
    showWeightedGpa: Boolean = true,
    onLoadClassRanks: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTable by remember { mutableIntStateOf(0) }
    var anonymousNames by remember { mutableStateOf(false) }

    val tableTabs = listOf(
        "Диаграммы",
        "Предметы × Периоды",
        "Формы и веса",
        "Рейтинг класса",
        "Снайпер и риски"
    )

    val controlFormsReport = remember(subjects, showWeightedGpa) {
        MeshDataIntelligenceEngine.analyzeControlForms(subjects, showWeighted = showWeightedGpa)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.TableChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Сводные таблицы МЭШ",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "4 таблицы по оценкам, периодам, весам и рейтингу",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tableTabs.forEachIndexed { idx, title ->
                    FilterChip(
                        selected = selectedTable == idx,
                        onClick = { selectedTable = idx },
                        label = { Text(title, fontWeight = FontWeight.SemiBold) },
                        shape = PillShape
                    )
                }
            }

            when (selectedTable) {
                0 -> {
                    // Вкладка 0: 4 интерактивные диаграммы (итоговые оценки Donut, предметы, формы контроля, класс)
                    val predictedGrades = remember(subjects, roundingLimits, showWeightedGpa) {
                        subjects.mapNotNull { s ->
                            val fin = s.finalMark?.filter { it.isDigit() }?.toIntOrNull()
                            if (fin != null && fin in 2..5) return@mapNotNull fin
                            val avg = s.averageMark
                            if (avg <= 0.0) return@mapNotNull null
                            when {
                                avg >= roundingLimits.five -> 5
                                avg >= roundingLimits.four -> 4
                                avg >= roundingLimits.three -> 3
                                else -> 2
                            }
                        }
                    }
                    val certForecast = remember(predictedGrades) {
                        ru.mesh.expressive.feature.marks.CertificateForecastHelper.compute(predictedGrades)
                    }

                    // 1. Кольцевая диаграмма итоговых оценок (Donut, кликабельная)
                    var expandedMySubjects by remember { mutableStateOf(false) }
                    Surface(
                        onClick = { expandedMySubjects = !expandedMySubjects },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = if (expandedMySubjects) 1.5.dp else 1.dp,
                            color = if (expandedMySubjects) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Статистика итоговых оценок", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (expandedMySubjects) "Свернуть ▲" else "Предметы ▼",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = certForecast?.medalLabel ?: "Нет итоговых/прогнозных оценок",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (certForecast != null && predictedGrades.isNotEmpty()) {
                                val slices = listOf(
                                    Triple("5", certForecast.count5, androidx.compose.ui.graphics.Color(0xFF22C55E)),
                                    Triple("4", certForecast.count4, androidx.compose.ui.graphics.Color(0xFF3B82F6)),
                                    Triple("3", certForecast.count3, androidx.compose.ui.graphics.Color(0xFFF59E0B)),
                                    Triple("2", certForecast.count2, androidx.compose.ui.graphics.Color(0xFFEF4444))
                                ).filter { it.second > 0 }
                                val total = predictedGrades.size.toFloat().coerceAtLeast(1f)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Box(modifier = Modifier.size(112.dp), contentAlignment = Alignment.Center) {
                                        Canvas(modifier = Modifier.size(112.dp)) {
                                            var startAngle = -90f
                                            slices.forEach { (_, count, col) ->
                                                val sweep = (count / total) * 360f
                                                drawArc(
                                                    color = col,
                                                    startAngle = startAngle,
                                                    sweepAngle = (sweep - 3f).coerceAtLeast(1f),
                                                    useCenter = false,
                                                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                                                        width = 22f,
                                                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                                                    )
                                                )
                                                startAngle += sweep
                                            }
                                        }
                                        Text(
                                            text = String.format(Locale.US, "%.2f", certForecast.averageGrade),
                                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        slices.forEach { (label, count, col) ->
                                            val pct = ((count / total) * 100f).toInt()
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(10.dp)
                                                        .background(col, RoundedCornerShape(3.dp))
                                                )
                                                Text(
                                                    text = "«$label»: $count предм. ($pct%)",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                                if (expandedMySubjects) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                    subjects.filter { it.averageMark > 0.0 || !it.finalMark.isNullOrBlank() }
                                        .sortedByDescending { it.averageMark }
                                        .forEach { s ->
                                            val g = s.finalMark?.filter { it.isDigit() }?.toIntOrNull()?.takeIf { it in 2..5 }
                                                ?: roundingLimits.resolveFinalMark(s.averageMark).takeIf { it in 2..5 }
                                                ?: 2
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = s.subject,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "${String.format(Locale.US, "%.2f", s.averageMark)} → «$g»",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    fontWeight = FontWeight.Bold,
                                                    color = when (g) {
                                                        5 -> androidx.compose.ui.graphics.Color(0xFF22C55E)
                                                        4 -> androidx.compose.ui.graphics.Color(0xFF3B82F6)
                                                        3 -> androidx.compose.ui.graphics.Color(0xFFF59E0B)
                                                        else -> androidx.compose.ui.graphics.Color(0xFFEF4444)
                                                    }
                                                )
                                            }
                                        }
                                }
                            }
                        }
                    }

                    // 2. Столбчатая диаграмма среднего балла по предметам
                    val validSubjs = remember(subjects) {
                        subjects.filter { it.averageMark > 0.0 }.sortedByDescending { it.averageMark }.take(12)
                    }
                    if (validSubjs.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Средний балл по предметам (порог «5»: ${String.format(Locale.US, "%.2f", roundingLimits.five)})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                validSubjs.forEach { s ->
                                    val ratio = ((s.averageMark - 2.0) / 3.0).toFloat().coerceIn(0.05f, 1f)
                                    val barColor = when {
                                        s.averageMark >= roundingLimits.five -> androidx.compose.ui.graphics.Color(0xFF22C55E)
                                        s.averageMark >= roundingLimits.four -> androidx.compose.ui.graphics.Color(0xFF3B82F6)
                                        s.averageMark >= roundingLimits.three -> androidx.compose.ui.graphics.Color(0xFFF59E0B)
                                        else -> androidx.compose.ui.graphics.Color(0xFFEF4444)
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = s.subject,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.width(102.dp)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(10.dp)
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest, PillShape)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(ratio)
                                                    .height(10.dp)
                                                    .background(barColor, PillShape)
                                            )
                                        }
                                        Text(
                                            text = String.format(Locale.US, "%.2f", s.averageMark),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(36.dp),
                                            textAlign = TextAlign.End
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. Распределение оценок по классу (кликабельная гистограмма: тап показывает, у кого какая итоговая выходит!)
                    val sortedClass = remember(academicClassRanks) {
                        academicClassRanks.filter { it.averageMark > 0.0 }.sortedBy { if (it.rankPlace > 0) it.rankPlace else 999 }
                    }
                    if (sortedClass.isEmpty()) {
                        Surface(
                            onClick = { onLoadClassRanks?.invoke() },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Итоговые оценки класса", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = "Нажми, чтобы загрузить рейтинг класса из МЭШ",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Surface(shape = PillShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                    Text(
                                        text = "Загрузить",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        var expandedClassBreakdown by remember { mutableStateOf(false) }
                        var selectedGradeFilter by remember { mutableStateOf<Int?>(null) }
                        val groupedByGrade = remember(sortedClass, roundingLimits) {
                            sortedClass.groupBy { row ->
                                when {
                                    row.averageMark >= roundingLimits.five -> 5
                                    row.averageMark >= roundingLimits.four -> 4
                                    row.averageMark >= roundingLimits.three -> 3
                                    else -> 2
                                }
                            }
                        }
                        Surface(
                            onClick = { expandedClassBreakdown = !expandedClassBreakdown },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                width = if (expandedClassBreakdown) 1.5.dp else 1.dp,
                                color = if (expandedClassBreakdown) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Итоговые оценки класса (${sortedClass.size} чел.)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = if (expandedClassBreakdown) "Нажми на оценку ниже для фильтра ▲"
                                            else "Нажми на гистограмму — кто на 5 / 4 / 3 / 2 ▼",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        listOf(5, 4, 3, 2).forEach { g ->
                                            val cnt = groupedByGrade[g]?.size ?: 0
                                            if (cnt > 0) {
                                                Surface(
                                                    onClick = {
                                                        expandedClassBreakdown = true
                                                        selectedGradeFilter = if (selectedGradeFilter == g) null else g
                                                    },
                                                    shape = PillShape,
                                                    color = when (g) {
                                                        5 -> androidx.compose.ui.graphics.Color(0x2822C55E)
                                                        4 -> androidx.compose.ui.graphics.Color(0x283B82F6)
                                                        3 -> androidx.compose.ui.graphics.Color(0x28F59E0B)
                                                        else -> androidx.compose.ui.graphics.Color(0x28EF4444)
                                                    }
                                                ) {
                                                    Text(
                                                        text = "$g:$cnt",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                val primaryC = MaterialTheme.colorScheme.primary
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(110.dp)
                                ) {
                                    val n = sortedClass.size.coerceAtLeast(1)
                                    val barW = (size.width / n * 0.72f).coerceAtLeast(4f)
                                    val step = size.width / n
                                    sortedClass.forEachIndexed { i, row ->
                                        val norm = ((row.averageMark - 2.0) / 3.0).toFloat().coerceIn(0.05f, 1f)
                                        val h = size.height * norm
                                        val barCol = when {
                                            row.isCurrentUser -> androidx.compose.ui.graphics.Color(0xFF22C55E)
                                            row.averageMark >= roundingLimits.five -> androidx.compose.ui.graphics.Color(0xAA22C55E)
                                            row.averageMark >= roundingLimits.four -> primaryC.copy(alpha = 0.65f)
                                            row.averageMark >= roundingLimits.three -> androidx.compose.ui.graphics.Color(0xAAF59E0B)
                                            else -> androidx.compose.ui.graphics.Color(0xAAEF4444)
                                        }
                                        drawRoundRect(
                                            color = barCol,
                                            topLeft = androidx.compose.ui.geometry.Offset(i * step + (step - barW) / 2f, size.height - h),
                                            size = androidx.compose.ui.geometry.Size(barW, h),
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f)
                                        )
                                    }
                                }

                                if (expandedClassBreakdown) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = selectedGradeFilter == null,
                                            onClick = { selectedGradeFilter = null },
                                            label = { Text("Все (${sortedClass.size})") }
                                        )
                                        listOf(5, 4, 3, 2).forEach { g ->
                                            val cnt = groupedByGrade[g]?.size ?: 0
                                            if (cnt > 0) {
                                                FilterChip(
                                                    selected = selectedGradeFilter == g,
                                                    onClick = { selectedGradeFilter = if (selectedGradeFilter == g) null else g },
                                                    label = { Text("На «$g» ($cnt)") }
                                                )
                                            }
                                        }
                                    }
                                    val visibleRows = if (selectedGradeFilter == null) sortedClass
                                    else groupedByGrade[selectedGradeFilter].orEmpty()
                                    visibleRows.forEach { row ->
                                        val g = when {
                                            row.averageMark >= roundingLimits.five -> 5
                                            row.averageMark >= roundingLimits.four -> 4
                                            row.averageMark >= roundingLimits.three -> 3
                                            else -> 2
                                        }
                                        val name = row.displayName.ifBlank { "Ученик #${row.rankPlace}" }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    if (row.isCurrentUser) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                                    else androidx.compose.ui.graphics.Color.Transparent,
                                                    RoundedCornerShape(8.dp)
                                                )
                                                .padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "#${row.rankPlace} ${if (row.isCurrentUser) "$name (Вы)" else name}",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (row.isCurrentUser) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "${String.format(Locale.US, "%.2f", row.averageMark)} → «$g»",
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.ExtraBold,
                                                color = when (g) {
                                                    5 -> androidx.compose.ui.graphics.Color(0xFF22C55E)
                                                    4 -> androidx.compose.ui.graphics.Color(0xFF3B82F6)
                                                    3 -> androidx.compose.ui.graphics.Color(0xFFF59E0B)
                                                    else -> androidx.compose.ui.graphics.Color(0xFFEF4444)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // Таблица 1: Предметы × Периоды
                    val maxPeriods = remember(subjects) {
                        subjects.maxOfOrNull { it.periods.size }?.coerceIn(1, 4) ?: 1
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
                                    .padding(vertical = 8.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TableHeaderCell("Предмет", 136.dp, TextAlign.Start)
                                for (p in 1..maxPeriods) {
                                    TableHeaderCell("П$p", 52.dp)
                                }
                                TableHeaderCell("Сред.", 58.dp)
                                TableHeaderCell("Оц.", 42.dp)
                                TableHeaderCell("Итог", 50.dp)
                            }
                            subjects.sortedBy { it.subject }.forEachIndexed { idx, s ->
                                val valid = s.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
                                val avg = if (valid.isNotEmpty()) {
                                    if (showWeightedGpa) {
                                        val wSum = valid.sumOf { it.effectiveValue * it.weight.coerceAtLeast(0.1) }
                                        val wTot = valid.sumOf { it.weight.coerceAtLeast(0.1) }
                                        if (wTot > 0.0) wSum / wTot else 0.0
                                    } else valid.map { it.effectiveValue }.average()
                                } else s.averageMark
                                val pred = when {
                                    !s.finalMark.isNullOrBlank() -> s.finalMark
                                    avg >= roundingLimits.five -> "5"
                                    avg >= roundingLimits.four -> "4"
                                    avg >= roundingLimits.three -> "3"
                                    avg > 0.0 -> "2"
                                    else -> "—"
                                }
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f))
                                Row(
                                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TableBodyCell(s.subject, 136.dp, TextAlign.Start, bold = true)
                                    for (p in 0 until maxPeriods) {
                                        val pInfo = s.periods.getOrNull(p)
                                        val txt = pInfo?.fixedValue?.takeIf { it.isNotBlank() }
                                            ?: pInfo?.average?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.2f", it) }
                                            ?: "—"
                                        TableBodyCell(txt, 52.dp)
                                    }
                                    TableBodyCell(
                                        if (avg > 0.0) String.format(Locale.US, "%.2f", avg) else "—",
                                        58.dp,
                                        bold = true
                                    )
                                    TableBodyCell(valid.size.toString(), 42.dp)
                                    TableBodyCell(pred, 50.dp, bold = true)
                                }
                            }
                        }
                    }
                }

                2 -> {
                    // Таблица 2: Формы контроля и веса
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
                                    .padding(vertical = 8.dp, horizontal = 8.dp)
                            ) {
                                TableHeaderCell("Форма контроля", 150.dp, TextAlign.Start)
                                TableHeaderCell("Кол-во", 58.dp)
                                TableHeaderCell("Средний", 68.dp)
                                TableHeaderCell("Ср. вес", 64.dp)
                            }
                            if (controlFormsReport.stats.isEmpty()) {
                                Text(
                                    text = "Недостаточно оценок с указанной формой контроля.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            } else {
                                controlFormsReport.stats.forEachIndexed { idx, st ->
                                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f))
                                    Row(
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TableBodyCell(st.category.titleRu, 150.dp, TextAlign.Start, bold = true)
                                        TableBodyCell(st.count.toString(), 58.dp)
                                        TableBodyCell(String.format(Locale.US, "%.2f", st.weightedAverage), 68.dp, bold = true)
                                        TableBodyCell("×${String.format(Locale.US, "%.1f", st.avgWeight)}", 64.dp)
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    // Таблица 3: Рейтинг класса (Год vs 30 дней + Анонимный скрин)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        FilterChip(
                            selected = anonymousNames,
                            onClick = { anonymousNames = !anonymousNames },
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(if (anonymousNames) "ФИО скрыты" else "Анонимный скрин") },
                            shape = PillShape
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
                                    .padding(vertical = 8.dp, horizontal = 8.dp)
                            ) {
                                TableHeaderCell("#", 38.dp)
                                TableHeaderCell("Ученик", 136.dp, TextAlign.Start)
                                TableHeaderCell("Год", 56.dp)
                                TableHeaderCell("30 дн.", 56.dp)
                                TableHeaderCell("До #1", 58.dp)
                            }
                            val sorted = remember(academicClassRanks) {
                                academicClassRanks.sortedBy { if (it.rankPlace > 0) it.rankPlace else 999 }
                            }
                            val leaderAvg = sorted.firstOrNull()?.averageMark ?: 0.0
                            if (sorted.isEmpty()) {
                                Text(
                                    text = "Открой раздел «Рейтинг» один раз, чтобы подгрузить таблицу класса.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            } else {
                                sorted.forEachIndexed { idx, row ->
                                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f))
                                    val displayName = if (anonymousNames) {
                                        VisualCustomizationMath.maskClassmateName(idx + 1, row.isCurrentUser)
                                    } else {
                                        val base = row.displayName.ifBlank { "Ученик ${idx + 1}" }
                                        if (row.isCurrentUser) "$base (Вы)" else base
                                    }
                                    val gap = (leaderAvg - row.averageMark).coerceAtLeast(0.0)
                                    Row(
                                        modifier = Modifier
                                            .background(
                                                if (row.isCurrentUser) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                                else androidx.compose.ui.graphics.Color.Transparent,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .padding(vertical = 7.dp, horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TableBodyCell("#${if (row.rankPlace > 0) row.rankPlace else idx + 1}", 38.dp, bold = row.isCurrentUser)
                                        TableBodyCell(displayName, 136.dp, TextAlign.Start, bold = row.isCurrentUser)
                                        TableBodyCell(String.format(Locale.US, "%.2f", row.averageMark), 56.dp, bold = true)
                                        TableBodyCell(
                                            if (row.averageMark30 > 0.0) String.format(Locale.US, "%.2f", row.averageMark30) else "—",
                                            56.dp
                                        )
                                        TableBodyCell(
                                            if (gap < 0.005) "Лидер" else String.format(Locale.US, "-%.2f", gap),
                                            58.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    // Таблица 4: Снайпер и риски
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
                                    .padding(vertical = 8.dp, horizontal = 8.dp)
                            ) {
                                TableHeaderCell("Предмет", 140.dp, TextAlign.Start)
                                TableHeaderCell("Средний", 64.dp)
                                TableHeaderCell("Тактика (Снайпер)", 132.dp, TextAlign.Start)
                            }
                            subjects.sortedBy { it.subject }.forEachIndexed { idx, s ->
                                val badge = MarkSniperHelper.compute(
                                    marks = s.marks,
                                    showWeighted = showWeightedGpa,
                                    limit5 = roundingLimits.five,
                                    limit4 = roundingLimits.four,
                                    limit3 = roundingLimits.three
                                )
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f))
                                Row(
                                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TableBodyCell(s.subject, 140.dp, TextAlign.Start, bold = true)
                                    TableBodyCell(
                                        if (s.averageMark > 0.0) String.format(Locale.US, "%.2f", s.averageMark) else "—",
                                        64.dp,
                                        bold = true
                                    )
                                    TableBodyCell(badge?.text ?: "Стабильно", 132.dp, TextAlign.Start)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun TableHeaderCell(text: String, width: Dp, align: TextAlign = TextAlign.Center) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width)
    )
}

@Composable
private fun TableBodyCell(text: String, width: Dp, align: TextAlign = TextAlign.Center, bold: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width)
    )
}
