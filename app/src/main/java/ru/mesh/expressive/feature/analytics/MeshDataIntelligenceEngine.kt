package ru.mesh.expressive.feature.analytics

import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.CertificateForecast
import ru.mesh.expressive.feature.marks.CertificateForecastHelper
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * Нормализованные категории форм контроля МЭШ.
 */
enum class ControlFormCategory(
    val titleRu: String,
    val shortTitleRu: String
) {
    CONTROL_WORK("Контрольные работы", "Контрольные"),
    INDEPENDENT_WORK("Самостоятельные работы", "Самостоятельные"),
    TEST_CDZ("Тесты и ЦДЗ", "Тесты/ЦДЗ"),
    ORAL_ANSWER("Устные ответы", "Устные"),
    HOMEWORK("Домашние работы", "Домашние"),
    PRACTICAL_LAB("Практические и лаб.", "Практ./Лаб."),
    OTHER("Прочие работы", "Прочие")
}

data class ControlFormStat(
    val category: ControlFormCategory,
    val weightedAverage: Double,
    val unweightedAverage: Double,
    val count: Int,
    val totalWeight: Double,
    val fivesCount: Int,
    val lowMarksCount: Int,
    val sharePercent: Double,
    val avgWeight: Double,
    val topRiskSubject: String? = null
)

data class ControlFormRadarReport(
    val stats: List<ControlFormStat>,
    val totalAnalyzedMarks: Int,
    val overallWeightedAverage: Double,
    val strongestForm: ControlFormStat?,
    val growthOpportunity: ControlFormStat?,
    val gapBetweenStrongestAndWeakest: Double,
    val insightText: String
)

enum class MomentumDirection(val labelRu: String) {
    RISING("Рост"),
    FALLING("Спад"),
    STABLE("Стабильно")
}

data class SubjectMomentumItem(
    val subject: String,
    val subjectId: Long,
    val earlierAverage: Double,
    val recentAverage: Double,
    val delta: Double,
    val direction: MomentumDirection,
    val totalMarksCount: Int,
    val earlierMarksCount: Int,
    val recentMarksCount: Int,
    val recentValues: List<Int>,
    val trendSeries: List<Double>
)

data class MomentumReport(
    val allSubjects: List<SubjectMomentumItem>,
    val risingStars: List<SubjectMomentumItem>,
    val fallingAlerts: List<SubjectMomentumItem>,
    val stableSubjects: List<SubjectMomentumItem>,
    val averageDelta: Double,
    val headlineRu: String
)

data class PeriodSnapshot(
    val title: String,
    val average: Double,
    val grade: Int,
    val isFinalized: Boolean,
    val marksCount: Int
)

data class SubjectPeriodComparison(
    val subject: String,
    val subjectId: Long,
    val periods: List<PeriodSnapshot>,
    val previousPeriod: PeriodSnapshot,
    val currentPeriod: PeriodSnapshot,
    val periodDelta: Double,
    val projectedYearlyAverage: Double,
    val projectedYearlyGrade: Int,
    val expectedTotalPeriods: Int,
    val remainingPeriods: Int,
    val isYearCompleted: Boolean,
    val requiredNextPeriodGradeFor5: Int?,
    val requiredNextPeriodGradeFor4: Int?
)

data class PeriodComparisonReport(
    val subjectComparisons: List<SubjectPeriodComparison>,
    val improvedCount: Int,
    val declinedCount: Int,
    val unchangedCount: Int,
    val overallPeriodDelta: Double,
    val biggestGain: SubjectPeriodComparison?,
    val biggestDrop: SubjectPeriodComparison?,
    val certificateForecast: CertificateForecast?,
    val totalSubjectsInForecast: Int
)

data class WeekdayRiskStat(
    val dayOfWeek: DayOfWeek,
    val shortNameRu: String,
    val fullNameRu: String,
    val weightedAverage: Double,
    val unweightedAverage: Double,
    val marksCount: Int,
    val totalWeight: Double,
    val fivesCount: Int,
    val lowMarksCount: Int,
    val highWeightMarksCount: Int,
    val topSubjects: List<String>,
    val isToughestDay: Boolean = false,
    val isLuckiestDay: Boolean = false
) {
    val hasData: Boolean get() = marksCount > 0
}

data class WeekdayRiskReport(
    val days: List<WeekdayRiskStat>,
    val activeDaysCount: Int,
    val totalDatedMarks: Int,
    val toughestDay: WeekdayRiskStat?,
    val luckiestDay: WeekdayRiskStat?,
    val spread: Double,
    val insightText: String
)

data class ClassRankNeighbor(
    val rankPlace: Int,
    val displayName: String,
    val averageMark: Double,
    val rankStatus: String,
    val isCurrentUser: Boolean,
    val deltaFromUser: Double,
    val personId: String = "",
    val profileId: Long = 0L
)

data class ClassRivalsReport(
    val hasUser: Boolean,
    val totalStudents: Int,
    val userRankPlace: Int,
    val userAverageMark: Double,
    val userRankStatus: String,
    val isLeader: Boolean,
    val rivalAbove: ClassRankNeighbor?,
    val gapToOvertake: Double?,
    val strictOvertakeDelta: Double?,
    val rivalBelow: ClassRankNeighbor?,
    val safetyCushion: Double?,
    val classAverage: Double,
    val classLeaderAverage: Double,
    val gapToLeader: Double,
    val deltaVsClassAverage: Double,
    val percentileBetterThan: Double,
    val nearbyWindow: List<ClassRankNeighbor>,
    val has30DayData: Boolean,
    val insightText: String
)

data class MeshIntelligenceReport(
    val controlForms: ControlFormRadarReport,
    val momentum: MomentumReport,
    val periodComparison: PeriodComparisonReport,
    val weekdayRisk: WeekdayRiskReport,
    val classRivals: ClassRivalsReport
)

/**
 * Pure-JVM аналитический движок VibeДневника на 100% реальных данных МЭШ.
 * Не использует ни одного Android-импорта и полностью покрывается unit-тестами на JVM.
 */
object MeshDataIntelligenceEngine {

    const val MOMENTUM_RECENT_WINDOW: Int = 3
    const val MOMENTUM_MIN_MARKS: Int = 4
    const val MOMENTUM_RISING_THRESHOLD: Double = 0.20
    const val MOMENTUM_FALLING_THRESHOLD: Double = -0.20
    private const val EPS: Double = 1e-9

    private val ISO_DATE_REGEX = Regex("""^(\d{4})-(\d{2})-(\d{2})""")
    private val RU_DOT_DATE_REGEX = Regex("""^(\d{1,2})\.(\d{1,2})\.(\d{4})""")
    private val SLASH_DATE_REGEX = Regex("""^(\d{1,2})/(\d{1,2})/(\d{4})""")

    private val SCHOOL_WEEKDAYS: List<Triple<DayOfWeek, String, String>> = listOf(
        Triple(DayOfWeek.MONDAY, "ПН", "Понедельник"),
        Triple(DayOfWeek.TUESDAY, "ВТ", "Вторник"),
        Triple(DayOfWeek.WEDNESDAY, "СР", "Среда"),
        Triple(DayOfWeek.THURSDAY, "ЧТ", "Четверг"),
        Triple(DayOfWeek.FRIDAY, "ПТ", "Пятница"),
        Triple(DayOfWeek.SATURDAY, "СБ", "Суббота")
    )

    private data class WeightedMarkEntry(
        val subjectName: String,
        val mark: MarkItem,
        val value: Int,
        val weight: Double,
        val parsedDate: LocalDate?,
        val originalIndex: Int
    )

    /**
     * Комплексный отчёт по всем 5 модулям аналитики за один проход.
     */
    fun buildFullReport(
        subjects: List<SubjectSummary>,
        academicClassRanks: List<AcademicClassRankItem>,
        roundingLimits: RoundingLimits = RoundingLimits(),
        showWeighted: Boolean = true,
        useLast30DaysForRanks: Boolean = false
    ): MeshIntelligenceReport = MeshIntelligenceReport(
        controlForms = analyzeControlForms(subjects, showWeighted = showWeighted),
        momentum = analyzeMomentum(subjects, showWeighted = showWeighted),
        periodComparison = comparePeriodsAndForecastYear(
            subjects = subjects,
            roundingLimits = roundingLimits,
            showWeighted = showWeighted
        ),
        weekdayRisk = analyzeWeekdayRisk(subjects, showWeighted = showWeighted),
        classRivals = analyzeClassRivals(
            ranks = academicClassRanks,
            useLast30Days = useLast30DaysForRanks
        )
    )

    /**
     * Нормализует сырое название формы контроля МЭШ в единую аналитическую категорию.
     */
    fun normalizeControlForm(
        controlFormName: String?,
        isExam: Boolean = false
    ): ControlFormCategory {
        val raw = controlFormName?.trim()?.lowercase(Locale("ru")).orEmpty()
        if (raw.isBlank()) {
            return if (isExam) ControlFormCategory.CONTROL_WORK else ControlFormCategory.OTHER
        }

        // 1. Самостоятельные работы
        if (
            raw.contains("самостоятельн") ||
            raw.contains("с/р") ||
            raw.contains("с.р.") ||
            raw.contains("блиц") ||
            raw.contains("пятиминут") ||
            raw.contains("словарный диктант") ||
            raw.contains("математический диктант")
        ) {
            return ControlFormCategory.INDEPENDENT_WORK
        }

        // 2. Тесты и ЦДЗ (проверяем до "домашн", т.к. "Цифровое домашнее задание" — это ЦДЗ)
        if (
            raw.contains("цдз") ||
            raw.contains("цифров") ||
            raw.contains("тест") ||
            raw.contains("онлайн") ||
            raw.contains("тренажер") ||
            raw.contains("тренажёр") ||
            raw.contains("интерактив") ||
            raw.contains("викторин") ||
            raw.contains("квест") ||
            raw.contains("quiz")
        ) {
            return ControlFormCategory.TEST_CDZ
        }

        // 3. Контрольные, проверочные, диагностические и итоговые работы
        if (
            isExam ||
            raw.contains("контрольн") ||
            raw.contains("проверочн") ||
            raw.contains("итогов") ||
            raw.contains("диагностич") ||
            raw.contains("мцко") ||
            raw.contains("впр") ||
            raw.contains("рубежн") ||
            raw.contains("экзамен") ||
            raw.contains("зачет") ||
            raw.contains("зачёт") ||
            raw.contains("административ") ||
            raw.contains("диктант") ||
            raw.contains("сочинен") ||
            raw.contains("изложен") ||
            raw.contains("эссе")
        ) {
            return ControlFormCategory.CONTROL_WORK
        }

        // 4. Практические, лабораторные и проектные работы
        if (
            raw.contains("практич") ||
            raw.contains("лаборатор") ||
            raw.contains("проект") ||
            raw.contains("исследоват") ||
            raw.contains("творческ") ||
            raw.contains("эксперимент") ||
            raw.contains("контурн") ||
            raw.contains("чертеж") ||
            raw.contains("чертёж") ||
            raw.contains("моделир") ||
            raw.contains("опыт") ||
            raw.contains("защита")
        ) {
            return ControlFormCategory.PRACTICAL_LAB
        }

        // 5. Домашние работы и ведение тетради
        if (
            raw.contains("домашн") ||
            raw.contains("д/з") ||
            raw.contains("д.з.") ||
            raw.contains("тетрад") ||
            raw.contains("конспект")
        ) {
            return ControlFormCategory.HOMEWORK
        }

        // 6. Устные ответы, работа на уроке, доклады, чтение
        if (
            raw.contains("устн") ||
            raw.contains("ответ") ||
            raw.contains("опрос") ||
            raw.contains("работа на уроке") ||
            raw.contains("активность") ||
            raw.contains("доклад") ||
            raw.contains("сообщен") ||
            raw.contains("пересказ") ||
            raw.contains("чтение") ||
            raw.contains("наизусть") ||
            raw.contains("выступлен") ||
            raw.contains("диалог") ||
            raw.contains("монолог") ||
            raw.contains("аудир") ||
            raw.contains("говорени") ||
            raw.contains("реферат") ||
            raw.contains("дискусс")
        ) {
            return ControlFormCategory.ORAL_ANSWER
        }

        return ControlFormCategory.OTHER
    }

    /**
     * Модуль 1: Control-Form Weakness Radar.
     * Группирует реальные оценки по нормализованным формам контроля, считает взвешенный балл
     * и определяет сильнейшую форму и главную точку роста.
     */
    fun analyzeControlForms(
        subjects: List<SubjectSummary>,
        showWeighted: Boolean = true
    ): ControlFormRadarReport {
        val allEntries = collectAllValidMarks(subjects)
        if (allEntries.isEmpty()) {
            return ControlFormRadarReport(
                stats = emptyList(),
                totalAnalyzedMarks = 0,
                overallWeightedAverage = 0.0,
                strongestForm = null,
                growthOpportunity = null,
                gapBetweenStrongestAndWeakest = 0.0,
                insightText = "Пока нет оценок с формами контроля для анализа."
            )
        }

        val totalCount = allEntries.size
        val overallAvg = computeAverage(allEntries, showWeighted)

        val grouped = allEntries.groupBy { entry ->
            normalizeControlForm(entry.mark.controlFormName, entry.mark.isExam)
        }

        val stats = grouped.map { (category, entries) ->
            val weightedSum = entries.sumOf { it.value * it.weight }
            val weightTotal = entries.sumOf { it.weight }
            val weightedAvg = if (weightTotal > 0.0) weightedSum / weightTotal else 0.0
            val unweightedAvg = entries.map { it.value.toDouble() }.average()
            val primaryAvg = if (showWeighted) weightedAvg else unweightedAvg

            val worstSubject = entries
                .groupBy { it.subjectName }
                .entries
                .map { (subj, list) ->
                    val sAvg = computeAverage(list, showWeighted)
                    Triple(subj, sAvg, list.size)
                }
                .filter { it.second < primaryAvg - 0.15 || it.second < 4.0 }
                .minWithOrNull(compareBy<Triple<String, Double, Int>> { it.second }.thenByDescending { it.third })
                ?.first

            ControlFormStat(
                category = category,
                weightedAverage = weightedAvg,
                unweightedAverage = unweightedAvg,
                count = entries.size,
                totalWeight = weightTotal,
                fivesCount = entries.count { it.value == 5 },
                lowMarksCount = entries.count { it.value <= 3 },
                sharePercent = entries.size * 100.0 / totalCount.toDouble(),
                avgWeight = weightTotal / entries.size.toDouble(),
                topRiskSubject = worstSubject
            )
        }.sortedWith(
            compareByDescending<ControlFormStat> { effectiveAvg(it, showWeighted) }
                .thenByDescending { it.count }
                .thenBy { it.category.ordinal }
        )

        val namedStats = stats.filter { it.category != ControlFormCategory.OTHER }
        val basePool = namedStats.ifEmpty { stats }
        val reliablePool = basePool.filter { it.count >= 2 }.takeIf { it.size >= 2 } ?: basePool

        val strongest = reliablePool.maxWithOrNull(
            compareBy<ControlFormStat> { effectiveAvg(it, showWeighted) }
                .thenBy { it.count }
                .thenBy { it.totalWeight }
        )

        val opportunity = if (strongest != null) {
            reliablePool
                .filter { it.category != strongest.category }
                .minWithOrNull(
                    compareBy<ControlFormStat> { effectiveAvg(it, showWeighted) }
                        .thenByDescending { it.totalWeight }
                        .thenByDescending { it.count }
                )
        } else {
            null
        }

        val gap = if (strongest != null && opportunity != null) {
            (effectiveAvg(strongest, showWeighted) - effectiveAvg(opportunity, showWeighted)).coerceAtLeast(0.0)
        } else {
            0.0
        }

        val insight = when {
            strongest == null -> "Недостаточно данных по формам контроля."
            opportunity == null ->
                "Основной формат оценок — «${strongest.category.shortTitleRu}» (${fmt2(effectiveAvg(strongest, showWeighted))})."
            gap < 0.10 ->
                "Ровная успеваемость во всех форматах: разброс всего ${fmt2(gap)} балла."
            else ->
                "Сильная сторона — «${strongest.category.shortTitleRu}» (${fmt2(effectiveAvg(strongest, showWeighted))}), точка роста — «${opportunity.category.shortTitleRu}» (${fmt2(effectiveAvg(opportunity, showWeighted))}, разрыв −${fmt2(gap)})."
        }

        return ControlFormRadarReport(
            stats = stats,
            totalAnalyzedMarks = totalCount,
            overallWeightedAverage = overallAvg,
            strongestForm = strongest,
            growthOpportunity = opportunity,
            gapBetweenStrongestAndWeakest = gap,
            insightText = insight
        )
    }

    /**
     * Модуль 2: Subject Momentum & Velocity.
     * Сравнивает последние 3 валидные оценки с более ранними для каждого предмета с >= 4 оценками.
     */
    fun analyzeMomentum(
        subjects: List<SubjectSummary>,
        showWeighted: Boolean = true
    ): MomentumReport {
        val items = mutableListOf<SubjectMomentumItem>()

        for (subject in subjects) {
            val subjectName = subject.subject.trim().ifBlank { "Предмет" }
            val rawMarks = extractSubjectMarks(subject)
            val validEntries = rawMarks.mapIndexedNotNull { index, mark ->
                toValidEntry(subjectName, mark, index)
            }
            if (validEntries.size < MOMENTUM_MIN_MARKS) continue

            val chronological = validEntries.sortedWith(
                compareBy<WeightedMarkEntry>(
                    { it.parsedDate != null },
                    { it.parsedDate ?: LocalDate.MIN },
                    { it.mark.createdAt?.trim().orEmpty() },
                    { it.originalIndex }
                )
            )

            // Если даты отсутствуют у всех оценок, сохраняем исходный порядок списка
            val ordered = if (validEntries.all { it.parsedDate == null }) {
                validEntries
            } else {
                chronological
            }

            val recent = ordered.takeLast(MOMENTUM_RECENT_WINDOW)
            val earlier = ordered.dropLast(MOMENTUM_RECENT_WINDOW)
            if (recent.isEmpty() || earlier.isEmpty()) continue

            val recentAvg = computeAverage(recent, showWeighted)
            val earlierAvg = computeAverage(earlier, showWeighted)
            val delta = recentAvg - earlierAvg

            val direction = when {
                delta >= MOMENTUM_RISING_THRESHOLD - EPS -> MomentumDirection.RISING
                delta <= MOMENTUM_FALLING_THRESHOLD + EPS -> MomentumDirection.FALLING
                else -> MomentumDirection.STABLE
            }

            // Серия накопительного среднего по последним до 8 оценкам для мини-спарклайна
            val trendSeries = buildRunningAverageSeries(ordered, showWeighted, maxPoints = 8)

            items.add(
                SubjectMomentumItem(
                    subject = subjectName,
                    subjectId = subject.subjectId,
                    earlierAverage = earlierAvg,
                    recentAverage = recentAvg,
                    delta = delta,
                    direction = direction,
                    totalMarksCount = ordered.size,
                    earlierMarksCount = earlier.size,
                    recentMarksCount = recent.size,
                    recentValues = recent.map { it.value },
                    trendSeries = trendSeries
                )
            )
        }

        val sortedAll = items.sortedWith(
            compareByDescending<SubjectMomentumItem> { abs(it.delta) }
                .thenBy { it.subject }
        )
        val risingStars = items
            .filter { it.direction == MomentumDirection.RISING }
            .sortedWith(compareByDescending<SubjectMomentumItem> { it.delta }.thenBy { it.subject })
        val fallingAlerts = items
            .filter { it.direction == MomentumDirection.FALLING }
            .sortedWith(compareBy<SubjectMomentumItem> { it.delta }.thenBy { it.subject })
        val stableSubjects = items
            .filter { it.direction == MomentumDirection.STABLE }
            .sortedBy { it.subject }

        val avgDelta = if (items.isNotEmpty()) items.map { it.delta }.average() else 0.0

        val headline = when {
            items.isEmpty() -> "Для анализа импульса нужно от $MOMENTUM_MIN_MARKS оценок по предмету."
            risingStars.size > fallingAlerts.size && risingStars.isNotEmpty() ->
                "Уверенный разгон: ${risingStars.size} ${pluralizeSubjects(risingStars.size)} на подъёме."
            fallingAlerts.isNotEmpty() && risingStars.isEmpty() ->
                "Внимание: просадка по ${fallingAlerts.size} ${pluralizeSubjectsDative(fallingAlerts.size)}."
            risingStars.isNotEmpty() && fallingAlerts.isNotEmpty() ->
                "Рост по ${risingStars.size}, спад по ${fallingAlerts.size} — сфокусируйтесь на просевших."
            else -> "Ровный темп по всем предметам без резких скачков."
        }

        return MomentumReport(
            allSubjects = sortedAll,
            risingStars = risingStars,
            fallingAlerts = fallingAlerts,
            stableSubjects = stableSubjects,
            averageDelta = avgDelta,
            headlineRu = headline
        )
    }

    /**
     * Модуль 3: Real Period Comparator & Year Forecast.
     * Сравнивает реальные периоды из `SubjectSummary.periods` (2+ периода), считает дельту между периодами,
     * требуемую оценку в следующем периоде для годовой «5» или «4», и общий прогноз аттестата.
     */
    fun comparePeriodsAndForecastYear(
        subjects: List<SubjectSummary>,
        roundingLimits: RoundingLimits = RoundingLimits(),
        showWeighted: Boolean = true,
        totalPeriodsOverride: Int? = null
    ): PeriodComparisonReport {
        val comparisons = mutableListOf<SubjectPeriodComparison>()
        val allYearlyGradesForCertificate = mutableListOf<Int>()

        for (subject in subjects) {
            val subjectName = subject.subject.trim().ifBlank { "Предмет" }
            val academicPeriods = subject.periods.filterNot { isYearlySummaryPeriod(it.title) }

            val snapshots = academicPeriods.mapNotNull { period ->
                buildPeriodSnapshot(period, roundingLimits, showWeighted)
            }

            if (snapshots.size >= 2) {
                val previous = snapshots[snapshots.size - 2]
                val current = snapshots.last()
                val periodDelta = current.average - previous.average

                val inferredTotal = totalPeriodsOverride?.coerceAtLeast(snapshots.size)
                    ?: inferExpectedTotalPeriods(academicPeriods, snapshots.size)

                val allFinalized = snapshots.size >= inferredTotal && snapshots.all { it.isFinalized }
                val currentIsFinalPeriodInProgress =
                    snapshots.size >= inferredTotal && !current.isFinalized

                val (baseGrades, remainingCount) = when {
                    allFinalized -> snapshots.map { it.grade } to 0
                    currentIsFinalPeriodInProgress -> snapshots.dropLast(1).map { it.grade } to 1
                    else -> snapshots.map { it.grade } to (inferredTotal - snapshots.size).coerceAtLeast(1)
                }

                val reqFor5 = if (allFinalized) {
                    null
                } else {
                    computeRequiredGradeForYearlyTarget(
                        existingGrades = baseGrades,
                        remainingPeriods = remainingCount,
                        targetYearlyGrade = 5
                    )
                }
                val reqFor4 = if (allFinalized) {
                    null
                } else {
                    computeRequiredGradeForYearlyTarget(
                        existingGrades = baseGrades,
                        remainingPeriods = remainingCount,
                        targetYearlyGrade = 4
                    )
                }

                val projectedAvg = snapshots.map { it.grade.toDouble() }.average()
                val finalOverride = subject.finalMark?.trim()?.toIntOrNull()?.takeIf { it in 2..5 }
                val projectedGrade = finalOverride ?: roundHalfUpGrade(projectedAvg)

                comparisons.add(
                    SubjectPeriodComparison(
                        subject = subjectName,
                        subjectId = subject.subjectId,
                        periods = snapshots,
                        previousPeriod = previous,
                        currentPeriod = current,
                        periodDelta = periodDelta,
                        projectedYearlyAverage = projectedAvg,
                        projectedYearlyGrade = projectedGrade,
                        expectedTotalPeriods = inferredTotal,
                        remainingPeriods = remainingCount,
                        isYearCompleted = allFinalized,
                        requiredNextPeriodGradeFor5 = reqFor5,
                        requiredNextPeriodGradeFor4 = reqFor4
                    )
                )
                allYearlyGradesForCertificate.add(projectedGrade)
            } else {
                // Предмет без 2+ периодов всё равно участвует в общем прогнозе аттестата
                val fallbackGrade = resolveFallbackYearlyGrade(subject, snapshots, roundingLimits, showWeighted)
                if (fallbackGrade != null) {
                    allYearlyGradesForCertificate.add(fallbackGrade)
                }
            }
        }

        val sortedComparisons = comparisons.sortedWith(
            compareByDescending<SubjectPeriodComparison> { abs(it.periodDelta) }
                .thenBy { it.subject }
        )

        val improved = comparisons.count { it.periodDelta >= 0.05 - EPS }
        val declined = comparisons.count { it.periodDelta <= -0.05 + EPS }
        val unchanged = comparisons.size - improved - declined
        val overallDelta = if (comparisons.isNotEmpty()) {
            comparisons.map { it.periodDelta }.average()
        } else {
            0.0
        }

        val biggestGain = comparisons
            .filter { it.periodDelta > 0.0 + EPS }
            .maxByOrNull { it.periodDelta }
        val biggestDrop = comparisons
            .filter { it.periodDelta < 0.0 - EPS }
            .minByOrNull { it.periodDelta }

        val certificateForecast = CertificateForecastHelper.compute(allYearlyGradesForCertificate)

        return PeriodComparisonReport(
            subjectComparisons = sortedComparisons,
            improvedCount = improved,
            declinedCount = declined,
            unchangedCount = unchanged,
            overallPeriodDelta = overallDelta,
            biggestGain = biggestGain,
            biggestDrop = biggestDrop,
            certificateForecast = certificateForecast,
            totalSubjectsInForecast = allYearlyGradesForCertificate.size
        )
    }

    /**
     * Вычисляет минимальную оценку (2..5) в оставшихся [remainingPeriods] периодах,
     * чтобы среднее по году достигло `targetYearlyGrade - 0.5` (стандартное математическое округление).
     * Возвращает `null`, если цель недостижима даже при всех пятёрках.
     */
    fun computeRequiredGradeForYearlyTarget(
        existingGrades: List<Int>,
        remainingPeriods: Int,
        targetYearlyGrade: Int
    ): Int? {
        if (remainingPeriods <= 0 || targetYearlyGrade !in 2..5) return null
        val threshold = targetYearlyGrade - 0.5
        val existingSum = existingGrades.sum()
        val totalCount = existingGrades.size + remainingPeriods
        for (candidate in 2..5) {
            val projectedMean = (existingSum + candidate * remainingPeriods).toDouble() / totalCount.toDouble()
            if (projectedMean >= threshold - EPS) {
                return candidate
            }
        }
        return null
    }

    /**
     * Модуль 4: Day-of-Week Risk Profile.
     * Парсит `MarkItem.date` (`yyyy-MM-dd`) по дням ПН–СБ, считает средний балл и выделяет самый сложный и самый удачный день.
     */
    fun analyzeWeekdayRisk(
        subjects: List<SubjectSummary>,
        showWeighted: Boolean = true
    ): WeekdayRiskReport {
        val datedEntries = collectAllValidMarks(subjects)
            .filter { it.parsedDate != null && it.parsedDate.dayOfWeek != DayOfWeek.SUNDAY }

        val byDay = datedEntries.groupBy { it.parsedDate!!.dayOfWeek }

        val rawStats = SCHOOL_WEEKDAYS.map { (dow, shortRu, fullRu) ->
            val list = byDay[dow].orEmpty()
            if (list.isEmpty()) {
                WeekdayRiskStat(
                    dayOfWeek = dow,
                    shortNameRu = shortRu,
                    fullNameRu = fullRu,
                    weightedAverage = 0.0,
                    unweightedAverage = 0.0,
                    marksCount = 0,
                    totalWeight = 0.0,
                    fivesCount = 0,
                    lowMarksCount = 0,
                    highWeightMarksCount = 0,
                    topSubjects = emptyList()
                )
            } else {
                val wSum = list.sumOf { it.value * it.weight }
                val wTotal = list.sumOf { it.weight }
                val weightedAvg = if (wTotal > 0.0) wSum / wTotal else 0.0
                val unweightedAvg = list.map { it.value.toDouble() }.average()
                val topSubjects = list
                    .groupingBy { it.subjectName }
                    .eachCount()
                    .entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .take(2)
                    .map { it.key }

                WeekdayRiskStat(
                    dayOfWeek = dow,
                    shortNameRu = shortRu,
                    fullNameRu = fullRu,
                    weightedAverage = weightedAvg,
                    unweightedAverage = unweightedAvg,
                    marksCount = list.size,
                    totalWeight = wTotal,
                    fivesCount = list.count { it.value == 5 },
                    lowMarksCount = list.count { it.value <= 3 },
                    highWeightMarksCount = list.count { it.weight >= 2.0 - EPS },
                    topSubjects = topSubjects
                )
            }
        }

        val active = rawStats.filter { it.hasData }
        val pool = active.filter { it.marksCount >= 2 }.takeIf { it.size >= 2 } ?: active

        val luckiestDow = pool.maxWithOrNull(
            compareBy<WeekdayRiskStat> { dayEffectiveAvg(it, showWeighted) }
                .thenBy { it.fivesCount }
                .thenBy { it.marksCount }
        )?.dayOfWeek

        val toughestDow = if (luckiestDow != null && pool.size >= 2) {
            pool.filter { it.dayOfWeek != luckiestDow }
                .minWithOrNull(
                    compareBy<WeekdayRiskStat> { dayEffectiveAvg(it, showWeighted) }
                        .thenByDescending { it.lowMarksCount }
                        .thenByDescending { it.totalWeight }
                )?.dayOfWeek
        } else {
            null
        }

        val flaggedDays = rawStats.map { stat ->
            stat.copy(
                isLuckiestDay = stat.dayOfWeek == luckiestDow,
                isToughestDay = stat.dayOfWeek == toughestDow
            )
        }

        val luckiest = flaggedDays.firstOrNull { it.isLuckiestDay }
        val toughest = flaggedDays.firstOrNull { it.isToughestDay }
        val spread = if (luckiest != null && toughest != null) {
            (dayEffectiveAvg(luckiest, showWeighted) - dayEffectiveAvg(toughest, showWeighted)).coerceAtLeast(0.0)
        } else {
            0.0
        }

        val insight = when {
            active.isEmpty() -> "Нет датированных оценок за учебные дни ПН–СБ."
            luckiest != null && toughest != null && spread < 0.10 ->
                "Стабильные результаты всю неделю — разброс между днями всего ${fmt2(spread)} балла."
            luckiest != null && toughest != null ->
                "Самый удачный день — ${luckiest.fullNameRu} (${fmt2(dayEffectiveAvg(luckiest, showWeighted))}), сложнее всего даётся ${toughest.fullNameRu} (${fmt2(dayEffectiveAvg(toughest, showWeighted))})."
            luckiest != null ->
                "Оценки пока собраны только за ${luckiest.fullNameRu} (${fmt2(dayEffectiveAvg(luckiest, showWeighted))})."
            else -> "Недостаточно данных по дням недели."
        }

        return WeekdayRiskReport(
            days = flaggedDays,
            activeDaysCount = active.size,
            totalDatedMarks = datedEntries.size,
            toughestDay = toughest,
            luckiestDay = luckiest,
            spread = spread,
            insightText = insight
        )
    }

    /**
     * Модуль 5: Class Rivals & Gap Radar.
     * Находит точного соперника строчкой выше (разрыв для обгона) и строчкой ниже (запас прочности)
     * на основе реального рейтинга класса МЭШ `academicClassRanks`.
     */
    fun analyzeClassRivals(
        ranks: List<AcademicClassRankItem>,
        useLast30Days: Boolean = false
    ): ClassRivalsReport {
        val has30DayData = ranks.any { it.averageMark30.isFinite() && it.averageMark30 > 0.0 }
        val use30 = useLast30Days && has30DayData

        data class ResolvedRank(
            val item: AcademicClassRankItem,
            val place: Int,
            val avg: Double,
            val status: String
        )

        val valid = ranks.mapNotNull { item ->
            val avg = if (use30) item.averageMark30 else item.averageMark
            val place = if (use30) item.rankPlace30 else item.rankPlace
            val status = (if (use30) item.rankStatus30 else item.rankStatus).ifBlank { "stable" }
            if ((!avg.isFinite() || avg <= 0.0) && !item.isCurrentUser) return@mapNotNull null
            ResolvedRank(
                item = item,
                place = place,
                avg = if (avg.isFinite() && avg > 0.0) avg else 0.0,
                status = status
            )
        }

        if (valid.isEmpty()) {
            return emptyRivalsReport(has30DayData)
        }

        val ordered = valid.sortedWith(
            compareBy<ResolvedRank> { if (it.place > 0) it.place else Int.MAX_VALUE }
                .thenByDescending { it.avg }
                .thenByDescending { it.item.isCurrentUser }
                .thenBy { it.item.displayName }
        )

        val userIndex = ordered.indexOfFirst { it.item.isCurrentUser }
        if (userIndex < 0) {
            return emptyRivalsReport(has30DayData)
        }

        val userEntry = ordered[userIndex]
        val userEffectivePlace = userEntry.place.takeIf { it > 0 } ?: (userIndex + 1)
        val userAvg = userEntry.avg

        val totalStudents = ordered.size
        val scoredEntries = ordered.filter { it.avg > 0.0 }
        val classAvg = if (scoredEntries.isNotEmpty()) scoredEntries.map { it.avg }.average() else userAvg
        val leaderAvg = scoredEntries.maxOfOrNull { it.avg } ?: userAvg

        fun toNeighbor(idx: Int): ClassRankNeighbor {
            val r = ordered[idx]
            val effectivePlace = r.place.takeIf { it > 0 } ?: (idx + 1)
            val label = r.item.displayName.trim().ifBlank {
                if (r.item.isCurrentUser) "Вы" else "Одноклассник #$effectivePlace"
            }
            return ClassRankNeighbor(
                rankPlace = effectivePlace,
                displayName = label,
                averageMark = r.avg,
                rankStatus = r.status,
                isCurrentUser = r.item.isCurrentUser,
                deltaFromUser = r.avg - userAvg,
                personId = r.item.personId,
                profileId = r.item.profileId
            )
        }

        val rivalAbove = if (userIndex > 0) toNeighbor(userIndex - 1) else null
        val rivalBelow = if (userIndex < ordered.lastIndex) toNeighbor(userIndex + 1) else null

        val gapToOvertake = rivalAbove?.let { (it.averageMark - userAvg).coerceAtLeast(0.0) }
        val strictOvertakeDelta = gapToOvertake?.let { it + 0.01 }
        val safetyCushion = rivalBelow?.let { (userAvg - it.averageMark).coerceAtLeast(0.0) }
        val isLeader = userIndex == 0

        val percentile = when {
            totalStudents <= 1 -> 100.0
            else -> ((totalStudents - 1 - userIndex).toDouble() / (totalStudents - 1).toDouble() * 100.0)
                .coerceIn(0.0, 100.0)
        }

        val windowStart = (userIndex - 2).coerceAtLeast(0)
        val windowEnd = (userIndex + 2).coerceAtMost(ordered.lastIndex)
        val nearbyWindow = (windowStart..windowEnd).map { toNeighbor(it) }

        val insight = when {
            isLeader && safetyCushion != null && safetyCushion >= 0.15 ->
                "Вы на 1-м месте с уверенным отрывом +${fmt2(safetyCushion)} балла."
            isLeader && safetyCushion != null ->
                "Вы на 1-м месте! Соперник позади всего в ${fmt2(safetyCushion)} балла."
            isLeader ->
                "Вы лидируете в рейтинге класса."
            gapToOvertake != null && gapToOvertake <= 0.05 ->
                "До обгона #${rivalAbove.rankPlace} рукой подать: всего ${fmt2(gapToOvertake)} балла!"
            gapToOvertake != null && safetyCushion != null && safetyCushion <= 0.05 ->
                "До #${rivalAbove.rankPlace} не хватает ${fmt2(gapToOvertake)} б., а снизу поджимают (${fmt2(safetyCushion)} б.)."
            gapToOvertake != null ->
                "До следующей строчки (#${rivalAbove.rankPlace}) — ${fmt2(gapToOvertake)} балла."
            else ->
                "Место #$userEffectivePlace из $totalStudents в классе."
        }

        return ClassRivalsReport(
            hasUser = true,
            totalStudents = totalStudents,
            userRankPlace = userEffectivePlace,
            userAverageMark = userAvg,
            userRankStatus = userEntry.status,
            isLeader = isLeader,
            rivalAbove = rivalAbove,
            gapToOvertake = gapToOvertake,
            strictOvertakeDelta = strictOvertakeDelta,
            rivalBelow = rivalBelow,
            safetyCushion = safetyCushion,
            classAverage = classAvg,
            classLeaderAverage = leaderAvg,
            gapToLeader = (leaderAvg - userAvg).coerceAtLeast(0.0),
            deltaVsClassAverage = userAvg - classAvg,
            percentileBetterThan = percentile,
            nearbyWindow = nearbyWindow,
            has30DayData = has30DayData,
            insightText = insight
        )
    }

    /**
     * Гибкий парсер дат МЭШ (`yyyy-MM-dd`, ISO timestamp `yyyy-MM-ddTHH:mm:ss`, `dd.MM.yyyy`, `dd/MM/yyyy`).
     */
    fun parseMarkDate(raw: String?): LocalDate? {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return null

        ISO_DATE_REGEX.find(clean)?.let { match ->
            val y = match.groupValues[1].toIntOrNull() ?: return@let
            val m = match.groupValues[2].toIntOrNull() ?: return@let
            val d = match.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, m, d) }.getOrNull()
        }

        RU_DOT_DATE_REGEX.find(clean)?.let { match ->
            val d = match.groupValues[1].toIntOrNull() ?: return@let
            val m = match.groupValues[2].toIntOrNull() ?: return@let
            val y = match.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, m, d) }.getOrNull()
        }

        SLASH_DATE_REGEX.find(clean)?.let { match ->
            val d = match.groupValues[1].toIntOrNull() ?: return@let
            val m = match.groupValues[2].toIntOrNull() ?: return@let
            val y = match.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, m, d) }.getOrNull()
        }

        return null
    }

    private fun emptyRivalsReport(has30DayData: Boolean): ClassRivalsReport = ClassRivalsReport(
        hasUser = false,
        totalStudents = 0,
        userRankPlace = 0,
        userAverageMark = 0.0,
        userRankStatus = "stable",
        isLeader = false,
        rivalAbove = null,
        gapToOvertake = null,
        strictOvertakeDelta = null,
        rivalBelow = null,
        safetyCushion = null,
        classAverage = 0.0,
        classLeaderAverage = 0.0,
        gapToLeader = 0.0,
        deltaVsClassAverage = 0.0,
        percentileBetterThan = 0.0,
        nearbyWindow = emptyList(),
        has30DayData = has30DayData,
        insightText = "Откройте вкладку рейтинга, чтобы загрузить позиции класса из МЭШ."
    )

    private fun extractSubjectMarks(subject: SubjectSummary): List<MarkItem> {
        if (subject.marks.isNotEmpty()) return subject.marks
        val seenIds = hashSetOf<String>()
        return subject.periods.flatMap { it.marks }.filter { m ->
            if (m.id.isBlank()) true else seenIds.add(m.id)
        }
    }

    private fun collectAllValidMarks(subjects: List<SubjectSummary>): List<WeightedMarkEntry> {
        val result = mutableListOf<WeightedMarkEntry>()
        for (subject in subjects) {
            val subjectName = subject.subject.trim().ifBlank { "Предмет" }
            val marks = extractSubjectMarks(subject)
            marks.forEachIndexed { idx, mark ->
                toValidEntry(subjectName, mark, idx)?.let { result.add(it) }
            }
        }
        return result
    }

    private fun toValidEntry(
        subjectName: String,
        mark: MarkItem,
        originalIndex: Int
    ): WeightedMarkEntry? {
        val rawTrim = mark.rawValue.trim()
        val hasPoint = mark.isPoint ||
            !mark.pointDate.isNullOrBlank() ||
            rawTrim.endsWith(".") ||
            rawTrim == "."
        if (hasPoint && !mark.isPointExpired) return null

        val effective = mark.effectiveValue
        if (effective !in 2..5) return null

        val safeWeight = if (mark.weight.isFinite() && mark.weight > 0.0) mark.weight else 1.0
        val parsed = parseMarkDate(mark.date) ?: parseMarkDate(mark.createdAt)
        return WeightedMarkEntry(
            subjectName = subjectName,
            mark = mark,
            value = effective,
            weight = safeWeight,
            parsedDate = parsed,
            originalIndex = originalIndex
        )
    }

    private fun computeAverage(entries: List<WeightedMarkEntry>, showWeighted: Boolean): Double {
        if (entries.isEmpty()) return 0.0
        return if (showWeighted) {
            val totalWeight = entries.sumOf { it.weight }
            if (totalWeight > 0.0) entries.sumOf { it.value * it.weight } / totalWeight else 0.0
        } else {
            entries.map { it.value.toDouble() }.average()
        }
    }

    private fun effectiveAvg(stat: ControlFormStat, showWeighted: Boolean): Double =
        if (showWeighted) stat.weightedAverage else stat.unweightedAverage

    private fun dayEffectiveAvg(stat: WeekdayRiskStat, showWeighted: Boolean): Double =
        if (showWeighted) stat.weightedAverage else stat.unweightedAverage

    private fun buildRunningAverageSeries(
        ordered: List<WeightedMarkEntry>,
        showWeighted: Boolean,
        maxPoints: Int
    ): List<Double> {
        if (ordered.isEmpty()) return emptyList()
        var sum = 0.0
        var weight = 0.0
        val running = ordered.map { entry ->
            val w = if (showWeighted) entry.weight else 1.0
            sum += entry.value * w
            weight += w
            if (weight > 0.0) sum / weight else entry.value.toDouble()
        }
        return if (running.size <= maxPoints) running else running.takeLast(maxPoints)
    }

    private fun isYearlySummaryPeriod(title: String): Boolean {
        val low = title.trim().lowercase(Locale("ru"))
        if (low.isBlank()) return false
        return low.contains("годов") ||
            low == "год" ||
            low.startsWith("год ") ||
            low.contains("итогов") ||
            low.contains("экзамен") ||
            low.contains("аттестат")
    }

    private fun buildPeriodSnapshot(
        period: SubjectPeriodInfo,
        limits: RoundingLimits,
        showWeighted: Boolean
    ): PeriodSnapshot? {
        val validMarks = period.marks.mapIndexedNotNull { idx, m -> toValidEntry("", m, idx) }
        val avgFromMarks = if (validMarks.isNotEmpty()) computeAverage(validMarks, showWeighted) else 0.0
        val avgFromValue = period.value.trim().replace(',', '.').toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val fixedInt = period.fixedValue?.trim()?.toIntOrNull()?.takeIf { it in 2..5 }

        val effectiveAverage = when {
            avgFromMarks > 0.0 -> avgFromMarks
            period.average.isFinite() && period.average > 0.0 -> period.average
            avgFromValue > 0.0 -> avgFromValue
            fixedInt != null -> fixedInt.toDouble()
            else -> 0.0
        }
        if (effectiveAverage <= 0.0 && fixedInt == null) return null

        val grade = fixedInt ?: limits.resolveFinalMark(effectiveAverage).takeIf { it in 2..5 } ?: return null
        val title = period.title.trim().ifBlank { "Период" }
        val count = if (validMarks.isNotEmpty()) validMarks.size else period.count.coerceAtLeast(0)

        return PeriodSnapshot(
            title = title,
            average = effectiveAverage,
            grade = grade,
            isFinalized = fixedInt != null,
            marksCount = count
        )
    }

    private fun inferExpectedTotalPeriods(
        academicPeriods: List<SubjectPeriodInfo>,
        activeCount: Int
    ): Int {
        val titles = academicPeriods.map { it.title.lowercase(Locale("ru")) }
        val fromCount = academicPeriods.size.coerceAtLeast(activeCount)
        return when {
            titles.any { it.contains("четверт") } -> maxOf(4, fromCount)
            titles.any { it.contains("триместр") } -> maxOf(3, fromCount)
            titles.any { it.contains("полугод") || it.contains("семестр") } -> maxOf(2, fromCount)
            titles.any { it.contains("модул") } -> maxOf(fromCount, if (fromCount <= 3) 3 else 5)
            else -> maxOf(fromCount, activeCount)
        }
    }

    private fun resolveFallbackYearlyGrade(
        subject: SubjectSummary,
        snapshots: List<PeriodSnapshot>,
        limits: RoundingLimits,
        showWeighted: Boolean
    ): Int? {
        subject.finalMark?.trim()?.toIntOrNull()?.takeIf { it in 2..5 }?.let { return it }
        if (snapshots.isNotEmpty()) {
            return roundHalfUpGrade(snapshots.map { it.grade.toDouble() }.average())
        }
        val avg = subject.getEffectiveAverage(showWeighted)
        if (!avg.isFinite() || avg <= 0.0) return null
        return limits.resolveFinalMark(avg).takeIf { it in 2..5 }
    }

    private fun roundHalfUpGrade(mean: Double): Int =
        floor(mean + 0.5 + EPS).toInt().coerceIn(2, 5)

    private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)

    private fun pluralizeSubjects(count: Int): String {
        val mod100 = count % 100
        val mod10 = count % 10
        return when {
            mod100 in 11..14 -> "предметов"
            mod10 == 1 -> "предмет"
            mod10 in 2..4 -> "предмета"
            else -> "предметов"
        }
    }

    private fun pluralizeSubjectsDative(count: Int): String {
        val mod100 = count % 100
        val mod10 = count % 10
        return when {
            mod100 in 11..14 -> "предметам"
            mod10 == 1 -> "предмету"
            else -> "предметам"
        }
    }
}
