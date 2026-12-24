package ru.mesh.expressive.feature.marks

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectSummary
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Период отслеживания дельт рейтинга одноклассников.
 */
enum class RatingDeltaPeriod(
    val id: String,
    val title: String
) {
    @SerializedName("SEMESTER")
    SEMESTER("SEMESTER", "Полугодие"),

    @SerializedName("MONTH")
    MONTH("MONTH", "Месяц"),

    @SerializedName("YEAR")
    YEAR("YEAR", "Год");

    companion object {
        fun fromId(raw: String?): RatingDeltaPeriod =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: YEAR
    }
}

data class ClassmateRatingSnapshotEntry(
    @SerializedName("personId")
    val personId: String = "",
    @SerializedName("displayName")
    val displayName: String = "",
    @SerializedName("averageMark")
    val averageMark: Double = 0.0,
    @SerializedName("rankPlace")
    val rankPlace: Int = 0,
    @SerializedName("isCurrentUser")
    val isCurrentUser: Boolean = false,
    @SerializedName("profileId")
    val profileId: Long = 0L
)

data class ClassmateRatingSnapshot(
    @SerializedName("dateIso")
    val dateIso: String = "",
    @SerializedName("period")
    val period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
    @SerializedName("subjectKey")
    val subjectKey: String = ClassmateRatingDeltaStore.SUBJECT_KEY_ALL,
    @SerializedName("entries")
    val entries: List<ClassmateRatingSnapshotEntry> = emptyList(),
    @SerializedName("recordedAtMs")
    val recordedAtMs: Long = 0L
)

data class InferredMarkPart(
    val mark: Int,
    val weight: Int
) {
    val formatted: String
        get() = "~$mark (×$weight)"
}

data class InferredMarkCandidate(
    val marks: List<InferredMarkPart>,
    val label: String,
    val estimatedPriorWeight: Int,
    val predictedAfterAvg: Double,
    val residual: Double,
    val isExactRound2Match: Boolean,
    val score: Double,
    val evidenceTables: List<String> = emptyList(),
    val attributedSubjectKey: String? = null,
    val attributedSubjectName: String? = null,
    val multiTableConfidence: Double = 0.0
)

data class InferredRatingDeltaResult(
    val hasChange: Boolean,
    val beforeAvg: Double,
    val afterAvg: Double,
    val delta: Double,
    val period: RatingDeltaPeriod,
    val candidates: List<InferredMarkCandidate>,
    val includesUnwrittenWorkHint: Boolean,
    val unwrittenWorkNote: String?,
    val disclaimer: String,
    val evidenceTables: List<String> = emptyList(),
    val attributedSubjects: List<String> = emptyList(),
    val gapDays: Int = 1,
    val isCrossChecked: Boolean = false,
    val hasManualAnchor: Boolean = false,
    val manualAnchor: ManualMarkAnchor? = null,
    val subgroupMatched: Boolean = false,
    val isDebtMakeUp: Boolean = false,
    val rankProbeTightened: Boolean = false
)

data class ClassmateRatingDelta(
    val studentKey: String,
    val personId: String,
    val profileId: Long,
    val displayName: String,
    val isCurrentUser: Boolean,
    val period: RatingDeltaPeriod,
    val subjectKey: String,
    val dateBefore: String,
    val dateAfter: String,
    val beforeAvg: Double,
    val afterAvg: Double,
    val delta: Double,
    val rankBefore: Int,
    val rankAfter: Int,
    val rankDelta: Int,
    val inference: InferredRatingDeltaResult,
    val evidenceTables: List<String> = emptyList(),
    val attributedSubjects: List<String> = emptyList(),
    val gapDays: Int = 1,
    val hasManualAnchor: Boolean = false,
    val manualAnchor: ManualMarkAnchor? = null,
    val subgroupMatched: Boolean = false,
    val isDebtMakeUp: Boolean = false,
    val rankProbeTightened: Boolean = false
)

/**
 * Вероятный целочисленный состав оценок (суммы весов по каждому номиналу 5/4/3/2)
 * для пары (N, S), удовлетворяющий:
 *   count5 + count4 + count3 + count2 == totalWeight
 *   5*count5 + 4*count4 + 3*count3 + 2*count2 == weightedSum
 */
data class SubjectMarkComposition(
    val count5: Int,
    val count4: Int,
    val count3: Int,
    val count2: Int,
    val totalWeight: Int,
    val weightedSum: Int
) {
    val formatted: String
        get() {
            val parts = buildList {
                if (count5 > 0) add("$count5×«5»")
                if (count4 > 0) add("$count4×«4»")
                if (count3 > 0) add("$count3×«3»")
                if (count2 > 0) add("$count2×«2»")
            }
            return if (parts.isEmpty()) "—" else "≈ ${parts.joinToString(", ")}"
        }
}

/**
 * Строгие математические (целочисленные) границы количества оценок каждого номинала
 * для фиксированной пары (N, S).
 */
data class MarkCompositionBounds(
    val minFives: Int,
    val maxFives: Int,
    val minFours: Int,
    val maxFours: Int,
    val minThrees: Int,
    val maxThrees: Int,
    val minTwos: Int,
    val maxTwos: Int
)

/**
 * Результат МЕХАНИКИ №1 — рассекречивание количества оценок (суммы весов N)
 * и состава оценок по предмету на основе решётки рациональных дробей round2(S / N) == a
 * и пересечения переходов по нескольким дням.
 */
data class SubjectMarksDeanonResult(
    val isValid: Boolean,
    val latestAvg: Double,
    val estimatedWeightSum: Int,
    val estimatedWeightedSum: Int,
    val feasibleNList: List<Int>,
    val allLatticeFeasibleN: List<Int>,
    val feasibleNFormatted: String,
    val confidence: String,
    val typicalComposition: String,
    val composition: SubjectMarkComposition?,
    val minFives: Int,
    val maxFives: Int,
    val minTwos: Int,
    val maxTwos: Int,
    val bounds: MarkCompositionBounds,
    val inferredTransitionSteps: List<String>,
    val snapshotsUsed: Int,
    val trajectoryResult: CumulativeTrajectoryResult? = null,
    val isExactTrajectory: Boolean = false,
    val evidenceTables: List<String> = emptyList(),
    val continuousWindowStartDate: String? = null,
    val skippedLargeGapsCount: Int = 0,
    val hasManualAnchor: Boolean = false,
    val subgroupMatched: Boolean = false,
    val isDebtMakeUp: Boolean = false,
    val rankProbeTightened: Boolean = false
)

/**
 * Уровень уверенности на конкретном шаге кумулятивной траектории.
 */
enum class TrajectoryStepConfidence {
    HIGH,
    MEDIUM,
    LOW
}

/**
 * Тип события в восстановленной хронологической траектории оценок одноклассника.
 */
enum class TrajectoryEventKind {
    ADDED,
    EDITED,
    DELETED,
    NEUTRAL_INFERRED,
    PERIOD_RESET
}

/**
 * Восстановленное событие оценки на конкретную дату (выставление, скрытая нейтральная оценка,
 * исправление учителем, удаление оценки или сброс учебного периода).
 */
data class ReconstructedMarkEvent(
    val dateIso: String,
    val beforeAvg: Double,
    val afterAvg: Double,
    val kind: TrajectoryEventKind,
    val marks: List<InferredMarkPart>,
    val previousMark: InferredMarkPart? = null,
    val cumulativeSum: Int,
    val cumulativeWeight: Int,
    val confidence: TrajectoryStepConfidence,
    val confidenceScore: Double,
    val overallConfirmed: Boolean = false
) {
    val formattedStep: String
        get() {
            val datePrefix = if (dateIso.isNotBlank()) "$dateIso: " else ""
            val beforeStr = String.format(Locale.US, "%.2f", beforeAvg)
            val afterStr = String.format(Locale.US, "%.2f", afterAvg)
            val marksText = marks.joinToString(", ") { "+${it.mark} (×${it.weight})" }
            return when (kind) {
                TrajectoryEventKind.ADDED -> "$datePrefix$beforeStr → $afterStr: $marksText"
                TrajectoryEventKind.NEUTRAL_INFERRED -> "$datePrefix$beforeStr (нейтральная): $marksText"
                TrajectoryEventKind.EDITED -> {
                    val prev = previousMark?.let { "${it.mark} (×${it.weight})" } ?: "?"
                    val next = marks.firstOrNull()?.let { "${it.mark} (×${it.weight})" } ?: "?"
                    "$datePrefix$beforeStr → $afterStr: правка $prev → $next"
                }
                TrajectoryEventKind.DELETED -> {
                    val prev = previousMark?.let { "${it.mark} (×${it.weight})" } ?: "?"
                    "$datePrefix$beforeStr → $afterStr: удалена $prev"
                }
                TrajectoryEventKind.PERIOD_RESET -> "${datePrefix}сброс периода → $afterStr: $marksText"
            }
        }
}

/**
 * Активная восстановленная оценка в текущем периоде (для отображения в «Чужом дневнике»).
 */
data class ReconstructedDiaryMark(
    val dateIso: String,
    val mark: Int,
    val weight: Int,
    val kind: TrajectoryEventKind,
    val confidence: TrajectoryStepConfidence,
    val confidenceScore: Double,
    val previousMark: InferredMarkPart? = null,
    val overallConfirmed: Boolean = false
)

/**
 * Результат точного кумулятивного солвера траектории `(S, W)` от начала учебного периода (1 сентября).
 */
data class CumulativeTrajectoryResult(
    val isValid: Boolean,
    val startedFromZero: Boolean,
    val totalSum: Int,
    val totalWeight: Int,
    val latestAvg: Double,
    val events: List<ReconstructedMarkEvent>,
    val activeMarks: List<ReconstructedDiaryMark>,
    val exactComposition: SubjectMarkComposition?,
    val overallConfidenceScore: Double,
    val confidence: String,
    val survivingBeamSize: Int,
    val feasibleNList: List<Int>,
    val allFeasibleN: List<Int>,
    val hasExactUniqueTerminalState: Boolean,
    val periodResetDates: List<String>,
    val usedEditOrDelete: Boolean,
    val usedUnmodeledFallback: Boolean,
    val twoMarkSteps: Int,
    val snapshotsUsed: Int
)

/**
 * Агрегированная запись по одному предмету для UI «Чужой дневник».
 */
data class ClassmateSubjectDiaryEntry(
    val subjectId: Long,
    val subjectName: String,
    val currentAvg: Double,
    val currentRank: Int?,
    val marks: List<ReconstructedDiaryMark>,
    val events: List<ReconstructedMarkEvent>,
    val estimatedTotalWeight: Int?,
    val estimatedTotalSum: Int? = null,
    val confidence: String,
    val confidenceScore: Double = 0.0,
    val daysTracked: Int,
    val composition: SubjectMarkComposition? = null,
    val isExactTrajectory: Boolean = false
)

/**
 * Находка изменения по конкретному предмету в рамках кросс-предметного анализа.
 */
data class SubjectDeltaFinding(
    val subjectId: String,
    val subjectName: String,
    val beforeAvg: Double,
    val afterAvg: Double,
    val delta: Double,
    val isHiddenWorkNotWrittenByUser: Boolean,
    val inferredMarksSummary: String,
    val inference: InferredRatingDeltaResult,
    val explanation: String
)

/**
 * Результат МЕХАНИКИ №2 — кросс-предметный поиск скрытых работ (работ, которые пользователь НЕ писал).
 */
data class CrossSubjectHiddenMarkReport(
    val overallChanged: Boolean,
    val overallBefore: Double,
    val overallAfter: Double,
    val overallDelta: Double,
    val period: RatingDeltaPeriod,
    val findings: List<SubjectDeltaFinding>,
    val hiddenFindings: List<SubjectDeltaFinding>,
    val isHiddenWorkNotWrittenByUser: Boolean,
    val summaryText: String,
    val overallFallbackInference: InferredRatingDeltaResult?
)

/**
 * Режим округления среднего балла до 2 знаков после запятой (калибруется по журналу пользователя).
 */
enum class AverageRoundingMode {
    HALF_UP,
    HALF_EVEN
}

/**
 * Закреплённый пользователем факт оценки одноклассника (ручной якорь для жёсткой фиксации
 * и прямого/обратного каскада ограничений `(S, W)` по соседним дням).
 */
data class ManualMarkAnchor(
    val studentKey: String,
    val subjectKey: String,
    val date: String,
    val markValue: Int,
    val weight: Int = 1,
)

/**
 * Суженный интервал точного неокруглённого среднего балла одноклассника,
 * полученный из порядка позиций в рейтинге среди учеников с одинаковым округлённым баллом.
 */
data class RankProbeInterval(
    val roundedAvg: Double,
    val lowExact: Double,
    val highExact: Double,
    val tightenedByUser: Boolean = false,
    val tightenedBySwap: Boolean = false,
    val swapDirection: Int = 0
) {
    fun contains(exactAvg: Double, eps: Double = 1e-9): Boolean =
        exactAvg >= lowExact - eps && exactAvg <= highExact + eps
}

/**
 * Открытая или закрытая досдача контрольной работы (`weight >= 2`),
 * пропущенной учеником в день массового скачка его подгруппы.
 */
data class PendingWorkDebt(
    val studentKey: String,
    val subjectKey: String,
    val weight: Int,
    val missedDate: String,
    val resolvedDate: String? = null
)

/**
 * Событие изменения балла одноклассника за день в 30-дневной хронологии («Сыщик одноклассника»).
 */
data class StudentHistoryChangeEvent(
    val dateBefore: String,
    val dateAfter: String,
    val beforeAvg: Double,
    val afterAvg: Double,
    val delta: Double,
    val rankBefore: Int,
    val rankAfter: Int,
    val inferredMarksSummary: String,
    val attributedSubjectName: String? = null,
    val evidenceTables: List<String> = emptyList(),
    val gapDays: Int = 1,
    val isNeutralConfirmed: Boolean = false,
    val hasManualAnchor: Boolean = false,
    val manualAnchor: ManualMarkAnchor? = null,
    val subgroupMatched: Boolean = false,
    val isDebtMakeUp: Boolean = false,
    val rankProbeTightened: Boolean = false
)

typealias StudentTimelineEntry = StudentHistoryChangeEvent

/**
 * Непрерывный сегмент дневных снимков без крупных пропусков (`gapDays <= MAX_CONTINUOUS_GAP_DAYS`).
 */
data class ContinuousSegment(
    val points: List<DatedRatingPoint>,
    val precedingGapDays: Int
)

/**
 * Способ расчёта общего среднего балла на сервере МЭШ (калибруется по журналу текущего пользователя).
 */
enum class OverallAggregationFormula {
    WEIGHTED_ALL_MARKS,
    AVG_OF_SUBJECT_AVGS,
    AVG_OF_ROUNDED_SUBJECT_AVGS,
    UNKNOWN
}

/**
 * Результат самокалибровки формулы общего рейтинга МЭШ и режима округления по собственным оценкам пользователя.
 */
data class OverallFormulaCalibration(
    val formula: OverallAggregationFormula,
    val formulaByPeriod: Map<RatingDeltaPeriod, OverallAggregationFormula> = emptyMap(),
    val userWeightSumYear: Int = 0,
    val userWeightSumSemester: Int = 0,
    val userWeightSumMonth: Int = 0,
    val activeSubjectsCount: Int = 0,
    val residualError: Double = 0.0,
    val roundingMode: AverageRoundingMode = AverageRoundingMode.HALF_UP
)

/**
 * Календарь точных весов работ из собственного журнала пользователя (по предмету и дате).
 */
data class UserWorkWeightCalendar(
    val weightsBySubjectAndDate: Map<String, Map<String, List<Int>>>,
    val allWeightsByDate: Map<String, List<Int>>,
    val subjectWeightSumsByPeriod: Map<RatingDeltaPeriod, Map<String, Int>>,
    val overallWeightSumsByPeriod: Map<RatingDeltaPeriod, Int>,
    val activeSubjectsCount: Int
) {
    fun weightsForSubjectNearDate(
        subjectKey: String,
        dateIso: String,
        toleranceDays: Int = 1
    ): List<Int> {
        val byDate = weightsBySubjectAndDate[subjectKey] ?: return emptyList()
        if (byDate.isEmpty() || dateIso.length != 10) return emptyList()
        byDate[dateIso]?.takeIf { it.isNotEmpty() }?.let { return it }
        for (offset in 1..toleranceDays.coerceIn(0, 3)) {
            ClassmateRatingDeltaStore.shiftIsoDatePublic(dateIso, -offset)?.let { prev ->
                byDate[prev]?.takeIf { it.isNotEmpty() }?.let { return it }
            }
            ClassmateRatingDeltaStore.shiftIsoDatePublic(dateIso, offset)?.let { next ->
                byDate[next]?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return emptyList()
    }

    fun weightsForAnySubjectNearDate(
        dateIso: String,
        toleranceDays: Int = 1
    ): List<Int> {
        if (allWeightsByDate.isEmpty() || dateIso.length != 10) return emptyList()
        allWeightsByDate[dateIso]?.takeIf { it.isNotEmpty() }?.let { return it }
        for (offset in 1..toleranceDays.coerceIn(0, 3)) {
            ClassmateRatingDeltaStore.shiftIsoDatePublic(dateIso, -offset)?.let { prev ->
                allWeightsByDate[prev]?.takeIf { it.isNotEmpty() }?.let { return it }
            }
            ClassmateRatingDeltaStore.shiftIsoDatePublic(dateIso, offset)?.let { next ->
                allWeightsByDate[next]?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return emptyList()
    }

    fun subjectWeightSum(subjectKey: String, period: RatingDeltaPeriod): Int =
        subjectWeightSumsByPeriod[period]?.get(subjectKey) ?: 0

    fun overallWeightSum(period: RatingDeltaPeriod): Int =
        overallWeightSumsByPeriod[period] ?: 0
}

/**
 * Точка многодневного ряда рейтинга конкретного ученика по дате.
 */
data class DatedRatingPoint(
    val dateIso: String,
    val averageMark: Double,
    val rankPlace: Int
)

/**
 * Когортный сигнал по классу на конкретную дату (доля одноклассников с изменившимся средним баллом).
 */
data class CohortDaySignal(
    val changedFraction: Double,
    val dominantWeight: Int = 0
)

/**
 * Одно допустимое целочисленное состояние `(S, W)` ученика непосредственно перед датой `dateBefore`,
 * полученное точным пересечением решётки рациональных дробей по непрерывной многодневной истории.
 */
data class PriorRationalState(
    val sum: Int,
    val weight: Int,
    val probability: Double,
    val negLogPrior: Double,
    val pathPenalty: Double
)

/**
 * Апостериорное распределение допустимых целочисленных пар `(S_prev, W_prev)` ученика на дату `dateBefore`.
 */
data class StudentPriorStateDistribution(
    val studentKey: String,
    val dateBefore: String,
    val avgBefore: Double,
    val states: List<PriorRationalState>,
    val historyDaysUsed: Int,
    val transitionsUsed: Int,
    val exactPinnedWeight: Int?,
    val modalWeight: Int,
    val minWeight: Int,
    val maxWeight: Int,
    val usedHistory: Boolean
)

/**
 * Движок полного рассекречивания оценок одноклассников по рейтингу (Год / Полугодие / Месяц):
 * - Персистентное хранилище до 45 дней снимков (общий рейтинг и каждый предмет subjectId).
 * - МЕХАНИКА №1: `deAnonymizeSubjectMarks` — теоретико-числовая решётка рациональных дробей
 *   `round2(S / N) == a`, пересечение многодневных переходов, точные границы `minFives..maxFives` /
 *   `minTwos..maxTwos` и наиболее вероятный состав оценок.
 * - МЕХАНИКА №2: `detectCrossSubjectHiddenMarks` — кросс-предметный поиск скрытых работ,
 *   которые текущий пользователь не писал.
 * - МЕХАНИКА №3: `inferMarksFromRatingDelta` — инференс дельт за Год / Полугодие / Месяц.
 *
 * Полностью null-safe по Context для чистых JVM юнит-тестов.
 */
object ClassmateRatingDeltaStore {

    const val PREFS_NAME = "classmate_rating_delta_v1"
    const val MANUAL_ANCHORS_PREFS_NAME = "classmate_manual_anchors_v1"
    private const val KEY_SNAPSHOTS_JSON = "snapshots_envelope_v1"
    private const val KEY_MANUAL_ANCHORS_JSON = "manual_anchors_v1"
    const val HISTORY_FILE_NAME = "classmate_rating_history_v1.json"
    const val SUBJECT_KEY_ALL = "ALL"
    const val MAX_DAYS_PER_SERIES = 45
    const val MAX_DAYS_PER_YEAR_SERIES = 300
    const val MAX_CONTINUOUS_GAP_DAYS = 5
    const val DELTA_EPS = 0.005

    const val CONFIDENCE_EXACT = "Точно"
    const val CONFIDENCE_HIGH = "Высокая"
    const val CONFIDENCE_MEDIUM = "Средняя"

    const val EVIDENCE_SUBJECT = "Предмет"
    const val EVIDENCE_SUBJECT_NEUTRAL = "Предмет (нейтр.)"
    const val EVIDENCE_OVERALL_YEAR = "Общий (Год)"
    const val EVIDENCE_OVERALL_SEMESTER = "Общий (Полугодие)"
    const val EVIDENCE_OVERALL_MONTH = "Общий (Мес)"
    const val EVIDENCE_USER_JOURNAL = "Ваш журнал"
    const val EVIDENCE_CLASS_COHORT = "Класс"
    const val EVIDENCE_RANK_ORDER = "Порядок в рейтинге"
    const val EVIDENCE_SUBGROUP = "Подгруппа"
    const val EVIDENCE_DEBT_MAKEUP = "Досдача КР"
    const val EVIDENCE_MANUAL_ANCHOR = "Ручной якорь"

    const val UNWRITTEN_WORK_HINT =
        "Возможна оценка за работу, которой нет в вашем журнале (вы её не писали)"

    const val OVERALL_CHANGED_NO_SUBJECT_DELTA_HINT =
        "Изменился общий балл (возможна оценка по предмету/работе, которой нет в вашем журнале)"

    const val GENERAL_DISCLAIMER =
        "Расчёт основан на решётке дробей round2(S/N) и изменении рейтинга: у одноклассника также могла быть пересдача, доп. опрос или работа другой подгруппы."

    private val gson = Gson()
    private val lock = Any()

    @Volatile
    private var inMemorySnapshots: List<ClassmateRatingSnapshot> = emptyList()

    @Volatile
    private var inMemoryLoaded: Boolean = false

    @Volatile
    private var loadedFilesDirPath: String? = null

    @Volatile
    private var inMemoryManualAnchors: List<ManualMarkAnchor> = emptyList()

    @Volatile
    private var manualAnchorsLoaded: Boolean = false

    fun maxDaysForPeriod(period: RatingDeltaPeriod): Int = when (period) {
        RatingDeltaPeriod.YEAR -> MAX_DAYS_PER_YEAR_SERIES
        RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.MONTH -> MAX_DAYS_PER_SERIES
    }

    // Nullable DTOs for crash-free Gson deserialization
    private data class SnapshotEnvelopeDto(
        @SerializedName("snapshots") val snapshots: List<SnapshotDto?>? = null
    )

    private data class SnapshotDto(
        @SerializedName("dateIso") val dateIso: String? = null,
        @SerializedName("period") val period: String? = null,
        @SerializedName("subjectKey") val subjectKey: String? = null,
        @SerializedName("entries") val entries: List<SnapshotEntryDto?>? = null,
        @SerializedName("recordedAtMs") val recordedAtMs: Long? = null
    )

    private data class SnapshotEntryDto(
        @SerializedName("personId") val personId: String? = null,
        @SerializedName("displayName") val displayName: String? = null,
        @SerializedName("averageMark") val averageMark: Double? = null,
        @SerializedName("rankPlace") val rankPlace: Int? = null,
        @SerializedName("isCurrentUser") val isCurrentUser: Boolean? = null,
        @SerializedName("profileId") val profileId: Long? = null
    )

    private data class LatticePathState(
        val n: Int,
        val s: Int,
        val penalty: Double,
        val twoMarkSteps: Int,
        val steps: List<String>
    )

    private data class SingleMarkOption(
        val mark: Int,
        val weight: Int,
        val deltaSum: Int,
        val priorCost: Double
    )

    private data class TwoMarkOption(
        val m1: Int,
        val w1: Int,
        val m2: Int,
        val w2: Int,
        val deltaSum: Int,
        val deltaWeight: Int,
        val priorCost: Double
    )

    private data class ThreeMarkOption(
        val m1: Int,
        val w1: Int,
        val m2: Int,
        val w2: Int,
        val m3: Int,
        val w3: Int,
        val deltaSum: Int,
        val deltaWeight: Int,
        val priorCost: Double
    )

    private class TrajectoryNode(
        val prev: TrajectoryNode?,
        val stepIndex: Int,
        val event: ReconstructedMarkEvent,
        val epochDay: Long = Long.MIN_VALUE
    )

    private class CoupledBeamState(
        val sum: Int,
        val weight: Int,
        val semActive: Boolean,
        val semSum: Int,
        val semWeight: Int,
        val monthActive: Boolean,
        val monthSum: Int,
        val monthWeight: Int,
        val cost: Double,
        val quadrantCounts: ShortArray, // 80 slots: 4 quadrants (Q11, Q10, Q01, Q00) * 20 (mark 2..5 x weight 1..5)
        val tail: TrajectoryNode?,
        val twoMarkSteps: Int,
        val usedEditOrDelete: Boolean,
        val usedUnmodeledFallback: Boolean,
        val resetDates: List<String>
    )

    private class AlignedTimelineStep(
        val dateIso: String,
        val epochDay: Long,
        val priObs: Double,          // OBS_MISSING, 0.0, or [2.00..5.00]
        val prevPriObs: Double,      // most recent non-missing priObs before this step (or 0.0)
        val prevPriDate: String,
        val semObs: Double,          // OBS_MISSING, 0.0, or [2.00..5.00]
        val prevSemObs: Double,
        val prevSemDate: String,
        val monthObs: Double,        // OBS_MISSING, 0.0, or [2.00..5.00]
        val prevMonthObs: Double,
        val prevMonthDate: String,
        val overallChanged: Boolean,
        val isOrphanOverallChange: Boolean,
        val overallNeutralBonus: Double,
        val cohortChangedFraction: Double,
        val cohortDominantWeight: Int
    )

    private class SingleAuxEvalResult(
        val active: Boolean,
        val sum: Int,
        val weight: Int,
        val counts: ShortArray,
        val costDelta: Double,
        val confirmed: Boolean,
        val usedDesync: Boolean
    )

    private class AuxEvalResult(
        val semActive: Boolean,
        val semSum: Int,
        val semWeight: Int,
        val monthActive: Boolean,
        val monthSum: Int,
        val monthWeight: Int,
        val counts: ShortArray,
        val auxCostDelta: Double,
        val auxConfirmed: Boolean,
        val usedAnyDesync: Boolean
    )

    private const val OBS_MISSING = -1.0
    private const val Q_11 = 0 // inSem=1, inMonth=1 (YEAR, SEM, MONTH)
    private const val Q_10 = 1 // inSem=1, inMonth=0 (YEAR, SEM)
    private const val Q_01 = 2 // inSem=0, inMonth=1 (YEAR, MONTH)
    private const val Q_00 = 3 // inSem=0, inMonth=0 (YEAR only)
    private const val SLOTS_PER_QUADRANT = 20
    private const val QUADRANT_ARRAY_SIZE = 80

    private const val TRAJECTORY_MATCH_TOL = 0.0051
    private const val TRAJECTORY_HARD_TOL = 0.00551
    private const val TRAJECTORY_FLAT_EPS = 0.001
    private const val TRAJECTORY_NEUTRAL_MARK_COST = 0.72
    private const val TRAJECTORY_NEUTRAL_TWO_MARK_COST = 1.65
    private const val TRAJECTORY_ROUNDING_MASKED_EXTRA_COST = 0.30
    private const val TRAJECTORY_BACKDATED_ADD_COST = 1.35
    private const val TRAJECTORY_TWO_MARK_DAY_COST = 3.20
    private const val TRAJECTORY_EDIT_VALUE_COST = 3.60
    private const val TRAJECTORY_DELETE_COST = 3.80
    private const val TRAJECTORY_EDIT_WEIGHT_COST = 3.90
    private const val TRAJECTORY_TRANSIENT_ZERO_SKIP_COST = 4.20
    private const val TRAJECTORY_EDIT_BOTH_COST = 4.50
    private const val TRAJECTORY_THREE_MARK_DAY_COST = 5.10
    private const val TRAJECTORY_DELETE_AND_ADD_COST = 5.20
    private const val TRAJECTORY_EDIT_AND_ADD_COST = 5.40
    private const val TRAJECTORY_DOUBLE_EDIT_COST = 5.80
    private const val TRAJECTORY_UNMODELED_FALLBACK_COST = 8.00
    private const val TRAJECTORY_BOUNDARY_RESET_COST = 1.80
    private const val TRAJECTORY_NON_BOUNDARY_RESET_COST = 3.80
    private const val TRAJECTORY_OVERALL_CONFIRM_BONUS = 0.40
    private const val TRAJECTORY_ORPHAN_OVERALL_EXTRA_BONUS = 0.35
    private const val TRAJECTORY_OTHER_SUBJ_OVERALL_BONUS = 0.10
    private const val TRAJECTORY_AUX_SUBJECT_CONFIRM_BONUS = 0.50
    private const val TRAJECTORY_COHORT_CONFIRM_BONUS = 0.18
    private const val TRAJECTORY_AUX_DESYNC_COST = 6.80
    private const val TRAJECTORY_AUX_LAG_COST = 1.90
    private const val TRAJECTORY_AUX_UNWEIGHTED_COST = 1.50
    private const val TRAJECTORY_AUX_ROLLING30_EXIT_COST = 0.05
    private const val TRAJECTORY_AUX_EARLY_EXIT_COST = 1.35
    private const val TRAJECTORY_AUX_TRANSIENT_ZERO_COST = 2.20
    private const val TRAJECTORY_AUX_MODULAR_SEM_RESET_COST = 1.60

    private val highWeightMarkOptions: List<SingleMarkOption> = buildList {
        for (m in 5 downTo 2) {
            for (w in 4..5) {
                add(
                    SingleMarkOption(
                        mark = m,
                        weight = w,
                        deltaSum = m * w,
                        priorCost = markValuePriorCost(m) + markWeightPriorCost(w, isInitialDay = false)
                    )
                )
            }
        }
    }

    private val singleMarkOptions: List<SingleMarkOption> = buildList {
        for (m in 5 downTo 2) {
            for (w in 1..3) {
                add(
                    SingleMarkOption(
                        mark = m,
                        weight = w,
                        deltaSum = m * w,
                        priorCost = markValuePriorCost(m) + markWeightPriorCost(w, isInitialDay = false)
                    )
                )
            }
        }
    }

    private val twoMarkOptions: List<TwoMarkOption> = buildList {
        for (m1 in 5 downTo 2) {
            for (w1 in 1..3) {
                for (m2 in m1 downTo 2) {
                    for (w2 in 1..3) {
                        if (m2 == m1 && w2 > w1) continue
                        val cost = markValuePriorCost(m1) +
                            markWeightPriorCost(w1, isInitialDay = false) +
                            markValuePriorCost(m2) +
                            markWeightPriorCost(w2, isInitialDay = false)
                        add(
                            TwoMarkOption(
                                m1 = m1,
                                w1 = w1,
                                m2 = m2,
                                w2 = w2,
                                deltaSum = m1 * w1 + m2 * w2,
                                deltaWeight = w1 + w2,
                                priorCost = cost
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Предвычисленная компактная таблица 3-оценочных дневных пакетов (~115 уникальных `(ΔS, ΔW)`),
     * сохраняющая наиболее парсимонийную комбинацию для каждой пары `(ΔS, ΔW)`.
     */
    private val threeMarkOptions: List<ThreeMarkOption> = run {
        val bestByDelta = LinkedHashMap<Long, ThreeMarkOption>()
        val n = singleMarkOptions.size
        for (i in 0 until n) {
            val a = singleMarkOptions[i]
            for (j in i until n) {
                val b = singleMarkOptions[j]
                for (k in j until n) {
                    val c = singleMarkOptions[k]
                    val dSum = a.deltaSum + b.deltaSum + c.deltaSum
                    val dW = a.weight + b.weight + c.weight
                    val cost = a.priorCost + b.priorCost + c.priorCost
                    val key = trajectoryStateKey(dSum, dW)
                    val existing = bestByDelta[key]
                    if (existing == null || cost < existing.priorCost - 1e-9) {
                        bestByDelta[key] = ThreeMarkOption(
                            m1 = a.mark,
                            w1 = a.weight,
                            m2 = b.mark,
                            w2 = b.weight,
                            m3 = c.mark,
                            w3 = c.weight,
                            deltaSum = dSum,
                            deltaWeight = dW,
                            priorCost = cost
                        )
                    }
                }
            }
        }
        bestByDelta.values.sortedBy { it.priorCost }
    }

    fun subjectKeyFor(subjectId: Long?): String =
        if (subjectId == null || subjectId <= 0L) SUBJECT_KEY_ALL else "SUBJ_$subjectId"

    fun subjectIdFromKey(subjectKey: String?): Long? {
        val raw = subjectKey?.trim().orEmpty()
        if (raw.startsWith("SUBJ_", ignoreCase = true)) {
            return raw.substring(5).toLongOrNull()
        }
        return raw.toLongOrNull()
    }

    fun normalizeSubjectKey(subjectKey: String?): String =
        subjectKey?.trim()?.takeIf { it.isNotBlank() } ?: SUBJECT_KEY_ALL

    fun todayIso(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun round2(value: Double): Double {
        if (!value.isFinite()) return 0.0
        val sign = if (value < 0.0) -1.0 else 1.0
        return sign * floor(abs(value) * 100.0 + 0.5 + 1e-9) / 100.0
    }

    fun round2(value: Double, mode: AverageRoundingMode): Double {
        if (!value.isFinite()) return 0.0
        return when (mode) {
            AverageRoundingMode.HALF_UP -> round2(value)
            AverageRoundingMode.HALF_EVEN -> {
                val absScaled = abs(value) * 100.0
                val fl = floor(absScaled)
                val frac = absScaled - fl
                val rounded = when {
                    abs(frac - 0.5) <= 1e-9 -> {
                        val flLong = fl.toLong()
                        if (flLong % 2L == 0L) fl else fl + 1.0
                    }
                    frac > 0.5 -> fl + 1.0
                    else -> fl
                }
                val sign = if (value < 0.0) -1.0 else 1.0
                sign * rounded / 100.0
            }
        }
    }

    fun round2Fraction(
        sum: Int,
        weight: Int,
        mode: AverageRoundingMode = AverageRoundingMode.HALF_UP
    ): Double {
        if (weight <= 0) return 0.0
        val sign = if (sum < 0) -1.0 else 1.0
        val absScaled = abs(sum).toLong() * 100L
        val w = weight.toLong()
        val q = absScaled / w
        val r = absScaled % w
        val cmp = (r * 2L).compareTo(w)
        val rounded = when {
            cmp < 0 -> q
            cmp > 0 -> q + 1L
            mode == AverageRoundingMode.HALF_UP -> q + 1L
            else -> if (q % 2L == 0L) q else q + 1L
        }
        return sign * (rounded.toDouble() / 100.0)
    }

    fun weightRangeFor(period: RatingDeltaPeriod): IntRange = when (period) {
        RatingDeltaPeriod.MONTH -> 6..20
        RatingDeltaPeriod.SEMESTER -> 15..50
        RatingDeltaPeriod.YEAR -> 35..120
    }

    fun defaultWeightCountFor(period: RatingDeltaPeriod): Int = when (period) {
        RatingDeltaPeriod.MONTH -> 12
        RatingDeltaPeriod.SEMESTER -> 28
        RatingDeltaPeriod.YEAR -> 65
    }

    fun defaultSubjectWeightCountFor(period: RatingDeltaPeriod): Int = when (period) {
        RatingDeltaPeriod.MONTH -> 5
        RatingDeltaPeriod.SEMESTER -> 10
        RatingDeltaPeriod.YEAR -> 22
    }

    fun studentKey(item: AcademicClassRankItem): String =
        studentKey(item.personId, item.profileId, item.displayName)

    fun studentKey(entry: ClassmateRatingSnapshotEntry): String =
        studentKey(entry.personId, entry.profileId, entry.displayName)

    fun studentKey(personId: String, profileId: Long, displayName: String): String {
        val cleanPid = personId.trim()
        if (cleanPid.isNotBlank()) return "pid:$cleanPid"
        if (profileId > 0L) return "prof:$profileId"
        return "name:${displayName.trim().lowercase(Locale.getDefault())}"
    }

    /**
     * Эвристическая оценка суммарного веса оценок ученика за период по журналу текущего пользователя.
     */
    fun estimateWeightCount(
        period: RatingDeltaPeriod,
        userMarks: List<MarkItem>,
        todayIso: String = todayIso()
    ): Int {
        val range = weightRangeFor(period)
        val validMarks = userMarks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
        if (validMarks.isEmpty()) return defaultWeightCountFor(period)

        val lookbackDays = when (period) {
            RatingDeltaPeriod.MONTH -> 30
            RatingDeltaPeriod.SEMESTER -> 130
            RatingDeltaPeriod.YEAR -> 365
        }
        val cutoffIso = shiftIsoDate(todayIso, -lookbackDays)
        val scopedMarks = if (cutoffIso != null) {
            validMarks.filter { mark ->
                val d = cleanIsoDate(mark.date)
                d.isBlank() || d >= cutoffIso
            }
        } else {
            validMarks
        }

        val effectiveMarks = scopedMarks.ifEmpty { validMarks }
        val totalWeight = effectiveMarks.sumOf { it.weight.coerceIn(1.0, 5.0) }.roundToInt()
        if (totalWeight <= 0) return defaultWeightCountFor(period)
        return totalWeight.coerceIn(range.first, range.last)
    }

    /**
     * Считает сумму весов оценок текущего пользователя по конкретному предмету
     * как ориентир `N_user` для МЕХАНИКИ №1 (`deAnonymizeSubjectMarks`).
     */
    fun computeUserSubjectWeightSum(
        subject: SubjectSummary?,
        period: RatingDeltaPeriod,
        todayIso: String = todayIso()
    ): Int {
        if (subject == null) return 0
        val allValid = subject.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
        if (allValid.isEmpty()) return 0

        val scoped = when (period) {
            RatingDeltaPeriod.YEAR -> allValid
            RatingDeltaPeriod.MONTH -> {
                val cutoff = shiftIsoDate(todayIso, -30)
                if (cutoff != null) {
                    allValid.filter { m ->
                        val d = cleanIsoDate(m.date)
                        d.isBlank() || d >= cutoff
                    }.ifEmpty { allValid }
                } else {
                    allValid
                }
            }
            RatingDeltaPeriod.SEMESTER -> {
                val activePeriod = subject.periods.firstOrNull { p ->
                    p.startDate.isNotBlank() && p.endDate.isNotBlank() && todayIso in p.startDate..p.endDate
                } ?: subject.periods.lastOrNull { it.marks.isNotEmpty() || it.average > 0.0 }
                val periodMarks = activePeriod?.marks
                    ?.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
                    .orEmpty()
                if (periodMarks.isNotEmpty()) {
                    periodMarks
                } else if (activePeriod != null && activePeriod.startDate.isNotBlank() && activePeriod.endDate.isNotBlank()) {
                    allValid.filter { m ->
                        val d = cleanIsoDate(m.date)
                        d.isNotBlank() && d in activePeriod.startDate..activePeriod.endDate
                    }.ifEmpty { allValid }
                } else {
                    val cutoff = shiftIsoDate(todayIso, -130)
                    if (cutoff != null) {
                        allValid.filter { m ->
                            val d = cleanIsoDate(m.date)
                            d.isBlank() || d >= cutoff
                        }.ifEmpty { allValid }
                    } else {
                        allValid
                    }
                }
            }
        }
        return scoped.sumOf { it.weight.coerceIn(1.0, 5.0) }.roundToInt().coerceAtLeast(0)
    }

    /**
     * Проверяет, были ли у текущего пользователя оценки/работы в окне `dateBefore..dateAfter`.
     */
    fun didUserHaveWorkOnDates(
        userMarks: List<MarkItem>,
        dateBefore: String,
        dateAfter: String
    ): Boolean {
        val cleanBefore = cleanIsoDate(dateBefore)
        val cleanAfter = cleanIsoDate(dateAfter)
        if (cleanBefore.isBlank() && cleanAfter.isBlank()) return false
        val (low, high) = orderedDateBounds(cleanBefore, cleanAfter)
        return userMarks.any { mark ->
            val markDate = cleanIsoDate(mark.date)
            val createdDate = cleanIsoDate(mark.createdAt.orEmpty())
            (markDate.isNotBlank() && markDate in low..high) ||
                (createdDate.isNotBlank() && createdDate in low..high)
        }
    }

    /**
     * Возвращает множество идентификаторов и названий предметов, по которым у текущего пользователя
     * были выставлены оценки в окне `dateBefore..dateAfter` (или за сегодня, если даты не указаны).
     */
    fun getUserGradedSubjectsOnDates(
        subjectSummaries: List<SubjectSummary>,
        dateBefore: String? = null,
        dateAfter: String? = null,
        todayIso: String = todayIso()
    ): Set<String> {
        val cleanBefore = cleanIsoDate(dateBefore.orEmpty())
        val cleanAfter = cleanIsoDate(dateAfter.orEmpty())
        val (low, high) = if (cleanBefore.isBlank() && cleanAfter.isBlank()) {
            todayIso to todayIso
        } else {
            orderedDateBounds(cleanBefore, cleanAfter)
        }
        val result = LinkedHashSet<String>()
        for (subj in subjectSummaries) {
            val hasMark = subj.marks.any { mark ->
                val markDate = cleanIsoDate(mark.date)
                val createdDate = cleanIsoDate(mark.createdAt.orEmpty())
                (markDate.isNotBlank() && markDate in low..high) ||
                    (createdDate.isNotBlank() && createdDate in low..high)
            }
            if (hasMark) {
                if (subj.subjectId > 0L) {
                    result.add(subjectKeyFor(subj.subjectId))
                    result.add(subj.subjectId.toString())
                }
                if (subj.subject.isNotBlank()) {
                    result.add(subj.subject.trim())
                }
            }
        }
        return result
    }

    // ==================== МЕХАНИКА №1: Решётка дробей и состав оценок ====================

    /**
     * Целочисленное масштабирование округлённого до 2 знаков среднего балла в `[200..500]`.
     */
    fun scaled100(
        avg: Double,
        mode: AverageRoundingMode = AverageRoundingMode.HALF_UP
    ): Int = round(round2(avg, mode) * 100.0).toInt()

    /**
     * Точная целочисленная проверка принадлежности пары `(sum, weight)` решётке дробей для
     * округлённого среднего `targetScaled100 / 100.0` без погрешностей IEEE-754:
     *   - HALF_UP: `(2*A - 1)*W <= 200*S < (2*A + 1)*W`
     *   - HALF_EVEN: замкнутый интервал для чётных `A`, строго открытый для нечётных `A`.
     */
    fun matchesLatticeExact(
        sum: Int,
        weight: Int,
        targetScaled100: Int,
        mode: AverageRoundingMode = AverageRoundingMode.HALF_UP
    ): Boolean {
        if (weight <= 0 || sum < 2 * weight || sum > 5 * weight) return false
        val lhs = 200L * sum.toLong()
        val low = (2L * targetScaled100.toLong() - 1L) * weight.toLong()
        val high = (2L * targetScaled100.toLong() + 1L) * weight.toLong()
        return when (mode) {
            AverageRoundingMode.HALF_UP -> lhs >= low && lhs < high
            AverageRoundingMode.HALF_EVEN -> {
                if (targetScaled100 % 2 == 0) lhs >= low && lhs <= high
                else lhs > low && lhs < high
            }
        }
    }

    /**
     * Этап 1 (Multi-Day Exact Rational Lattice Prior):
     * Сканирует всю непрерывную историю снимков предмета `subjectKey` до `dateBefore` включительно
     * (соблюдая `maxGapDays = MAX_CONTINUOUS_GAP_DAYS`, чтобы крупные пробелы не искажали `(S, W)`),
     * выполняет точное пересечение целочисленной решётки `(200*mu - 1)*W <= 200*S < (200*mu + 1)*W`
     * и возвращает нормированное апостериорное распределение `(S_prev, W_prev)` на дату `dateBefore`.
     */
    fun estimateStudentPriorStateOnDate(
        allSnapshots: List<ClassmateRatingSnapshot>,
        subjectKey: String,
        dateBefore: String,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        userSubjectWeightBefore: Int = 0,
        roundingMode: AverageRoundingMode = AverageRoundingMode.HALF_UP,
        fallbackAvgBefore: Double = 0.0,
        rankProbeBefore: RankProbeInterval? = null,
        cohortMedianWeight: Int = 0,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS
    ): StudentPriorStateDistribution {
        val normKey = normalizeSubjectKey(subjectKey)
        val cleanDateBefore = cleanIsoDate(dateBefore)
        val subjectSnaps = allSnapshots
            .filter {
                it.period == RatingDeltaPeriod.YEAR &&
                    normalizeSubjectKey(it.subjectKey) == normKey &&
                    it.dateIso.length == 10 &&
                    (cleanDateBefore.isBlank() || it.dateIso <= cleanDateBefore)
            }
            .sortedBy { it.dateIso }
        val cohortByDate = if (subjectSnaps.size >= 2) {
            inferCohortSignalsForSubject(
                orderedSubjectSnaps = subjectSnaps,
                priorWeightEstimate = userSubjectWeightBefore,
                maxGapDays = maxGapDays
            )
        } else {
            emptyMap()
        }
        val overallSnapsByPeriod = buildMap<RatingDeltaPeriod, List<ClassmateRatingSnapshot>> {
            for (p in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
                val s = allSnapshots
                    .filter {
                        it.period == p &&
                            normalizeSubjectKey(it.subjectKey) == SUBJECT_KEY_ALL &&
                            it.dateIso.length == 10 &&
                            (cleanDateBefore.isBlank() || it.dateIso <= cleanDateBefore)
                    }
                    .sortedBy { it.dateIso }
                if (s.size >= 2) put(p, s)
            }
        }
        return estimateStudentPriorStateInternal(
            subjectSnaps = subjectSnaps,
            cohortByDate = cohortByDate,
            overallSnapsByPeriod = overallSnapsByPeriod,
            cleanDateBefore = cleanDateBefore,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName,
            userSubjectWeightBefore = userSubjectWeightBefore,
            roundingMode = roundingMode,
            fallbackAvgBefore = fallbackAvgBefore,
            rankProbeBefore = rankProbeBefore,
            cohortMedianWeight = cohortMedianWeight,
            maxGapDays = maxGapDays
        )
    }

    /**
     * Пакетная версия [estimateStudentPriorStateOnDate] для всего класса:
     * однократно фильтрует снимки, когортные сигналы и общий рейтинг, и выполняет
     * двухпроходную оценку медианы веса когорты, если `userSubjectWeightBefore == 0`.
     */
    fun estimateClassPriorStatesOnDate(
        allSnapshots: List<ClassmateRatingSnapshot>,
        subjectKey: String,
        dateBefore: String,
        students: List<ClassmateRatingSnapshotEntry>,
        userSubjectWeightBefore: Int = 0,
        roundingMode: AverageRoundingMode = AverageRoundingMode.HALF_UP,
        rankProbesBefore: Map<String, RankProbeInterval> = emptyMap(),
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS
    ): Map<String, StudentPriorStateDistribution> {
        if (students.isEmpty()) return emptyMap()
        val normKey = normalizeSubjectKey(subjectKey)
        val cleanDateBefore = cleanIsoDate(dateBefore)
        val subjectSnaps = allSnapshots
            .filter {
                it.period == RatingDeltaPeriod.YEAR &&
                    normalizeSubjectKey(it.subjectKey) == normKey &&
                    it.dateIso.length == 10 &&
                    (cleanDateBefore.isBlank() || it.dateIso <= cleanDateBefore)
            }
            .sortedBy { it.dateIso }
        val cohortByDate = if (subjectSnaps.size >= 2) {
            inferCohortSignalsForSubject(
                orderedSubjectSnaps = subjectSnaps,
                priorWeightEstimate = userSubjectWeightBefore,
                maxGapDays = maxGapDays
            )
        } else {
            emptyMap()
        }
        val overallSnapsByPeriod = buildMap<RatingDeltaPeriod, List<ClassmateRatingSnapshot>> {
            for (p in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
                val s = allSnapshots
                    .filter {
                        it.period == p &&
                            normalizeSubjectKey(it.subjectKey) == SUBJECT_KEY_ALL &&
                            it.dateIso.length == 10 &&
                            (cleanDateBefore.isBlank() || it.dateIso <= cleanDateBefore)
                    }
                    .sortedBy { it.dateIso }
                if (s.size >= 2) put(p, s)
            }
        }

        val firstPass = LinkedHashMap<String, StudentPriorStateDistribution>(students.size * 2)
        for (entry in students) {
            val sKey = studentKey(entry)
            val probe = rankProbesBefore[sKey]
                ?: rankProbesBefore[sKey.lowercase(Locale.ROOT)]
            firstPass[sKey] = estimateStudentPriorStateInternal(
                subjectSnaps = subjectSnaps,
                cohortByDate = cohortByDate,
                overallSnapsByPeriod = overallSnapsByPeriod,
                cleanDateBefore = cleanDateBefore,
                studentKey = sKey,
                profileId = entry.profileId,
                displayName = entry.displayName,
                userSubjectWeightBefore = userSubjectWeightBefore,
                roundingMode = roundingMode,
                fallbackAvgBefore = entry.averageMark,
                rankProbeBefore = probe,
                cohortMedianWeight = 0,
                maxGapDays = maxGapDays
            )
        }

        if (userSubjectWeightBefore > 0) return firstPass

        val pinnedWeights = firstPass.values
            .filter { it.usedHistory && it.exactPinnedWeight != null }
            .mapNotNull { it.exactPinnedWeight }
            .sorted()
        if (pinnedWeights.isEmpty()) return firstPass
        val cohortMedianW = pinnedWeights[pinnedWeights.size / 2]

        val refined = LinkedHashMap<String, StudentPriorStateDistribution>(students.size * 2)
        for (entry in students) {
            val sKey = studentKey(entry)
            val prev = firstPass[sKey]
            if (prev != null && prev.exactPinnedWeight != null) {
                refined[sKey] = prev
            } else {
                val probe = rankProbesBefore[sKey]
                    ?: rankProbesBefore[sKey.lowercase(Locale.ROOT)]
                refined[sKey] = estimateStudentPriorStateInternal(
                    subjectSnaps = subjectSnaps,
                    cohortByDate = cohortByDate,
                    overallSnapsByPeriod = overallSnapsByPeriod,
                    cleanDateBefore = cleanDateBefore,
                    studentKey = sKey,
                    profileId = entry.profileId,
                    displayName = entry.displayName,
                    userSubjectWeightBefore = 0,
                    roundingMode = roundingMode,
                    fallbackAvgBefore = entry.averageMark,
                    rankProbeBefore = probe,
                    cohortMedianWeight = cohortMedianW,
                    maxGapDays = maxGapDays
                )
            }
        }
        return refined
    }

    private data class TwoMarkDeltaSpec(
        val dS: Int,
        val dW: Int,
        val extraPenalty: Double
    )

    private class RawPriorScoredState(
        val s: Int,
        val w: Int,
        val energy: Double,
        val pathPen: Double
    )

    private val precomputedTwoMarkDeltas: List<TwoMarkDeltaSpec> by lazy {
        val best = LinkedHashMap<Pair<Int, Int>, Double>()
        for (m1 in 5 downTo 2) {
            for (w1 in 1..3) {
                for (m2 in m1 downTo 2) {
                    for (w2 in 1..3) {
                        if (m2 == m1 && w2 > w1) continue
                        val dS = m1 * w1 + m2 * w2
                        val dW = w1 + w2
                        val pen = (dW - 2) * 0.12
                        val key = dS to dW
                        val prev = best[key]
                        if (prev == null || pen < prev) best[key] = pen
                    }
                }
            }
        }
        best.entries.map { (k, pen) -> TwoMarkDeltaSpec(k.first, k.second, pen) }
    }

    private fun estimateStudentPriorStateInternal(
        subjectSnaps: List<ClassmateRatingSnapshot>,
        cohortByDate: Map<String, CohortDaySignal>,
        overallSnapsByPeriod: Map<RatingDeltaPeriod, List<ClassmateRatingSnapshot>>,
        cleanDateBefore: String,
        studentKey: String,
        profileId: Long,
        displayName: String,
        userSubjectWeightBefore: Int,
        roundingMode: AverageRoundingMode,
        fallbackAvgBefore: Double,
        rankProbeBefore: RankProbeInterval?,
        cohortMedianWeight: Int,
        maxGapDays: Int
    ): StudentPriorStateDistribution {
        val rawPoints = ArrayList<DatedRatingPoint>(subjectSnaps.size + 1)
        var sawZeroBeforePositive = false
        var lastZeroDate = ""

        for (snap in subjectSnaps) {
            val e = findMatchingEntry(snap.entries, studentKey, profileId, displayName) ?: continue
            if (!e.averageMark.isFinite()) continue
            if (e.averageMark in 1.95..5.05) {
                rawPoints.add(
                    DatedRatingPoint(
                        dateIso = snap.dateIso,
                        averageMark = round2(e.averageMark, roundingMode),
                        rankPlace = e.rankPlace.coerceAtLeast(0)
                    )
                )
            } else if (e.averageMark >= 0.0 && e.averageMark < 1.95 && rawPoints.isEmpty()) {
                sawZeroBeforePositive = true
                lastZeroDate = snap.dateIso
            }
        }

        val validFallback = fallbackAvgBefore.isFinite() && fallbackAvgBefore in 1.95..5.05
        val roundedFallback = if (validFallback) round2(fallbackAvgBefore, roundingMode) else 0.0
        if (validFallback) {
            val last = rawPoints.lastOrNull()
            if (last == null || (cleanDateBefore.length == 10 && last.dateIso < cleanDateBefore)) {
                rawPoints.add(DatedRatingPoint(cleanDateBefore, roundedFallback, 0))
            } else if (cleanDateBefore.length == 10 && last.dateIso == cleanDateBefore &&
                abs(last.averageMark - roundedFallback) >= 1e-6
            ) {
                rawPoints[rawPoints.lastIndex] = last.copy(averageMark = roundedFallback)
            }
        }

        if (rawPoints.isEmpty()) {
            return StudentPriorStateDistribution(
                studentKey = studentKey,
                dateBefore = cleanDateBefore,
                avgBefore = 0.0,
                states = emptyList(),
                historyDaysUsed = 0,
                transitionsUsed = 0,
                exactPinnedWeight = null,
                modalWeight = userSubjectWeightBefore.takeIf { it > 0 } ?: 8,
                minWeight = 0,
                maxWeight = 0,
                usedHistory = false
            )
        }

        val segments = splitContinuousSegments(rawPoints, maxGapDays = maxGapDays)
        val activeSeg = segments.lastOrNull()?.points.orEmpty()
        if (activeSeg.isEmpty()) {
            return StudentPriorStateDistribution(
                studentKey = studentKey,
                dateBefore = cleanDateBefore,
                avgBefore = roundedFallback,
                states = emptyList(),
                historyDaysUsed = 0,
                transitionsUsed = 0,
                exactPinnedWeight = null,
                modalWeight = userSubjectWeightBefore.takeIf { it > 0 } ?: 8,
                minWeight = 0,
                maxWeight = 0,
                usedHistory = false
            )
        }

        val finalPoint = activeSeg.last()
        val finalAvg = round2(finalPoint.averageMark, roundingMode)
        val finalScaled = scaled100(finalAvg, roundingMode)

        // Собираем даты, когда у ученика менялся Overall (для детектирования нейтральных оценок)
        val overallChangedDates = HashSet<String>()
        if (activeSeg.size >= 2) {
            val segStart = activeSeg.first().dateIso
            val segEnd = activeSeg.last().dateIso
            for (ovSnaps in overallSnapsByPeriod.values) {
                var prevAvg: Double? = null
                var prevDate = ""
                for (snap in ovSnaps) {
                    if (snap.dateIso < segStart || snap.dateIso > segEnd) continue
                    val e = findMatchingEntry(snap.entries, studentKey, profileId, displayName) ?: continue
                    if (!e.averageMark.isFinite() || e.averageMark < 1.95) continue
                    val cur = round2(e.averageMark, roundingMode)
                    if (prevAvg != null && daysBetweenIso(prevDate, snap.dateIso) <= maxGapDays &&
                        abs(cur - prevAvg) >= DELTA_EPS
                    ) {
                        overallChangedDates.add(snap.dateIso)
                    }
                    prevAvg = cur
                    prevDate = snap.dateIso
                }
            }
        }

        val anchorW = when {
            userSubjectWeightBefore > 0 -> userSubjectWeightBefore
            cohortMedianWeight > 0 -> cohortMedianWeight
            else -> 0
        }
        val maxW = when {
            anchorW > 0 -> maxOf(55, (anchorW * 2.2).toInt()).coerceAtMost(150)
            else -> 60
        }
        val startsFromZero = sawZeroBeforePositive &&
            segments.size == 1 &&
            (lastZeroDate.length != 10 || activeSeg.first().dateIso.length != 10 ||
                daysBetweenIso(lastZeroDate, activeSeg.first().dateIso) <= maxGapDays)

        // Инициализация Forward-DP на t = 0
        val initScaled = scaled100(activeSeg.first().averageMark, roundingMode)
        var dp = HashMap<Long, Double>()
        fun packState(s: Int, w: Int): Long = (w.toLong() shl 20) or (s.toLong() and 0xFFFFFL)
        fun unpackW(key: Long): Int = (key ushr 20).toInt()
        fun unpackS(key: Long): Int = (key and 0xFFFFFL).toInt()
        fun offerState(map: HashMap<Long, Double>, s: Int, w: Int, cost: Double) {
            val k = packState(s, w)
            val prev = map[k]
            if (prev == null || cost < prev) map[k] = cost
        }

        if (startsFromZero) {
            // Первый положительный день после нуля: 1 или 2 оценки
            for (m in 2..5) {
                for (w in 1..3) {
                    if (matchesLatticeExact(m * w, w, initScaled, roundingMode)) {
                        offerState(dp, m * w, w, (w - 1) * 0.10)
                    }
                }
            }
            for (spec in precomputedTwoMarkDeltas) {
                if (spec.dW <= maxW && matchesLatticeExact(spec.dS, spec.dW, initScaled, roundingMode)) {
                    offerState(dp, spec.dS, spec.dW, 1.35 + spec.extraPenalty)
                }
            }
        }
        if (dp.isEmpty()) {
            val initPairs = findRationalLatticePairs(activeSeg.first().averageMark, 1..maxW, roundingMode)
            for ((w, s) in initPairs) {
                offerState(dp, s, w, 0.0)
            }
        }

        var transitionsUsed = 0
        val maxBeamStates = 360

        for (t in 1 until activeSeg.size) {
            val prevPt = activeSeg[t - 1]
            val currPt = activeSeg[t]
            val prevScaled = scaled100(prevPt.averageMark, roundingMode)
            val currScaled = scaled100(currPt.averageMark, roundingMode)
            val gapDays = if (prevPt.dateIso.length == 10 && currPt.dateIso.length == 10) {
                daysBetweenIso(prevPt.dateIso, currPt.dateIso).coerceAtLeast(1)
            } else {
                1
            }
            val cohortSig = cohortByDate[currPt.dateIso]
            val cohortFrac = cohortSig?.changedFraction ?: 0.0
            val domW = cohortSig?.dominantWeight ?: 0
            val ovChanged = currPt.dateIso in overallChangedDates

            if (currScaled == prevScaled) {
                // Плоский день: без изменений + опционально нейтральная оценка при массовом скачке класса или сдвиге Overall
                if (cohortFrac >= 0.25 || ovChanged) {
                    val nextDp = HashMap<Long, Double>(dp.size * 2)
                    val stayCost = if (ovChanged) 0.22 else 0.0
                    val neutralBase = if (ovChanged) 0.42 else 0.70
                    for ((k, pen) in dp) {
                        val s = unpackS(k)
                        val w = unpackW(k)
                        offerState(nextDp, s, w, pen + stayCost)
                        for (m in 2..5) {
                            for (dw in 1..3) {
                                val w2 = w + dw
                                if (w2 > maxW) continue
                                val s2 = s + m * dw
                                if (matchesLatticeExact(s2, w2, currScaled, roundingMode)) {
                                    val wPen = if (domW > 0 && dw == domW) 0.0 else (dw - 1) * 0.14
                                    offerState(nextDp, s2, w2, pen + neutralBase + wPen)
                                }
                            }
                        }
                    }
                    dp = prunePriorDp(nextDp, maxBeamStates)
                }
                continue
            }

            transitionsUsed++
            val nextDp = HashMap<Long, Double>(dp.size * 3)
            val twoMarkBase = if (gapDays >= 2) 1.30 else 2.20

            for ((k, pen) in dp) {
                val s = unpackS(k)
                val w = unpackW(k)

                // 1) Однооценочные переходы (w ∈ 1..3, плюс 4..5 с доп. штрафом)
                for (m in 2..5) {
                    for (dw in 1..5) {
                        val w2 = w + dw
                        if (w2 > maxW) continue
                        val s2 = s + m * dw
                        if (matchesLatticeExact(s2, w2, currScaled, roundingMode)) {
                            val stepPen = when {
                                dw == 1 -> 0.0
                                dw == 2 && domW == 2 -> 0.08
                                dw == 3 && domW == 3 -> 0.20
                                else -> markWeightPriorCost(dw, isInitialDay = false)
                            }
                            offerState(nextDp, s2, w2, pen + stepPen)
                        }
                    }
                }

                // 2) Двухоценочные переходы за один день (или выходной gap)
                for (spec in precomputedTwoMarkDeltas) {
                    val w2 = w + spec.dW
                    if (w2 > maxW) continue
                    val s2 = s + spec.dS
                    if (matchesLatticeExact(s2, w2, currScaled, roundingMode)) {
                        offerState(nextDp, s2, w2, pen + twoMarkBase + spec.extraPenalty)
                    }
                }
            }

            if (nextDp.isEmpty()) {
                // 3) Фолбэк: исправление старой оценки / удаление точки
                for ((k, pen) in dp) {
                    val s = unpackS(k)
                    val w = unpackW(k)
                    for (dS in -6..6) {
                        if (dS == 0) continue
                        val s2 = s + dS
                        if (matchesLatticeExact(s2, w, currScaled, roundingMode)) {
                            offerState(nextDp, s2, w, pen + 2.80 + abs(dS) * 0.12)
                        }
                    }
                    for (mDel in 2..5) {
                        for (wDel in 1..3) {
                            val w2 = w - wDel
                            if (w2 < 1) continue
                            val s2 = s - mDel * wDel
                            if (matchesLatticeExact(s2, w2, currScaled, roundingMode)) {
                                offerState(nextDp, s2, w2, pen + 3.00)
                            }
                        }
                    }
                }
            }

            if (nextDp.isEmpty()) {
                // 4) Мягкий сброс решётки (невозможный скачок / смена четверти)
                val resetPairs = findRationalLatticePairs(currPt.averageMark, 1..maxW, roundingMode)
                for ((w, s) in resetPairs) {
                    offerState(nextDp, s, w, 4.0)
                }
            }

            dp = prunePriorDp(nextDp, maxBeamStates)
        }

        // Вычисляем энергии и апостериорные вероятности на dateBefore
        if (dp.isEmpty()) {
            val fallbackPairs = findRationalLatticePairs(finalAvg, 1..maxW, roundingMode)
            for ((w, s) in fallbackPairs) {
                offerState(dp, s, w, 0.0)
            }
        }

        val scored = ArrayList<RawPriorScoredState>(dp.size)
        val hasTightProbe = rankProbeBefore?.tightenedByUser == true
        for ((k, pathPen) in dp) {
            val s = unpackS(k)
            val w = unpackW(k)
            if (!matchesLatticeExact(s, w, finalScaled, roundingMode)) continue
            val exactAvg = s.toDouble() / w.toDouble()
            val residPen = 15.0 * abs(exactAvg - finalAvg)
            val probePen = if (hasTightProbe && !rankProbeBefore!!.contains(exactAvg)) 3.80 else 0.0

            val weightPrior = if (anchorW > 0) {
                val strength = if (userSubjectWeightBefore > 0) 0.55 else 0.35
                val sigma = maxOf(2.5, anchorW * 0.25)
                val z = abs(w - anchorW).toDouble() / sigma
                if (z <= 2.0) strength * 0.5 * z * z else strength * (2.0 * z - 2.0)
            } else if (transitionsUsed >= 1) {
                0.03 * abs(w - 9).toDouble()
            } else {
                0.045 * abs(w - 8).toDouble()
            }

            scored.add(RawPriorScoredState(s = s, w = w, energy = pathPen + weightPrior + residPen + probePen, pathPen = pathPen))
        }

        if (scored.isEmpty()) {
            return StudentPriorStateDistribution(
                studentKey = studentKey,
                dateBefore = cleanDateBefore,
                avgBefore = finalAvg,
                states = emptyList(),
                historyDaysUsed = activeSeg.size,
                transitionsUsed = transitionsUsed,
                exactPinnedWeight = null,
                modalWeight = anchorW.takeIf { it > 0 } ?: 8,
                minWeight = 0,
                maxWeight = 0,
                usedHistory = transitionsUsed > 0
            )
        }

        val minEnergy = scored.minOf { it.energy }
        var sumExp = 0.0
        val unnorm = DoubleArray(scored.size) { idx ->
            val v = exp(-(scored[idx].energy - minEnergy).coerceAtMost(40.0))
            sumExp += v
            v
        }
        val safeZ = sumExp.coerceAtLeast(1e-12)

        val kept = scored.indices
            .map { idx ->
                val p = unnorm[idx] / safeZ
                Triple(scored[idx], p, idx)
            }
            .filter { it.second >= 1e-4 }
            .sortedByDescending { it.second }
            .take(48)

        val keptSum = kept.sumOf { it.second }.coerceAtLeast(1e-12)
        val priorStates = kept.map { (st, rawP, _) ->
            val p = (rawP / keptSum).coerceIn(1e-9, 1.0)
            PriorRationalState(
                sum = st.s,
                weight = st.w,
                probability = p,
                negLogPrior = (-ln(p)).coerceAtLeast(0.0),
                pathPenalty = st.pathPen
            )
        }

        val massByW = LinkedHashMap<Int, Double>()
        for (st in priorStates) {
            massByW[st.weight] = (massByW[st.weight] ?: 0.0) + st.probability
        }
        val bestWEntry = massByW.maxByOrNull { it.value }
        val modalW = bestWEntry?.key ?: priorStates.first().weight
        val significantWeights = priorStates.filter { it.probability >= 0.05 }.map { it.weight }.distinct()
        val pinnedW = if ((bestWEntry?.value ?: 0.0) >= 0.82 || significantWeights.size == 1) {
            modalW
        } else {
            null
        }

        return StudentPriorStateDistribution(
            studentKey = studentKey,
            dateBefore = cleanDateBefore,
            avgBefore = finalAvg,
            states = priorStates,
            historyDaysUsed = activeSeg.size,
            transitionsUsed = transitionsUsed,
            exactPinnedWeight = pinnedW,
            modalWeight = modalW,
            minWeight = priorStates.minOf { it.weight },
            maxWeight = priorStates.maxOf { it.weight },
            usedHistory = transitionsUsed > 0 || startsFromZero
        )
    }

    private fun prunePriorDp(
        map: HashMap<Long, Double>,
        maxSize: Int
    ): HashMap<Long, Double> {
        if (map.size <= maxSize) return map
        val sorted = map.entries.sortedBy { it.value }.take(maxSize)
        val out = HashMap<Long, Double>(sorted.size * 2)
        for ((k, v) in sorted) out[k] = v
        return out
    }

    /**
     * Находит все целочисленные пары `(N, S)` такие, что `N ∈ range`, `S ∈ [2N..5N]`
     * и `round2(S / N) == round2(targetAvg)`.
     */
    fun findRationalLatticePairs(
        targetAvg: Double,
        range: IntRange = 1..60,
        roundingMode: AverageRoundingMode = AverageRoundingMode.HALF_UP
    ): List<Pair<Int, Int>> {
        if (!targetAvg.isFinite() || targetAvg < 1.95 || targetAvg > 5.05) return emptyList()
        val roundedTarget = round2(targetAvg, roundingMode)
        if (roundedTarget < 2.0 || roundedTarget > 5.0) return emptyList()

        val minN = range.first.coerceAtLeast(1)
        val maxN = range.last.coerceAtLeast(minN)
        val pairs = mutableListOf<Pair<Int, Int>>()

        for (n in minN..maxN) {
            val sMin = maxOf(2 * n, floor((roundedTarget - 0.006) * n).toInt())
            val sMax = minOf(5 * n, ceil((roundedTarget + 0.006) * n).toInt())
            for (s in sMin..sMax) {
                if (abs(round2Fraction(s, n, roundingMode) - roundedTarget) < 1e-6) {
                    pairs.add(n to s)
                }
            }
        }
        return pairs
    }

    /**
     * Строгие математические границы количества оценок каждого номинала (5, 4, 3, 2)
     * при фиксированной сумме весов `n` и взвешенной сумме `s`.
     */
    fun computeMarkBounds(n: Int, s: Int): MarkCompositionBounds {
        if (n <= 0) {
            return MarkCompositionBounds(0, 0, 0, 0, 0, 0, 0, 0)
        }
        val clampedS = s.coerceIn(2 * n, 5 * n)
        val minFives = (clampedS - 4 * n).coerceAtLeast(0)
        val maxFives = ((clampedS - 2 * n) / 3).coerceIn(minFives, n)

        val minTwos = (3 * n - clampedS).coerceAtLeast(0)
        val maxTwos = ((5 * n - clampedS) / 3).coerceIn(minTwos, n)

        // Единственная сумма, недостижимая из {2, 3, 5}, равна 5N - 1 (требуется хотя бы одна 4)
        val minFours = if (clampedS == 5 * n - 1) 1 else 0
        val maxFours = minOf(n, (clampedS - 2 * n) / 2, 5 * n - clampedS).coerceAtLeast(minFours)

        // Единственная сумма, недостижимая из {2, 4, 5}, равна 2N + 1 (требуется хотя бы одна 3)
        val minThrees = if (clampedS == 2 * n + 1) 1 else 0
        val maxThrees = minOf(n, clampedS - 2 * n, (5 * n - clampedS) / 2).coerceAtLeast(minThrees)

        return MarkCompositionBounds(
            minFives = minFives,
            maxFives = maxFives,
            minFours = minFours,
            maxFours = maxFours,
            minThrees = minThrees,
            maxThrees = maxThrees,
            minTwos = minTwos,
            maxTwos = maxTwos
        )
    }

    /**
     * Вычисляет наиболее вероятный (типичный школьный) целочисленный состав оценок
     * `(count5, count4, count3, count2)` для пары `(n, s)` методом максимизации
     * мультиномиальной правдоподобности с дискретным гауссовым распределением вокруг среднего `s / n`.
     */
    fun estimateTypicalComposition(n: Int, s: Int): SubjectMarkComposition? {
        if (n <= 0) return null
        val clampedS = s.coerceIn(2 * n, 5 * n)
        val bounds = computeMarkBounds(n, clampedS)
        val mean = clampedS.toDouble() / n.toDouble()

        val twoSigmaSq = 2.0 * 0.75 * 0.75 // sigma = 0.75 — реалистичный школьный разброс оценок
        val rawW5 = exp(-((5.0 - mean) * (5.0 - mean)) / twoSigmaSq) * 1.00
        val rawW4 = exp(-((4.0 - mean) * (4.0 - mean)) / twoSigmaSq) * 1.00
        val rawW3 = exp(-((3.0 - mean) * (3.0 - mean)) / twoSigmaSq) * 0.85
        val rawW2 = exp(-((2.0 - mean) * (2.0 - mean)) / twoSigmaSq) * 0.55
        val z = (rawW5 + rawW4 + rawW3 + rawW2).coerceAtLeast(1e-12)

        val logP5 = ln((rawW5 / z).coerceAtLeast(1e-12))
        val logP4 = ln((rawW4 / z).coerceAtLeast(1e-12))
        val logP3 = ln((rawW3 / z).coerceAtLeast(1e-12))
        val logP2 = ln((rawW2 / z).coerceAtLeast(1e-12))

        val logFact = DoubleArray(n + 1)
        for (i in 2..n) {
            logFact[i] = logFact[i - 1] + ln(i.toDouble())
        }
        val logFactN = logFact[n]

        var bestLogProb = Double.NEGATIVE_INFINITY
        var bestComp: SubjectMarkComposition? = null

        for (c5 in bounds.minFives..bounds.maxFives) {
            for (c2 in bounds.minTwos..bounds.maxTwos) {
                val remN = n - c5 - c2
                if (remN < 0) continue
                val remS = clampedS - 5 * c5 - 2 * c2
                val c4 = remS - 3 * remN
                val c3 = 4 * remN - remS
                if (c4 < 0 || c3 < 0) continue

                val logProb = logFactN -
                    logFact[c5] - logFact[c4] - logFact[c3] - logFact[c2] +
                    c5 * logP5 + c4 * logP4 + c3 * logP3 + c2 * logP2

                if (logProb > bestLogProb) {
                    bestLogProb = logProb
                    bestComp = SubjectMarkComposition(
                        count5 = c5,
                        count4 = c4,
                        count3 = c3,
                        count2 = c2,
                        totalWeight = n,
                        weightedSum = clampedS
                    )
                }
            }
        }
        return bestComp
    }

    /**
     * МЕХАНИКА №1 — Рассекречивание точного количества оценок (суммы весов `N_s`)
     * и состава оценок по предмету для одноклассника.
     *
     * - Для 1 снимка `a_0`: перебирает решётку рациональных дробей `round2(S / N) == a_0`
     *   (например, для `4.33` при `N < 40` допустимы только кратные 3: `3, 6, 9, 12, ...`)
     *   и ранжирует кандидатов по близости к `userSubjectWeightSum` (`N_user ± 4`).
     * - Для 2+ снимков `(a_0 → a_1 → ...)`: пересекает решётку переходов
     *   `∃ M ∈ {2,3,4,5}, W ∈ {1,2,3}: round2((S + M*W) / (N + W)) == a_1`
     *   (с расширением до переходов из 2 оценок при большом скачке или удалении от `N_user`),
     *   резко сужая допустимые `N` до 1–2 точных значений.
     * - По лучшей паре `(N_best, S_best)` вычисляет вероятный состав оценок и строгие границы
     *   `minFives..maxFives`, `minTwos..maxTwos`.
     */
    fun deAnonymizeSubjectMarks(
        historyAvgs: List<Double>,
        userSubjectWeightSum: Int = 0,
        exactMarksCountRange: IntRange = 1..60
    ): SubjectMarksDeanonResult {
        // Если ряд явно начинается с нуля (0.0 до первой положительной оценки) —
        // запускаем точный кумулятивный солвер траектории от (S_0 = 0, W_0 = 0).
        val firstPositiveIdx = historyAvgs.indexOfFirst { it.isFinite() && it >= 1.95 && it <= 5.05 }
        val hasExplicitLeadingZero = firstPositiveIdx > 0 &&
            historyAvgs.subList(0, firstPositiveIdx).any { it.isFinite() && it >= 0.0 && it < 1.95 }
        if (hasExplicitLeadingZero) {
            val syntheticDated = historyAvgs
                .filter { it.isFinite() && it >= 0.0 && it <= 5.05 }
                .map { DatedRatingPoint(dateIso = "", averageMark = it, rankPlace = 0) }
            return deAnonymizeSubjectMarksFromDatedHistory(
                datedHistory = syntheticDated,
                userSubjectWeightSum = userSubjectWeightSum,
                exactMarksCountRange = exactMarksCountRange,
                assumeStartsFromZero = true
            )
        }

        val validAvgs = historyAvgs
            .filter { it.isFinite() && it >= 1.95 && it <= 5.05 }
            .map { round2(it) }

        if (validAvgs.isEmpty()) {
            return invalidDeanonResult()
        }

        val minN = exactMarksCountRange.first.coerceAtLeast(1)
        val maxN = exactMarksCountRange.last.coerceAtLeast(minN)
        val clampedRange = minN..maxN

        // Схлопываем подряд идущие одинаковые средние (дни без новых оценок не меняют N и S)
        val distinctAvgs = mutableListOf<Double>()
        for (avg in validAvgs) {
            if (distinctAvgs.isEmpty() || abs(avg - distinctAvgs.last()) >= DELTA_EPS) {
                distinctAvgs.add(avg)
            }
        }
        val latestAvg = distinctAvgs.last()

        val initialPairs = findRationalLatticePairs(distinctAvgs.first(), clampedRange)
        if (initialPairs.isEmpty()) {
            return invalidDeanonResult(latestAvg = latestAvg, snapshotsUsed = validAvgs.size)
        }

        var currentStates = LinkedHashMap<Pair<Int, Int>, LatticePathState>()
        for ((n, s) in initialPairs) {
            currentStates[n to s] = LatticePathState(
                n = n,
                s = s,
                penalty = 0.0,
                twoMarkSteps = 0,
                steps = emptyList()
            )
        }

        var usedFallbackReset = false
        val transitionCount = (distinctAvgs.size - 1).coerceAtLeast(0)

        for (stepIdx in 1 until distinctAvgs.size) {
            val prevAvg = distinctAvgs[stepIdx - 1]
            val nextAvg = distinctAvgs[stepIdx]

            val singleNext = LinkedHashMap<Pair<Int, Int>, LatticePathState>()
            for (state in currentStates.values) {
                for (m in 5 downTo 2) {
                    for (w in 1..3) {
                        val n2 = state.n + w
                        if (n2 > maxN) continue
                        val s2 = state.s + m * w
                        if (abs(round2(s2.toDouble() / n2.toDouble()) - nextAvg) < 1e-6) {
                            val stepPen = when (w) {
                                1 -> 0.0
                                2 -> 0.18
                                else -> 0.42
                            }
                            val candidate = LatticePathState(
                                n = n2,
                                s = s2,
                                penalty = state.penalty + stepPen,
                                twoMarkSteps = state.twoMarkSteps,
                                steps = state.steps + "${fmt2(prevAvg)} → ${fmt2(nextAvg)}: +$m (×$w)"
                            )
                            val key = n2 to s2
                            val existing = singleNext[key]
                            if (existing == null || candidate.penalty < existing.penalty) {
                                singleNext[key] = candidate
                            }
                        }
                    }
                }
            }

            // Расширяем до переходов из 2 оценок при большом скачке (1 оценка не объясняет переход
            // или все 1-оценочные решения далеки от ориентира N_user)
            val needTwoMarkFallback = singleNext.isEmpty() || (
                userSubjectWeightSum > 0 &&
                    singleNext.keys.none { (n2, _) -> abs(n2 - userSubjectWeightSum) <= 5 }
                )

            val combinedNext = LinkedHashMap<Pair<Int, Int>, LatticePathState>(singleNext)
            if (needTwoMarkFallback) {
                for (state in currentStates.values) {
                    for (m1 in 5 downTo 2) {
                        for (w1 in 1..3) {
                            for (m2 in m1 downTo 2) {
                                for (w2 in 1..3) {
                                    if (m2 == m1 && w2 > w1) continue
                                    val totalW = w1 + w2
                                    val n2 = state.n + totalW
                                    if (n2 > maxN) continue
                                    val s2 = state.s + m1 * w1 + m2 * w2
                                    if (abs(round2(s2.toDouble() / n2.toDouble()) - nextAvg) < 1e-6) {
                                        val stepPen = 1.2 + (totalW - 2) * 0.15
                                        val candidate = LatticePathState(
                                            n = n2,
                                            s = s2,
                                            penalty = state.penalty + stepPen,
                                            twoMarkSteps = state.twoMarkSteps + 1,
                                            steps = state.steps + "${fmt2(prevAvg)} → ${fmt2(nextAvg)}: +$m1 (×$w1), +$m2 (×$w2)"
                                        )
                                        val key = n2 to s2
                                        val existing = combinedNext[key]
                                        if (existing == null || candidate.penalty < existing.penalty) {
                                            combinedNext[key] = candidate
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (combinedNext.isNotEmpty()) {
                currentStates = combinedNext
            } else {
                // Защита на случай исправления/удаления старой оценки учителем
                usedFallbackReset = true
                val resetPairs = findRationalLatticePairs(nextAvg, clampedRange)
                val resetMap = LinkedHashMap<Pair<Int, Int>, LatticePathState>()
                for ((n, s) in resetPairs) {
                    resetMap[n to s] = LatticePathState(
                        n = n,
                        s = s,
                        penalty = 2.0,
                        twoMarkSteps = 0,
                        steps = emptyList()
                    )
                }
                currentStates = resetMap
            }
        }

        if (currentStates.isEmpty()) {
            return invalidDeanonResult(latestAvg = latestAvg, snapshotsUsed = validAvgs.size)
        }

        // Оставляем лучший S для каждого уникального N
        val bestStateByN = LinkedHashMap<Int, LatticePathState>()
        for (state in currentStates.values) {
            val prev = bestStateByN[state.n]
            if (prev == null ||
                state.penalty < prev.penalty - 1e-9 ||
                (abs(state.penalty - prev.penalty) <= 1e-9 &&
                    abs(state.s.toDouble() / state.n - latestAvg) < abs(prev.s.toDouble() / prev.n - latestAvg))
            ) {
                bestStateByN[state.n] = state
            }
        }

        val finalStates = bestStateByN.values.sortedBy { it.n }
        val allLatticeFeasibleN = finalStates.map { it.n }

        val anchorN = userSubjectWeightSum.takeIf { it > 0 }
        val focusedStates: List<LatticePathState> = if (anchorN != null) {
            val window = (anchorN - 4).coerceAtLeast(minN)..(anchorN + 4).coerceAtMost(maxN)
            val inWindow = finalStates.filter { it.n in window }
            if (inWindow.isNotEmpty()) {
                inWindow
            } else {
                finalStates
                    .sortedBy { abs(it.n - anchorN) * 1.0 + it.penalty * 2.0 }
                    .take(6)
                    .sortedBy { it.n }
            }
        } else {
            finalStates
        }

        fun rankScore(st: LatticePathState): Double {
            val residual = abs(st.s.toDouble() / st.n.toDouble() - latestAvg)
            return if (anchorN != null) {
                abs(st.n - anchorN).toDouble() * 0.55 + st.penalty + residual * 12.0
            } else if (transitionCount > 0 && !usedFallbackReset) {
                st.penalty + abs(st.n - 8).toDouble() * 0.02 + residual * 20.0
            } else {
                abs(st.n - 9).toDouble() * 0.05 + st.penalty + residual * 20.0
            }
        }

        val bestState = focusedStates.minWithOrNull(
            compareBy<LatticePathState> { rankScore(it) }
                .thenBy { it.penalty }
                .thenBy { it.n }
        ) ?: finalStates.first()

        val feasibleNList = focusedStates.map { it.n }
        val feasibleNFormatted = formatFeasibleNList(feasibleNList, bestState.n)

        val confidence = when {
            usedFallbackReset -> CONFIDENCE_MEDIUM
            allLatticeFeasibleN.size == 1 -> CONFIDENCE_EXACT
            transitionCount >= 1 && feasibleNList.size == 1 -> CONFIDENCE_EXACT
            transitionCount >= 2 && feasibleNList.size <= 2 -> CONFIDENCE_EXACT
            transitionCount >= 1 && feasibleNList.size <= 3 -> CONFIDENCE_HIGH
            anchorN != null && feasibleNList.size <= 2 -> CONFIDENCE_HIGH
            else -> CONFIDENCE_MEDIUM
        }

        val bounds = computeMarkBounds(bestState.n, bestState.s)
        val composition = estimateTypicalComposition(bestState.n, bestState.s)

        return SubjectMarksDeanonResult(
            isValid = true,
            latestAvg = latestAvg,
            estimatedWeightSum = bestState.n,
            estimatedWeightedSum = bestState.s,
            feasibleNList = feasibleNList,
            allLatticeFeasibleN = allLatticeFeasibleN,
            feasibleNFormatted = feasibleNFormatted,
            confidence = confidence,
            typicalComposition = composition?.formatted ?: "—",
            composition = composition,
            minFives = bounds.minFives,
            maxFives = bounds.maxFives,
            minTwos = bounds.minTwos,
            maxTwos = bounds.maxTwos,
            bounds = bounds,
            inferredTransitionSteps = bestState.steps,
            snapshotsUsed = validAvgs.size
        )
    }

    // ==================== МЕХАНИКА №1B: Связанный 4-серийный кумулятивный солвер траектории ====================

    /**
     * Связанный 4-серийный кумулятивный beam-search / DP солвер траектории `(S, W)` по совместным
     * наблюдениям `YEAR`, `SEMESTER`, `MONTH` (`averageMarkFive30` / календарный месяц) и `OVERALL`
     * + когортному сигналу класса (`cohortSignalsByDate`).
     *
     * Поддерживает:
     * - 3-уровневую модель округления (Half-Up, Banker's Half-Even, 3-значное двойное округление);
     * - 4-квадрантное стратифицированное мультимножество (`Q_11, Q_10, Q_01, Q_00` в `ShortArray(80)`, `w ∈ 1..5`);
     * - трёхзначное объединение несинхронных дат (`MISSING = -1.0`, `ZERO = 0.0`, `avg`);
     * - скользящее 30-дневное старение `MONTH` через сбросы `SEMESTER`, ретроактивные оценки,
     *   истёкшие точки, однодневные `EDITED+ADDED`, `DELETED+ADDED`, `DOUBLE_EDITED`, 2-оценочные
     *   скрытые нейтральные пары, страховку от алиасинга `SEMESTER == YEAR` и мягкий slack escape hatch.
     */
    fun solveCumulativeTrajectory(
        datedHistory: List<DatedRatingPoint>,
        overallDatedHistory: List<DatedRatingPoint> = emptyList(),
        auxiliaryPeriodHistories: List<List<DatedRatingPoint>> = emptyList(),
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        assumeStartsFromZero: Boolean? = null,
        beamWidth: Int = 64,
        maxTotalWeight: Int = 200,
        auxiliaryPeriodHistoriesByPeriod: Map<RatingDeltaPeriod, List<DatedRatingPoint>> = emptyMap(),
        overallPeriodHistoriesByPeriod: Map<RatingDeltaPeriod, List<DatedRatingPoint>> = emptyMap(),
        orphanOverallDates: Set<String> = emptySet(),
        cohortSignalsByDate: Map<String, CohortDaySignal> = emptyMap(),
        anchorWeightHint: Int = 0,
        otherSubjectChangedDates: Set<String> = emptySet()
    ): CumulativeTrajectoryResult {
        val effectiveBeamWidth = beamWidth.coerceIn(8, 128)
        val effectiveMaxW = maxTotalWeight.coerceIn(10, 500)

        val cleanedSeries = sanitizeDatedSeries(datedHistory)
        val firstPositiveIdx = cleanedSeries.indexOfFirst { it.averageMark >= 1.95 && it.averageMark <= 5.05 }
        if (firstPositiveIdx < 0) {
            return invalidTrajectoryResult()
        }

        val hadLeadingZero = firstPositiveIdx > 0 &&
            cleanedSeries.subList(0, firstPositiveIdx).any { it.averageMark < 1.95 }

        // Сопоставляем вспомогательные серии к слотам aux1 / aux2 (с автопродвижением legacy-списков)
        val (aux1Period, aux1IsSubset, aux2Period, aux2IsSubset) = when (period) {
            RatingDeltaPeriod.YEAR -> QuadAuxSpec(RatingDeltaPeriod.SEMESTER, true, RatingDeltaPeriod.MONTH, true)
            RatingDeltaPeriod.SEMESTER -> QuadAuxSpec(RatingDeltaPeriod.YEAR, false, RatingDeltaPeriod.MONTH, true)
            RatingDeltaPeriod.MONTH -> QuadAuxSpec(RatingDeltaPeriod.SEMESTER, false, RatingDeltaPeriod.YEAR, false)
        }

        val mergedAuxByPeriod = LinkedHashMap<RatingDeltaPeriod, List<DatedRatingPoint>>()
        for ((p, list) in auxiliaryPeriodHistoriesByPeriod) {
            if (p != period && list.isNotEmpty()) {
                mergedAuxByPeriod[p] = list
            }
        }
        if (auxiliaryPeriodHistories.isNotEmpty()) {
            val legacyTargets = when (period) {
                RatingDeltaPeriod.YEAR -> listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER)
                RatingDeltaPeriod.SEMESTER -> listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.YEAR)
                RatingDeltaPeriod.MONTH -> listOf(RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)
            }
            var targetIdx = 0
            for (legacyList in auxiliaryPeriodHistories) {
                if (legacyList.isEmpty()) continue
                while (targetIdx < legacyTargets.size && mergedAuxByPeriod.containsKey(legacyTargets[targetIdx])) {
                    targetIdx++
                }
                if (targetIdx < legacyTargets.size) {
                    mergedAuxByPeriod[legacyTargets[targetIdx]] = legacyList
                    targetIdx++
                }
            }
        }

        // Собираем объединённый набор дат изменений OVERALL (по всем переданным периодам)
        val overallChangedDates = LinkedHashSet<String>()
        overallChangedDates.addAll(extractChangedDates(overallDatedHistory))
        for (ovSeries in overallPeriodHistoriesByPeriod.values) {
            overallChangedDates.addAll(extractChangedDates(ovSeries))
        }

        // Строим выровненную объединённую временную шкалу (AlignedTimelineStep) без forward-fill!
        val primarySlice = ArrayList<DatedRatingPoint>(cleanedSeries.size - firstPositiveIdx)
        for (idx in firstPositiveIdx until cleanedSeries.size) {
            val pt = cleanedSeries[idx]
            val normalizedAvg = if (pt.averageMark >= 1.95 && pt.averageMark <= 5.05) {
                round2(pt.averageMark)
            } else {
                0.0
            }
            if (normalizedAvg <= 0.0 && primarySlice.isNotEmpty() && primarySlice.last().averageMark <= 0.0) {
                continue
            }
            primarySlice.add(pt.copy(averageMark = normalizedAvg))
        }
        if (primarySlice.isEmpty()) {
            return invalidTrajectoryResult()
        }
        val positiveSnapshotsCount = primarySlice.count { it.averageMark >= 1.95 }
        val latestPriAvg = primarySlice.last().averageMark
        val allPrimaryDated = primarySlice.all { it.dateIso.length == 10 }

        val aux1ByDate = LinkedHashMap<String, Double>()
        val aux2ByDate = LinkedHashMap<String, Double>()
        if (allPrimaryDated) {
            mergedAuxByPeriod[aux1Period]?.let { raw ->
                for (pt in sanitizeDatedSeries(raw)) {
                    if (pt.dateIso.length == 10) {
                        aux1ByDate[pt.dateIso] = if (pt.averageMark >= 1.95 && pt.averageMark <= 5.05) {
                            round2(pt.averageMark)
                        } else {
                            0.0
                        }
                    }
                }
            }
            mergedAuxByPeriod[aux2Period]?.let { raw ->
                for (pt in sanitizeDatedSeries(raw)) {
                    if (pt.dateIso.length == 10) {
                        aux2ByDate[pt.dateIso] = if (pt.averageMark >= 1.95 && pt.averageMark <= 5.05) {
                            round2(pt.averageMark)
                        } else {
                            0.0
                        }
                    }
                }
            }
        }

        val steps = ArrayList<AlignedTimelineStep>()
        val priByDate = LinkedHashMap<String, Double>(primarySlice.size * 2)
        if (!allPrimaryDated) {
            var lastPriObs = 0.0
            var lastPriDate = ""
            for (pt in primarySlice) {
                val ep = parseIsoEpochDay(pt.dateIso) ?: Long.MIN_VALUE
                val ovChanged = pt.dateIso.isNotBlank() && pt.dateIso in overallChangedDates
                val isOrphan = ovChanged && pt.dateIso in orphanOverallDates
                val ovBonus = when {
                    isOrphan -> TRAJECTORY_OVERALL_CONFIRM_BONUS + TRAJECTORY_ORPHAN_OVERALL_EXTRA_BONUS
                    ovChanged && pt.dateIso in otherSubjectChangedDates -> TRAJECTORY_OTHER_SUBJ_OVERALL_BONUS
                    ovChanged -> TRAJECTORY_OVERALL_CONFIRM_BONUS
                    else -> 0.0
                }
                val cohort = cohortSignalsByDate[pt.dateIso]
                steps.add(
                    AlignedTimelineStep(
                        dateIso = pt.dateIso,
                        epochDay = ep,
                        priObs = pt.averageMark,
                        prevPriObs = lastPriObs,
                        prevPriDate = lastPriDate,
                        semObs = OBS_MISSING,
                        prevSemObs = OBS_MISSING,
                        prevSemDate = "",
                        monthObs = OBS_MISSING,
                        prevMonthObs = OBS_MISSING,
                        prevMonthDate = "",
                        overallChanged = ovChanged,
                        isOrphanOverallChange = isOrphan,
                        overallNeutralBonus = ovBonus,
                        cohortChangedFraction = cohort?.changedFraction ?: 0.0,
                        cohortDominantWeight = cohort?.dominantWeight ?: 0
                    )
                )
                lastPriObs = pt.averageMark
                lastPriDate = pt.dateIso
            }
        } else {
            val firstPriDate = primarySlice.first().dateIso
            val lastPriDate = primarySlice.last().dateIso
            for (pt in primarySlice) {
                priByDate[pt.dateIso] = pt.averageMark
            }
            val dateUnion = LinkedHashSet<String>(primarySlice.size + aux1ByDate.size + aux2ByDate.size)
            dateUnion.addAll(priByDate.keys)
            for (d in aux1ByDate.keys) {
                if (d in firstPriDate..lastPriDate) dateUnion.add(d)
            }
            for (d in aux2ByDate.keys) {
                if (d in firstPriDate..lastPriDate) dateUnion.add(d)
            }
            val sortedDates = dateUnion.sorted()

            var lastPriObs = 0.0
            var lastPriDateSeen = ""
            var lastSemObs = OBS_MISSING
            var lastSemDateSeen = ""
            var lastMonthObs = OBS_MISSING
            var lastMonthDateSeen = ""

            for (d in sortedDates) {
                val pObs = priByDate[d] ?: OBS_MISSING
                val sObs = aux1ByDate[d] ?: OBS_MISSING
                val mObs = aux2ByDate[d] ?: OBS_MISSING
                val ep = parseIsoEpochDay(d) ?: Long.MIN_VALUE
                val ovChanged = d in overallChangedDates
                val isOrphan = ovChanged && d in orphanOverallDates
                val ovBonus = when {
                    isOrphan -> TRAJECTORY_OVERALL_CONFIRM_BONUS + TRAJECTORY_ORPHAN_OVERALL_EXTRA_BONUS
                    ovChanged && d in otherSubjectChangedDates -> TRAJECTORY_OTHER_SUBJ_OVERALL_BONUS
                    ovChanged -> TRAJECTORY_OVERALL_CONFIRM_BONUS
                    else -> 0.0
                }
                val cohort = cohortSignalsByDate[d]
                steps.add(
                    AlignedTimelineStep(
                        dateIso = d,
                        epochDay = ep,
                        priObs = pObs,
                        prevPriObs = lastPriObs,
                        prevPriDate = lastPriDateSeen,
                        semObs = sObs,
                        prevSemObs = lastSemObs,
                        prevSemDate = lastSemDateSeen,
                        monthObs = mObs,
                        prevMonthObs = lastMonthObs,
                        prevMonthDate = lastMonthDateSeen,
                        overallChanged = ovChanged,
                        isOrphanOverallChange = isOrphan,
                        overallNeutralBonus = ovBonus,
                        cohortChangedFraction = cohort?.changedFraction ?: 0.0,
                        cohortDominantWeight = cohort?.dominantWeight ?: 0
                    )
                )
                if (pObs != OBS_MISSING) {
                    lastPriObs = pObs
                    lastPriDateSeen = d
                }
                if (sObs != OBS_MISSING) {
                    lastSemObs = sObs
                    lastSemDateSeen = d
                }
                if (mObs != OBS_MISSING) {
                    lastMonthObs = mObs
                    lastMonthDateSeen = d
                }
            }
        }

        if (steps.isEmpty()) {
            return invalidTrajectoryResult()
        }

        val hasSemSeries = steps.any { it.semObs != OBS_MISSING }
        val hasMonthSeries = steps.any { it.monthObs != OBS_MISSING }
        val isSemAliasedToYear = period == RatingDeltaPeriod.YEAR &&
            hasSemSeries &&
            detectSemAliasedToYear(priByDate, aux1ByDate)

        val firstStep = steps.first()
        val firstStepEpoch = firstStep.epochDay
        var startedFromZero = assumeStartsFromZero
            ?: (hadLeadingZero || shouldTreatAsPeriodStart(primarySlice.first(), period))

        var beam = HashMap<Long, CoupledBeamState>(effectiveBeamWidth * 2)
        val firstConfirmed = firstStep.overallChanged

        if (startedFromZero) {
            initCoupledBeamFromZero(
                beam = beam,
                step = firstStep,
                stepKey = 0,
                maxW = effectiveMaxW,
                overallConfirmed = firstConfirmed,
                baseCost = 0.0,
                prevTail = null,
                resetDates = emptyList(),
                eventKind = TrajectoryEventKind.ADDED
            )
            if (beam.isEmpty()) {
                startedFromZero = false
                initCoupledBeamFromLattice(beam, firstStep, effectiveMaxW, anchorWeightHint)
            }
        } else {
            initCoupledBeamFromLattice(beam, firstStep, effectiveMaxW, anchorWeightHint)
        }

        if (beam.isEmpty()) {
            return invalidTrajectoryResult(latestAvg = latestPriAvg, snapshotsUsed = positiveSnapshotsCount)
        }
        beam = activateInitialAuxOnBeam(
            beam = beam,
            step = firstStep,
            startedFromZero = startedFromZero,
            hasSemSeries = hasSemSeries,
            hasMonthSeries = hasMonthSeries,
            aux1Period = aux1Period,
            aux1IsSubset = aux1IsSubset,
            aux2Period = aux2Period,
            aux2IsSubset = aux2IsSubset,
            isSemAliasedToYear = isSemAliasedToYear,
            maxW = effectiveMaxW
        )
        beam = pruneCoupledBeam(beam, effectiveBeamWidth)

        for (stepIdx in 1 until steps.size) {
            val step = steps[stepIdx]
            val prevStep = steps[stepIdx - 1]
            val stepKeyBase = stepIdx * 2
            val priMissing = step.priObs < 0.0
            val priDropToZero = step.priObs >= 0.0 && step.priObs < 1.95
            val priFlat = !priMissing && !priDropToZero &&
                step.prevPriObs >= 1.95 &&
                abs(step.priObs - step.prevPriObs) < TRAJECTORY_FLAT_EPS
            val prevStepWasPriMissing = prevStep.priObs < 0.0
            val semShifted = step.semObs >= 0.0 &&
                (step.prevSemObs < 0.0 || abs(step.semObs - step.prevSemObs) >= DELTA_EPS)
            val monthShifted = step.monthObs >= 0.0 &&
                (step.prevMonthObs < 0.0 || abs(step.monthObs - step.prevMonthObs) >= DELTA_EPS)
            val auxShifted = semShifted || monthShifted
            val semJumpedPositive = step.semObs >= 1.95 && step.prevSemObs >= 1.95 &&
                abs(step.semObs - step.prevSemObs) >= DELTA_EPS
            val monthJumpedPositive = step.monthObs >= 1.95 && step.prevMonthObs >= 1.95 &&
                abs(step.monthObs - step.prevMonthObs) >= DELTA_EPS
            val anyAuxPositiveJump = semJumpedPositive || monthJumpedPositive
            val cohortBonus = if (step.cohortChangedFraction >= 0.35) TRAJECTORY_COHORT_CONFIRM_BONUS else 0.0

            val nextBeam = HashMap<Long, CoupledBeamState>(effectiveBeamWidth * 2)

            fun offer(candidate: CoupledBeamState) {
                val key = stateKeyOf(candidate)
                val existing = nextBeam[key]
                if (existing == null || candidate.cost < existing.cost - 1e-9) {
                    nextBeam[key] = candidate
                }
            }

            if (priDropToZero) {
                val isBoundary = step.prevPriDate.isNotBlank() && isPeriodBoundary(step.prevPriDate, step.dateIso, period)
                for (state in beam.values) {
                    if (state.weight <= 0) {
                        val aux = evaluateAuxTransition(
                            parent = state,
                            step = step,
                            firstStepEpoch = firstStepEpoch,
                            startedFromZero = startedFromZero,
                            hasSemSeries = hasSemSeries,
                            hasMonthSeries = hasMonthSeries,
                            aux1Period = aux1Period,
                            aux1IsSubset = aux1IsSubset,
                            aux2Period = aux2Period,
                            aux2IsSubset = aux2IsSubset,
                            isSemAliasedToYear = isSemAliasedToYear,
                            newPriS = 0,
                            newPriW = 0,
                            dS_S = 0,
                            dW_S = 0,
                            dS_M = 0,
                            dW_M = 0,
                            addS_S = 0,
                            addW_S = 0,
                            addS_M = 0,
                            addW_M = 0,
                            unwDeltaSumS = 0,
                            unwDeltaCntS = 0,
                            unwDeltaSumM = 0,
                            unwDeltaCntM = 0,
                            maxW = effectiveMaxW
                        )
                        offer(
                            CoupledBeamState(
                                sum = 0,
                                weight = 0,
                                semActive = aux.semActive,
                                semSum = aux.semSum,
                                semWeight = aux.semWeight,
                                monthActive = aux.monthActive,
                                monthSum = aux.monthSum,
                                monthWeight = aux.monthWeight,
                                cost = state.cost + aux.auxCostDelta,
                                quadrantCounts = aux.counts,
                                tail = state.tail,
                                twoMarkSteps = state.twoMarkSteps,
                                usedEditOrDelete = state.usedEditOrDelete,
                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                resetDates = state.resetDates
                            )
                        )
                        continue
                    }

                    val statePrevAvg = round2(state.sum.toDouble() / state.weight.toDouble())
                    var totalTracked = 0
                    var singleQ = -1
                    var singleSlot = -1
                    for (q in 0..3) {
                        val off = q * SLOTS_PER_QUADRANT
                        for (sl in 0 until SLOTS_PER_QUADRANT) {
                            val c = state.quadrantCounts[off + sl].toInt()
                            if (c > 0) {
                                totalTracked += c
                                singleQ = q
                                singleSlot = sl
                            }
                        }
                    }

                    if (totalTracked == 1 && singleQ >= 0 && singleSlot >= 0) {
                        val vOld = slotMark(singleSlot)
                        val wOld = slotWeight(singleSlot)
                        val oldContrib = vOld * wOld
                        val dS_S = if (aux1IsSubset && !qInSem(singleQ)) 0 else -oldContrib
                        val dW_S = if (aux1IsSubset && !qInSem(singleQ)) 0 else -wOld
                        val dS_M = if (aux2IsSubset && !qInMonth(singleQ)) 0 else -oldContrib
                        val dW_M = if (aux2IsSubset && !qInMonth(singleQ)) 0 else -wOld
                        val aux = evaluateAuxTransition(
                            parent = state,
                            step = step,
                            firstStepEpoch = firstStepEpoch,
                            startedFromZero = startedFromZero,
                            hasSemSeries = hasSemSeries,
                            hasMonthSeries = hasMonthSeries,
                            aux1Period = aux1Period,
                            aux1IsSubset = aux1IsSubset,
                            aux2Period = aux2Period,
                            aux2IsSubset = aux2IsSubset,
                            isSemAliasedToYear = isSemAliasedToYear,
                            newPriS = 0,
                            newPriW = 0,
                            dS_S = dS_S,
                            dW_S = dW_S,
                            dS_M = dS_M,
                            dW_M = dW_M,
                            addS_S = 0,
                            addW_S = 0,
                            addS_M = 0,
                            addW_M = 0,
                            unwDeltaSumS = if (dW_S != 0) -vOld else 0,
                            unwDeltaCntS = if (dW_S != 0) -1 else 0,
                            unwDeltaSumM = if (dW_M != 0) -vOld else 0,
                            unwDeltaCntM = if (dW_M != 0) -1 else 0,
                            maxW = effectiveMaxW,
                            excludeExitQ = singleQ,
                            excludeExitSlot = singleSlot
                        )
                        val delCost = TRAJECTORY_DELETE_COST +
                            markWeightPriorCost(wOld, isInitialDay = false) * 0.25 +
                            aux.auxCostDelta
                        val ev = ReconstructedMarkEvent(
                            dateIso = step.dateIso,
                            beforeAvg = statePrevAvg,
                            afterAvg = 0.0,
                            kind = TrajectoryEventKind.DELETED,
                            marks = emptyList(),
                            previousMark = InferredMarkPart(vOld, wOld),
                            cumulativeSum = 0,
                            cumulativeWeight = 0,
                            confidence = TrajectoryStepConfidence.MEDIUM,
                            confidenceScore = 0.80,
                            overallConfirmed = step.overallChanged || aux.auxConfirmed
                        )
                        offer(
                            CoupledBeamState(
                                sum = 0,
                                weight = 0,
                                semActive = aux.semActive,
                                semSum = aux.semSum,
                                semWeight = aux.semWeight,
                                monthActive = aux.monthActive,
                                monthSum = aux.monthSum,
                                monthWeight = aux.monthWeight,
                                cost = state.cost + delCost,
                                quadrantCounts = ShortArray(QUADRANT_ARRAY_SIZE),
                                tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                twoMarkSteps = state.twoMarkSteps,
                                usedEditOrDelete = true,
                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                resetDates = state.resetDates
                            )
                        )
                    } else if (isBoundary) {
                        val aux = evaluateAuxTransition(
                            parent = state,
                            step = step,
                            firstStepEpoch = firstStepEpoch,
                            startedFromZero = startedFromZero,
                            hasSemSeries = hasSemSeries,
                            hasMonthSeries = hasMonthSeries,
                            aux1Period = aux1Period,
                            aux1IsSubset = aux1IsSubset,
                            aux2Period = aux2Period,
                            aux2IsSubset = aux2IsSubset,
                            isSemAliasedToYear = isSemAliasedToYear,
                            newPriS = 0,
                            newPriW = 0,
                            dS_S = if (aux1IsSubset) -state.semSum else 0,
                            dW_S = if (aux1IsSubset) -state.semWeight else 0,
                            dS_M = if (aux2IsSubset) -state.monthSum else 0,
                            dW_M = if (aux2IsSubset) -state.monthWeight else 0,
                            addS_S = 0,
                            addW_S = 0,
                            addS_M = 0,
                            addW_M = 0,
                            unwDeltaSumS = 0,
                            unwDeltaCntS = 0,
                            unwDeltaSumM = 0,
                            unwDeltaCntM = 0,
                            maxW = effectiveMaxW
                        )
                        val ev = ReconstructedMarkEvent(
                            dateIso = step.dateIso,
                            beforeAvg = statePrevAvg,
                            afterAvg = 0.0,
                            kind = TrajectoryEventKind.PERIOD_RESET,
                            marks = emptyList(),
                            previousMark = null,
                            cumulativeSum = 0,
                            cumulativeWeight = 0,
                            confidence = TrajectoryStepConfidence.MEDIUM,
                            confidenceScore = 0.80,
                            overallConfirmed = step.overallChanged || aux.auxConfirmed
                        )
                        offer(
                            CoupledBeamState(
                                sum = 0,
                                weight = 0,
                                semActive = aux.semActive,
                                semSum = aux.semSum,
                                semWeight = aux.semWeight,
                                monthActive = aux.monthActive,
                                monthSum = aux.monthSum,
                                monthWeight = aux.monthWeight,
                                cost = state.cost + TRAJECTORY_BOUNDARY_RESET_COST + aux.auxCostDelta,
                                quadrantCounts = ShortArray(QUADRANT_ARRAY_SIZE),
                                tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                twoMarkSteps = state.twoMarkSteps,
                                usedEditOrDelete = state.usedEditOrDelete,
                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                resetDates = state.resetDates + step.dateIso
                            )
                        )
                    } else {
                        val extraMarks = (totalTracked - 1).coerceAtLeast(1)
                        val aux = evaluateAuxTransition(
                            parent = state,
                            step = step,
                            firstStepEpoch = firstStepEpoch,
                            startedFromZero = startedFromZero,
                            hasSemSeries = hasSemSeries,
                            hasMonthSeries = hasMonthSeries,
                            aux1Period = aux1Period,
                            aux1IsSubset = aux1IsSubset,
                            aux2Period = aux2Period,
                            aux2IsSubset = aux2IsSubset,
                            isSemAliasedToYear = isSemAliasedToYear,
                            newPriS = 0,
                            newPriW = 0,
                            dS_S = if (aux1IsSubset) -state.semSum else -state.sum,
                            dW_S = if (aux1IsSubset) -state.semWeight else -state.weight,
                            dS_M = if (aux2IsSubset) -state.monthSum else -state.sum,
                            dW_M = if (aux2IsSubset) -state.monthWeight else -state.weight,
                            addS_S = 0,
                            addW_S = 0,
                            addS_M = 0,
                            addW_M = 0,
                            unwDeltaSumS = 0,
                            unwDeltaCntS = 0,
                            unwDeltaSumM = 0,
                            unwDeltaCntM = 0,
                            maxW = effectiveMaxW
                        )
                        val clearCost = TRAJECTORY_DELETE_COST + 0.90 * extraMarks + aux.auxCostDelta
                        val ev = ReconstructedMarkEvent(
                            dateIso = step.dateIso,
                            beforeAvg = statePrevAvg,
                            afterAvg = 0.0,
                            kind = TrajectoryEventKind.DELETED,
                            marks = emptyList(),
                            previousMark = null,
                            cumulativeSum = 0,
                            cumulativeWeight = 0,
                            confidence = TrajectoryStepConfidence.MEDIUM,
                            confidenceScore = 0.65,
                            overallConfirmed = step.overallChanged || aux.auxConfirmed
                        )
                        offer(
                            CoupledBeamState(
                                sum = 0,
                                weight = 0,
                                semActive = aux.semActive,
                                semSum = aux.semSum,
                                semWeight = aux.semWeight,
                                monthActive = aux.monthActive,
                                monthSum = aux.monthSum,
                                monthWeight = aux.monthWeight,
                                cost = state.cost + clearCost,
                                quadrantCounts = ShortArray(QUADRANT_ARRAY_SIZE),
                                tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                twoMarkSteps = state.twoMarkSteps,
                                usedEditOrDelete = true,
                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                resetDates = state.resetDates
                            )
                        )
                        if (state.weight >= 3) {
                            val skipAux = evaluateAuxTransition(
                                parent = state,
                                step = step,
                                firstStepEpoch = firstStepEpoch,
                                startedFromZero = startedFromZero,
                                hasSemSeries = hasSemSeries,
                                hasMonthSeries = hasMonthSeries,
                                aux1Period = aux1Period,
                                aux1IsSubset = aux1IsSubset,
                                aux2Period = aux2Period,
                                aux2IsSubset = aux2IsSubset,
                                isSemAliasedToYear = isSemAliasedToYear,
                                newPriS = state.sum,
                                newPriW = state.weight,
                                dS_S = 0,
                                dW_S = 0,
                                dS_M = 0,
                                dW_M = 0,
                                addS_S = 0,
                                addW_S = 0,
                                addS_M = 0,
                                addW_M = 0,
                                unwDeltaSumS = 0,
                                unwDeltaCntS = 0,
                                unwDeltaSumM = 0,
                                unwDeltaCntM = 0,
                                maxW = effectiveMaxW
                            )
                            offer(
                                CoupledBeamState(
                                    sum = state.sum,
                                    weight = state.weight,
                                    semActive = skipAux.semActive,
                                    semSum = skipAux.semSum,
                                    semWeight = skipAux.semWeight,
                                    monthActive = skipAux.monthActive,
                                    monthSum = skipAux.monthSum,
                                    monthWeight = skipAux.monthWeight,
                                    cost = state.cost + TRAJECTORY_TRANSIENT_ZERO_SKIP_COST + skipAux.auxCostDelta,
                                    quadrantCounts = skipAux.counts,
                                    tail = state.tail,
                                    twoMarkSteps = state.twoMarkSteps,
                                    usedEditOrDelete = state.usedEditOrDelete,
                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                    resetDates = state.resetDates
                                )
                            )
                        }
                    }
                }
            } else if (priFlat || priMissing) {
                for (state in beam.values) {
                    if (state.weight <= 0) {
                        if (priMissing) {
                            val aux = evaluateAuxTransition(
                                parent = state,
                                step = step,
                                firstStepEpoch = firstStepEpoch,
                                startedFromZero = startedFromZero,
                                hasSemSeries = hasSemSeries,
                                hasMonthSeries = hasMonthSeries,
                                aux1Period = aux1Period,
                                aux1IsSubset = aux1IsSubset,
                                aux2Period = aux2Period,
                                aux2IsSubset = aux2IsSubset,
                                isSemAliasedToYear = isSemAliasedToYear,
                                newPriS = 0,
                                newPriW = 0,
                                dS_S = 0,
                                dW_S = 0,
                                dS_M = 0,
                                dW_M = 0,
                                addS_S = 0,
                                addW_S = 0,
                                addS_M = 0,
                                addW_M = 0,
                                unwDeltaSumS = 0,
                                unwDeltaCntS = 0,
                                unwDeltaSumM = 0,
                                unwDeltaCntM = 0,
                                maxW = effectiveMaxW
                            )
                            offer(
                                CoupledBeamState(
                                    sum = 0,
                                    weight = 0,
                                    semActive = aux.semActive,
                                    semSum = aux.semSum,
                                    semWeight = aux.semWeight,
                                    monthActive = aux.monthActive,
                                    monthSum = aux.monthSum,
                                    monthWeight = aux.monthWeight,
                                    cost = state.cost + aux.auxCostDelta,
                                    quadrantCounts = aux.counts,
                                    tail = state.tail,
                                    twoMarkSteps = state.twoMarkSteps,
                                    usedEditOrDelete = state.usedEditOrDelete,
                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                    resetDates = state.resetDates
                                )
                            )
                        } else {
                            val reopenMap = HashMap<Long, CoupledBeamState>(16)
                            initCoupledBeamFromZero(
                                beam = reopenMap,
                                step = step,
                                stepKey = stepKeyBase,
                                maxW = effectiveMaxW,
                                overallConfirmed = step.overallChanged,
                                baseCost = state.cost,
                                prevTail = state.tail,
                                resetDates = state.resetDates,
                                eventKind = TrajectoryEventKind.ADDED,
                                beforeAvg = 0.0,
                                carryUsedEditOrDelete = state.usedEditOrDelete,
                                carryUsedUnmodeledFallback = state.usedUnmodeledFallback,
                                hasSemSeries = hasSemSeries,
                                hasMonthSeries = hasMonthSeries,
                                aux1Period = aux1Period,
                                aux1IsSubset = aux1IsSubset,
                                aux2Period = aux2Period,
                                aux2IsSubset = aux2IsSubset,
                                isSemAliasedToYear = isSemAliasedToYear,
                                parentForAuxReset = state,
                                firstStepEpoch = firstStepEpoch
                            )
                            for (rs in reopenMap.values) offer(rs)
                        }
                        continue
                    }

                    val parentAvg = round2(state.sum.toDouble() / state.weight.toDouble())

                    // 1) NONE (0 новых оценок в primary; автоматически обрабатывает rolling-30 aging out!)
                    val noneAux = evaluateAuxTransition(
                        parent = state,
                        step = step,
                        firstStepEpoch = firstStepEpoch,
                        startedFromZero = startedFromZero,
                        hasSemSeries = hasSemSeries,
                        hasMonthSeries = hasMonthSeries,
                        aux1Period = aux1Period,
                        aux1IsSubset = aux1IsSubset,
                        aux2Period = aux2Period,
                        aux2IsSubset = aux2IsSubset,
                        isSemAliasedToYear = isSemAliasedToYear,
                        newPriS = state.sum,
                        newPriW = state.weight,
                        dS_S = 0,
                        dW_S = 0,
                        dS_M = 0,
                        dW_M = 0,
                        addS_S = 0,
                        addW_S = 0,
                        addS_M = 0,
                        addW_M = 0,
                        unwDeltaSumS = 0,
                        unwDeltaCntS = 0,
                        unwDeltaSumM = 0,
                        unwDeltaCntM = 0,
                        maxW = effectiveMaxW
                    )
                    val noneExactAux = !noneAux.usedAnyDesync && noneAux.auxCostDelta < 0.50
                    if (noneAux.auxCostDelta == 0.0 &&
                        noneAux.semActive == state.semActive &&
                        noneAux.semSum == state.semSum &&
                        noneAux.semWeight == state.semWeight &&
                        noneAux.monthActive == state.monthActive &&
                        noneAux.monthSum == state.monthSum &&
                        noneAux.monthWeight == state.monthWeight &&
                        noneAux.counts === state.quadrantCounts
                    ) {
                        offer(state)
                    } else {
                        offer(
                            CoupledBeamState(
                                sum = state.sum,
                                weight = state.weight,
                                semActive = noneAux.semActive,
                                semSum = noneAux.semSum,
                                semWeight = noneAux.semWeight,
                                monthActive = noneAux.monthActive,
                                monthSum = noneAux.monthSum,
                                monthWeight = noneAux.monthWeight,
                                cost = state.cost + noneAux.auxCostDelta,
                                quadrantCounts = noneAux.counts,
                                tail = state.tail,
                                twoMarkSteps = state.twoMarkSteps,
                                usedEditOrDelete = state.usedEditOrDelete,
                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                resetDates = state.resetDates
                            )
                        )
                    }

                    // 2) 1 скрытая нейтральная оценка (priFlat) или 1 новая оценка на пропущенной primary-дате (priMissing)
                    var foundExactAux1Mark = false
                    for (opt in singleMarkOptions) {
                        val newW = state.weight + opt.weight
                        if (newW > effectiveMaxW) continue
                        val newS = state.sum + opt.deltaSum
                        if (!priMissing && !matchesRoundedAvg(newS, newW, step.priObs)) continue

                        val aux = evaluateAuxTransition(
                            parent = state,
                            step = step,
                            firstStepEpoch = firstStepEpoch,
                            startedFromZero = startedFromZero,
                            hasSemSeries = hasSemSeries,
                            hasMonthSeries = hasMonthSeries,
                            aux1Period = aux1Period,
                            aux1IsSubset = aux1IsSubset,
                            aux2Period = aux2Period,
                            aux2IsSubset = aux2IsSubset,
                            isSemAliasedToYear = isSemAliasedToYear,
                            newPriS = newS,
                            newPriW = newW,
                            dS_S = opt.deltaSum,
                            dW_S = opt.weight,
                            dS_M = opt.deltaSum,
                            dW_M = opt.weight,
                            addS_S = opt.deltaSum,
                            addW_S = opt.weight,
                            addS_M = opt.deltaSum,
                            addW_M = opt.weight,
                            unwDeltaSumS = opt.mark,
                            unwDeltaCntS = 1,
                            unwDeltaSumM = opt.mark,
                            unwDeltaCntM = 1,
                            maxW = effectiveMaxW
                        )
                        if (priMissing && aux.usedAnyDesync) continue
                        if (!aux.usedAnyDesync && aux.auxCostDelta < 0.50) {
                            foundExactAux1Mark = true
                        }

                        val stepCost = if (priMissing) {
                            maxOf(0.0, opt.priorCost - cohortBonus) + aux.auxCostDelta
                        } else {
                            val isExactSameValue = abs(opt.mark.toDouble() - step.priObs) < 0.05
                            val maskExtra = if (isExactSameValue) 0.0 else TRAJECTORY_ROUNDING_MASKED_EXTRA_COST
                            val auxJumpConfirmed = aux.auxConfirmed && anyAuxPositiveJump && !aux.usedAnyDesync
                            val auxBonus = if (aux.auxConfirmed) TRAJECTORY_AUX_SUBJECT_CONFIRM_BONUS else 0.0
                            if (auxJumpConfirmed) {
                                0.02 + opt.priorCost * 0.5 +
                                    roundingBoundaryPenalty(newS, newW, step.priObs) +
                                    aux.auxCostDelta
                            } else {
                                maxOf(
                                    0.05,
                                    TRAJECTORY_NEUTRAL_MARK_COST +
                                        opt.priorCost +
                                        maskExtra +
                                        roundingBoundaryPenalty(newS, newW, step.priObs) -
                                        step.overallNeutralBonus -
                                        auxBonus -
                                        cohortBonus
                                ) + aux.auxCostDelta
                            }
                        }

                        val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                        val idx11 = qIdx(Q_11, markWeightSlot(opt.mark, opt.weight))
                        newCounts[idx11] = (newCounts[idx11].toInt() + 1).toShort()

                        val ev = ReconstructedMarkEvent(
                            dateIso = step.dateIso,
                            beforeAvg = if (priMissing) parentAvg else step.prevPriObs,
                            afterAvg = if (priMissing) round2(newS.toDouble() / newW.toDouble()) else step.priObs,
                            kind = if (priMissing) TrajectoryEventKind.ADDED else TrajectoryEventKind.NEUTRAL_INFERRED,
                            marks = listOf(InferredMarkPart(opt.mark, opt.weight)),
                            previousMark = null,
                            cumulativeSum = newS,
                            cumulativeWeight = newW,
                            confidence = TrajectoryStepConfidence.MEDIUM,
                            confidenceScore = 0.75,
                            overallConfirmed = step.overallChanged || aux.auxConfirmed
                        )
                        offer(
                            CoupledBeamState(
                                sum = newS,
                                weight = newW,
                                semActive = aux.semActive,
                                semSum = aux.semSum,
                                semWeight = aux.semWeight,
                                monthActive = aux.monthActive,
                                monthSum = aux.monthSum,
                                monthWeight = aux.monthWeight,
                                cost = state.cost + stepCost,
                                quadrantCounts = newCounts,
                                tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                twoMarkSteps = state.twoMarkSteps,
                                usedEditOrDelete = state.usedEditOrDelete,
                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                resetDates = state.resetDates
                            )
                        )
                    }

                    // 3) 2-оценочная скрытая нейтральная пара (напр., +5×1 + 4×1 при 4.50 -> 4.50) или 2 оценки на priMissing
                    if (auxShifted && !noneExactAux && !foundExactAux1Mark) {
                        for (opt in twoMarkOptions) {
                            val newW = state.weight + opt.deltaWeight
                            if (newW > effectiveMaxW) continue
                            val newS = state.sum + opt.deltaSum
                            if (!priMissing && !matchesRoundedAvg(newS, newW, step.priObs)) continue

                            val aux = evaluateAuxTransition(
                                parent = state,
                                step = step,
                                firstStepEpoch = firstStepEpoch,
                                startedFromZero = startedFromZero,
                                hasSemSeries = hasSemSeries,
                                hasMonthSeries = hasMonthSeries,
                                aux1Period = aux1Period,
                                aux1IsSubset = aux1IsSubset,
                                aux2Period = aux2Period,
                                aux2IsSubset = aux2IsSubset,
                                isSemAliasedToYear = isSemAliasedToYear,
                                newPriS = newS,
                                newPriW = newW,
                                dS_S = opt.deltaSum,
                                dW_S = opt.deltaWeight,
                                dS_M = opt.deltaSum,
                                dW_M = opt.deltaWeight,
                                addS_S = opt.deltaSum,
                                addW_S = opt.deltaWeight,
                                addS_M = opt.deltaSum,
                                addW_M = opt.deltaWeight,
                                unwDeltaSumS = opt.m1 + opt.m2,
                                unwDeltaCntS = 2,
                                unwDeltaSumM = opt.m1 + opt.m2,
                                unwDeltaCntM = 2,
                                maxW = effectiveMaxW
                            )
                            if (aux.usedAnyDesync) continue

                            val baseCost = if (priMissing) TRAJECTORY_TWO_MARK_DAY_COST else TRAJECTORY_NEUTRAL_TWO_MARK_COST
                            val auxBonus = if (aux.auxConfirmed) TRAJECTORY_AUX_SUBJECT_CONFIRM_BONUS else 0.0
                            val rPen = if (priMissing) 0.0 else roundingBoundaryPenalty(newS, newW, step.priObs)
                            val stepCost = maxOf(0.10, baseCost + opt.priorCost + rPen - auxBonus) + aux.auxCostDelta

                            val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                            val idx1 = qIdx(Q_11, markWeightSlot(opt.m1, opt.w1))
                            val idx2 = qIdx(Q_11, markWeightSlot(opt.m2, opt.w2))
                            newCounts[idx1] = (newCounts[idx1].toInt() + 1).toShort()
                            newCounts[idx2] = (newCounts[idx2].toInt() + 1).toShort()

                            val ev = ReconstructedMarkEvent(
                                dateIso = step.dateIso,
                                beforeAvg = if (priMissing) parentAvg else step.prevPriObs,
                                afterAvg = if (priMissing) round2(newS.toDouble() / newW.toDouble()) else step.priObs,
                                kind = if (priMissing) TrajectoryEventKind.ADDED else TrajectoryEventKind.NEUTRAL_INFERRED,
                                marks = listOf(
                                    InferredMarkPart(opt.m1, opt.w1),
                                    InferredMarkPart(opt.m2, opt.w2)
                                ),
                                previousMark = null,
                                cumulativeSum = newS,
                                cumulativeWeight = newW,
                                confidence = TrajectoryStepConfidence.MEDIUM,
                                confidenceScore = 0.72,
                                overallConfirmed = step.overallChanged || aux.auxConfirmed
                            )
                            offer(
                                CoupledBeamState(
                                    sum = newS,
                                    weight = newW,
                                    semActive = aux.semActive,
                                    semSum = aux.semSum,
                                    semWeight = aux.semWeight,
                                    monthActive = aux.monthActive,
                                    monthSum = aux.monthSum,
                                    monthWeight = aux.monthWeight,
                                    cost = state.cost + stepCost,
                                    quadrantCounts = newCounts,
                                    tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                    twoMarkSteps = state.twoMarkSteps + 1,
                                    usedEditOrDelete = state.usedEditOrDelete,
                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                    resetDates = state.resetDates
                                )
                            )
                        }

                        // 4) Скрытое/невыравненное удаление или правка (при priMissing или большом W на flat primary)
                        if (priMissing || state.weight >= 20) {
                            for (q in 0..3) {
                                val off = q * SLOTS_PER_QUADRANT
                                for (oldSlot in 0 until SLOTS_PER_QUADRANT) {
                                    if (state.quadrantCounts[off + oldSlot] <= 0) continue
                                    val vOld = slotMark(oldSlot)
                                    val wOld = slotWeight(oldSlot)
                                    val oldContrib = vOld * wOld
                                    val delW = state.weight - wOld
                                    val delS = state.sum - oldContrib
                                    if (delW >= 1 && (priMissing || matchesRoundedAvg(delS, delW, step.priObs))) {
                                        val dS_S = if (aux1IsSubset && !qInSem(q)) 0 else -oldContrib
                                        val dW_S = if (aux1IsSubset && !qInSem(q)) 0 else -wOld
                                        val dS_M = if (aux2IsSubset && !qInMonth(q)) 0 else -oldContrib
                                        val dW_M = if (aux2IsSubset && !qInMonth(q)) 0 else -wOld
                                        val aux = evaluateAuxTransition(
                                            parent = state,
                                            step = step,
                                            firstStepEpoch = firstStepEpoch,
                                            startedFromZero = startedFromZero,
                                            hasSemSeries = hasSemSeries,
                                            hasMonthSeries = hasMonthSeries,
                                            aux1Period = aux1Period,
                                            aux1IsSubset = aux1IsSubset,
                                            aux2Period = aux2Period,
                                            aux2IsSubset = aux2IsSubset,
                                            isSemAliasedToYear = isSemAliasedToYear,
                                            newPriS = delS,
                                            newPriW = delW,
                                            dS_S = dS_S,
                                            dW_S = dW_S,
                                            dS_M = dS_M,
                                            dW_M = dW_M,
                                            addS_S = 0,
                                            addW_S = 0,
                                            addS_M = 0,
                                            addW_M = 0,
                                            unwDeltaSumS = if (dW_S != 0) -vOld else 0,
                                            unwDeltaCntS = if (dW_S != 0) -1 else 0,
                                            unwDeltaSumM = if (dW_M != 0) -vOld else 0,
                                            unwDeltaCntM = if (dW_M != 0) -1 else 0,
                                            maxW = effectiveMaxW,
                                            excludeExitQ = q,
                                            excludeExitSlot = oldSlot
                                        )
                                        if (!aux.usedAnyDesync) {
                                            val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                                            newCounts[off + oldSlot] = (newCounts[off + oldSlot].toInt() - 1).toShort()
                                            val delCost = TRAJECTORY_DELETE_COST +
                                                markWeightPriorCost(wOld, isInitialDay = false) * 0.25 +
                                                aux.auxCostDelta
                                            val ev = ReconstructedMarkEvent(
                                                dateIso = step.dateIso,
                                                beforeAvg = parentAvg,
                                                afterAvg = if (priMissing) round2(delS.toDouble() / delW.toDouble()) else step.priObs,
                                                kind = TrajectoryEventKind.DELETED,
                                                marks = emptyList(),
                                                previousMark = InferredMarkPart(vOld, wOld),
                                                cumulativeSum = delS,
                                                cumulativeWeight = delW,
                                                confidence = TrajectoryStepConfidence.MEDIUM,
                                                confidenceScore = 0.70,
                                                overallConfirmed = step.overallChanged || aux.auxConfirmed
                                            )
                                            offer(
                                                CoupledBeamState(
                                                    sum = delS,
                                                    weight = delW,
                                                    semActive = aux.semActive,
                                                    semSum = aux.semSum,
                                                    semWeight = aux.semWeight,
                                                    monthActive = aux.monthActive,
                                                    monthSum = aux.monthSum,
                                                    monthWeight = aux.monthWeight,
                                                    cost = state.cost + delCost,
                                                    quadrantCounts = newCounts,
                                                    tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                                    twoMarkSteps = state.twoMarkSteps,
                                                    usedEditOrDelete = true,
                                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                                    resetDates = state.resetDates
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val sortedParents = beam.values.sortedWith(
                    compareBy<CoupledBeamState> { it.cost }.thenBy { it.weight }.thenBy { it.sum }
                )

                // 0) Переоткрытие после пустого состояния (0, 0)
                for (state in sortedParents) {
                    if (state.weight == 0) {
                        val reopenMap = HashMap<Long, CoupledBeamState>(16)
                        initCoupledBeamFromZero(
                            beam = reopenMap,
                            step = step,
                            stepKey = stepKeyBase,
                            maxW = effectiveMaxW,
                            overallConfirmed = step.overallChanged,
                            baseCost = state.cost,
                            prevTail = state.tail,
                            resetDates = state.resetDates,
                            eventKind = TrajectoryEventKind.ADDED,
                            beforeAvg = 0.0,
                            carryUsedEditOrDelete = state.usedEditOrDelete,
                            carryUsedUnmodeledFallback = state.usedUnmodeledFallback,
                            hasSemSeries = hasSemSeries,
                            hasMonthSeries = hasMonthSeries,
                            aux1Period = aux1Period,
                            aux1IsSubset = aux1IsSubset,
                            aux2Period = aux2Period,
                            aux2IsSubset = aux2IsSubset,
                            isSemAliasedToYear = isSemAliasedToYear,
                            parentForAuxReset = state,
                            firstStepEpoch = firstStepEpoch
                        )
                        for (rs in reopenMap.values) offer(rs)
                    }
                }

                val positiveParents = sortedParents.filter { it.weight > 0 }
                val effectivePrevAvg = if (step.prevPriObs >= 1.95) step.prevPriObs else step.priObs

                // 0b) Если предыдущий шаг был priMissing или 0.0 (возможный catch-up / пропуск API) и состояние уже совпадает
                if (prevStepWasPriMissing || step.prevPriObs < 1.95) {
                    for (state in positiveParents) {
                        if (matchesRoundedAvg(state.sum, state.weight, step.priObs)) {
                            val aux = evaluateAuxTransition(
                                parent = state,
                                step = step,
                                firstStepEpoch = firstStepEpoch,
                                startedFromZero = startedFromZero,
                                hasSemSeries = hasSemSeries,
                                hasMonthSeries = hasMonthSeries,
                                aux1Period = aux1Period,
                                aux1IsSubset = aux1IsSubset,
                                aux2Period = aux2Period,
                                aux2IsSubset = aux2IsSubset,
                                isSemAliasedToYear = isSemAliasedToYear,
                                newPriS = state.sum,
                                newPriW = state.weight,
                                dS_S = 0,
                                dW_S = 0,
                                dS_M = 0,
                                dW_M = 0,
                                addS_S = 0,
                                addW_S = 0,
                                addS_M = 0,
                                addW_M = 0,
                                unwDeltaSumS = 0,
                                unwDeltaCntS = 0,
                                unwDeltaSumM = 0,
                                unwDeltaCntM = 0,
                                maxW = effectiveMaxW
                            )
                            offer(
                                CoupledBeamState(
                                    sum = state.sum,
                                    weight = state.weight,
                                    semActive = aux.semActive,
                                    semSum = aux.semSum,
                                    semWeight = aux.semWeight,
                                    monthActive = aux.monthActive,
                                    monthSum = aux.monthSum,
                                    monthWeight = aux.monthWeight,
                                    cost = state.cost + roundingBoundaryPenalty(state.sum, state.weight, step.priObs) + aux.auxCostDelta,
                                    quadrantCounts = aux.counts,
                                    tail = state.tail,
                                    twoMarkSteps = state.twoMarkSteps,
                                    usedEditOrDelete = state.usedEditOrDelete,
                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                    resetDates = state.resetDates
                                )
                            )
                        }
                    }
                }

                // 1) ADDED_1_MARK (в Q_11, v ∈ 2..5, w ∈ 1..3)
                for (state in positiveParents) {
                    val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                        step.prevPriObs
                    } else {
                        round2(state.sum.toDouble() / state.weight.toDouble())
                    }
                    for (opt in singleMarkOptions) {
                        val newW = state.weight + opt.weight
                        if (newW > effectiveMaxW) continue
                        val newS = state.sum + opt.deltaSum
                        if (!matchesRoundedAvg(newS, newW, step.priObs)) continue

                        val aux = evaluateAuxTransition(
                            parent = state,
                            step = step,
                            firstStepEpoch = firstStepEpoch,
                            startedFromZero = startedFromZero,
                            hasSemSeries = hasSemSeries,
                            hasMonthSeries = hasMonthSeries,
                            aux1Period = aux1Period,
                            aux1IsSubset = aux1IsSubset,
                            aux2Period = aux2Period,
                            aux2IsSubset = aux2IsSubset,
                            isSemAliasedToYear = isSemAliasedToYear,
                            newPriS = newS,
                            newPriW = newW,
                            dS_S = opt.deltaSum,
                            dW_S = opt.weight,
                            dS_M = opt.deltaSum,
                            dW_M = opt.weight,
                            addS_S = opt.deltaSum,
                            addW_S = opt.weight,
                            addS_M = opt.deltaSum,
                            addW_M = opt.weight,
                            unwDeltaSumS = opt.mark,
                            unwDeltaCntS = 1,
                            unwDeltaSumM = opt.mark,
                            unwDeltaCntM = 1,
                            maxW = effectiveMaxW
                        )
                        val stepCost = maxOf(0.0, opt.priorCost - cohortBonus) +
                            roundingBoundaryPenalty(newS, newW, step.priObs) +
                            aux.auxCostDelta
                        val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                        val idx11 = qIdx(Q_11, markWeightSlot(opt.mark, opt.weight))
                        newCounts[idx11] = (newCounts[idx11].toInt() + 1).toShort()

                        val ev = ReconstructedMarkEvent(
                            dateIso = step.dateIso,
                            beforeAvg = parentAvg,
                            afterAvg = step.priObs,
                            kind = TrajectoryEventKind.ADDED,
                            marks = listOf(InferredMarkPart(opt.mark, opt.weight)),
                            previousMark = null,
                            cumulativeSum = newS,
                            cumulativeWeight = newW,
                            confidence = TrajectoryStepConfidence.MEDIUM,
                            confidenceScore = 0.80,
                            overallConfirmed = step.overallChanged || aux.auxConfirmed
                        )
                        offer(
                            CoupledBeamState(
                                sum = newS,
                                weight = newW,
                                semActive = aux.semActive,
                                semSum = aux.semSum,
                                semWeight = aux.semWeight,
                                monthActive = aux.monthActive,
                                monthSum = aux.monthSum,
                                monthWeight = aux.monthWeight,
                                cost = state.cost + stepCost,
                                quadrantCounts = newCounts,
                                tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                twoMarkSteps = state.twoMarkSteps,
                                usedEditOrDelete = state.usedEditOrDelete,
                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                resetDates = state.resetDates
                            )
                        )
                    }
                }

                // 1b) ADDED_1_MARK_BACKDATED (в Q_10: урок >30 дней назад — YEAR & SEMESTER меняются, MONTH остаётся плоским!)
                val monthFlatForBackdate = hasMonthSeries && aux2IsSubset &&
                    step.monthObs >= 1.95 &&
                    (step.prevMonthObs < 0.0 || abs(step.monthObs - step.prevMonthObs) < TRAJECTORY_FLAT_EPS)
                if (monthFlatForBackdate) {
                    for (state in positiveParents) {
                        if (!state.monthActive) continue
                        val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                            step.prevPriObs
                        } else {
                            round2(state.sum.toDouble() / state.weight.toDouble())
                        }
                        for (opt in singleMarkOptions) {
                            val newW = state.weight + opt.weight
                            if (newW > effectiveMaxW) continue
                            val newS = state.sum + opt.deltaSum
                            if (!matchesRoundedAvg(newS, newW, step.priObs)) continue

                            val aux = evaluateAuxTransition(
                                parent = state,
                                step = step,
                                firstStepEpoch = firstStepEpoch,
                                startedFromZero = startedFromZero,
                                hasSemSeries = hasSemSeries,
                                hasMonthSeries = hasMonthSeries,
                                aux1Period = aux1Period,
                                aux1IsSubset = aux1IsSubset,
                                aux2Period = aux2Period,
                                aux2IsSubset = aux2IsSubset,
                                isSemAliasedToYear = isSemAliasedToYear,
                                newPriS = newS,
                                newPriW = newW,
                                dS_S = opt.deltaSum,
                                dW_S = opt.weight,
                                dS_M = 0,
                                dW_M = 0,
                                addS_S = opt.deltaSum,
                                addW_S = opt.weight,
                                addS_M = 0,
                                addW_M = 0,
                                unwDeltaSumS = opt.mark,
                                unwDeltaCntS = 1,
                                unwDeltaSumM = 0,
                                unwDeltaCntM = 0,
                                maxW = effectiveMaxW
                            )
                            val stepCost = TRAJECTORY_BACKDATED_ADD_COST +
                                opt.priorCost +
                                roundingBoundaryPenalty(newS, newW, step.priObs) +
                                aux.auxCostDelta
                            val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                            val idx10 = qIdx(Q_10, markWeightSlot(opt.mark, opt.weight))
                            newCounts[idx10] = (newCounts[idx10].toInt() + 1).toShort()

                            val ev = ReconstructedMarkEvent(
                                dateIso = step.dateIso,
                                beforeAvg = parentAvg,
                                afterAvg = step.priObs,
                                kind = TrajectoryEventKind.ADDED,
                                marks = listOf(InferredMarkPart(opt.mark, opt.weight)),
                                previousMark = null,
                                cumulativeSum = newS,
                                cumulativeWeight = newW,
                                confidence = TrajectoryStepConfidence.MEDIUM,
                                confidenceScore = 0.78,
                                overallConfirmed = step.overallChanged || aux.auxConfirmed
                            )
                            offer(
                                CoupledBeamState(
                                    sum = newS,
                                    weight = newW,
                                    semActive = aux.semActive,
                                    semSum = aux.semSum,
                                    semWeight = aux.semWeight,
                                    monthActive = aux.monthActive,
                                    monthSum = aux.monthSum,
                                    monthWeight = aux.monthWeight,
                                    cost = state.cost + stepCost,
                                    quadrantCounts = newCounts,
                                    tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                    twoMarkSteps = state.twoMarkSteps,
                                    usedEditOrDelete = state.usedEditOrDelete,
                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                    resetDates = state.resetDates
                                )
                            )
                        }
                    }
                }

                // 2) ADDED_2_MARK (2 новые оценки за один день в Q_11)
                val twoMarkParents = if (nextBeam.isEmpty()) {
                    positiveParents
                } else {
                    positiveParents.take(minOf(positiveParents.size, 24))
                }
                for (state in twoMarkParents) {
                    val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                        step.prevPriObs
                    } else {
                        round2(state.sum.toDouble() / state.weight.toDouble())
                    }
                    for (opt in twoMarkOptions) {
                        val newW = state.weight + opt.deltaWeight
                        if (newW > effectiveMaxW) continue
                        val newS = state.sum + opt.deltaSum
                        if (!matchesRoundedAvg(newS, newW, step.priObs)) continue

                        val aux = evaluateAuxTransition(
                            parent = state,
                            step = step,
                            firstStepEpoch = firstStepEpoch,
                            startedFromZero = startedFromZero,
                            hasSemSeries = hasSemSeries,
                            hasMonthSeries = hasMonthSeries,
                            aux1Period = aux1Period,
                            aux1IsSubset = aux1IsSubset,
                            aux2Period = aux2Period,
                            aux2IsSubset = aux2IsSubset,
                            isSemAliasedToYear = isSemAliasedToYear,
                            newPriS = newS,
                            newPriW = newW,
                            dS_S = opt.deltaSum,
                            dW_S = opt.deltaWeight,
                            dS_M = opt.deltaSum,
                            dW_M = opt.deltaWeight,
                            addS_S = opt.deltaSum,
                            addW_S = opt.deltaWeight,
                            addS_M = opt.deltaSum,
                            addW_M = opt.deltaWeight,
                            unwDeltaSumS = opt.m1 + opt.m2,
                            unwDeltaCntS = 2,
                            unwDeltaSumM = opt.m1 + opt.m2,
                            unwDeltaCntM = 2,
                            maxW = effectiveMaxW
                        )
                        val stepCost = TRAJECTORY_TWO_MARK_DAY_COST +
                            opt.priorCost +
                            roundingBoundaryPenalty(newS, newW, step.priObs) +
                            aux.auxCostDelta
                        val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                        val idx1 = qIdx(Q_11, markWeightSlot(opt.m1, opt.w1))
                        val idx2 = qIdx(Q_11, markWeightSlot(opt.m2, opt.w2))
                        newCounts[idx1] = (newCounts[idx1].toInt() + 1).toShort()
                        newCounts[idx2] = (newCounts[idx2].toInt() + 1).toShort()

                        val ev = ReconstructedMarkEvent(
                            dateIso = step.dateIso,
                            beforeAvg = parentAvg,
                            afterAvg = step.priObs,
                            kind = TrajectoryEventKind.ADDED,
                            marks = listOf(
                                InferredMarkPart(opt.m1, opt.w1),
                                InferredMarkPart(opt.m2, opt.w2)
                            ),
                            previousMark = null,
                            cumulativeSum = newS,
                            cumulativeWeight = newW,
                            confidence = TrajectoryStepConfidence.MEDIUM,
                            confidenceScore = 0.70,
                            overallConfirmed = step.overallChanged || aux.auxConfirmed
                        )
                        offer(
                            CoupledBeamState(
                                sum = newS,
                                weight = newW,
                                semActive = aux.semActive,
                                semSum = aux.semSum,
                                semWeight = aux.semWeight,
                                monthActive = aux.monthActive,
                                monthSum = aux.monthSum,
                                monthWeight = aux.monthWeight,
                                cost = state.cost + stepCost,
                                quadrantCounts = newCounts,
                                tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                twoMarkSteps = state.twoMarkSteps + 1,
                                usedEditOrDelete = state.usedEditOrDelete,
                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                resetDates = state.resetDates
                            )
                        )
                    }
                }

                // 3) Квадрантно-маршрутизируемые мутации: DELETED_1_MARK и EDITED_1_MARK по Q_11, Q_10, Q_01, Q_00
                val mutationParents = if (nextBeam.isEmpty()) {
                    positiveParents
                } else {
                    positiveParents.take(minOf(positiveParents.size, 16))
                }
                for (state in mutationParents) {
                    if (totalTrackedMarks(state.quadrantCounts) <= 0) continue
                    val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                        step.prevPriObs
                    } else {
                        round2(state.sum.toDouble() / state.weight.toDouble())
                    }

                    for (q in 0..3) {
                        val qOff = q * SLOTS_PER_QUADRANT
                        val inSem = !aux1IsSubset || qInSem(q)
                        val inMonth = !aux2IsSubset || qInMonth(q)
                        for (oldSlot in 0 until SLOTS_PER_QUADRANT) {
                            if (state.quadrantCounts[qOff + oldSlot] <= 0) continue
                            val vOld = slotMark(oldSlot)
                            val wOld = slotWeight(oldSlot)
                            val oldContribution = vOld * wOld

                            // 3a) DELETED_1_MARK из квадранта q
                            val delW = state.weight - wOld
                            val delS = state.sum - oldContribution
                            if (delW >= 1 && matchesRoundedAvg(delS, delW, step.priObs)) {
                                val dS_S = if (inSem) -oldContribution else 0
                                val dW_S = if (inSem) -wOld else 0
                                val dS_M = if (inMonth) -oldContribution else 0
                                val dW_M = if (inMonth) -wOld else 0
                                val aux = evaluateAuxTransition(
                                    parent = state,
                                    step = step,
                                    firstStepEpoch = firstStepEpoch,
                                    startedFromZero = startedFromZero,
                                    hasSemSeries = hasSemSeries,
                                    hasMonthSeries = hasMonthSeries,
                                    aux1Period = aux1Period,
                                    aux1IsSubset = aux1IsSubset,
                                    aux2Period = aux2Period,
                                    aux2IsSubset = aux2IsSubset,
                                    isSemAliasedToYear = isSemAliasedToYear,
                                    newPriS = delS,
                                    newPriW = delW,
                                    dS_S = dS_S,
                                    dW_S = dW_S,
                                    dS_M = dS_M,
                                    dW_M = dW_M,
                                    addS_S = 0,
                                    addW_S = 0,
                                    addS_M = 0,
                                    addW_M = 0,
                                    unwDeltaSumS = if (inSem) -vOld else 0,
                                    unwDeltaCntS = if (inSem) -1 else 0,
                                    unwDeltaSumM = if (inMonth) -vOld else 0,
                                    unwDeltaCntM = if (inMonth) -1 else 0,
                                    maxW = effectiveMaxW,
                                    excludeExitQ = q,
                                    excludeExitSlot = oldSlot
                                )
                                val delCost = TRAJECTORY_DELETE_COST +
                                    markWeightPriorCost(wOld, isInitialDay = false) * 0.25 +
                                    roundingBoundaryPenalty(delS, delW, step.priObs) +
                                    aux.auxCostDelta
                                val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                                newCounts[qOff + oldSlot] = (newCounts[qOff + oldSlot].toInt() - 1).toShort()
                                val ev = ReconstructedMarkEvent(
                                    dateIso = step.dateIso,
                                    beforeAvg = parentAvg,
                                    afterAvg = step.priObs,
                                    kind = TrajectoryEventKind.DELETED,
                                    marks = emptyList(),
                                    previousMark = InferredMarkPart(vOld, wOld),
                                    cumulativeSum = delS,
                                    cumulativeWeight = delW,
                                    confidence = TrajectoryStepConfidence.MEDIUM,
                                    confidenceScore = 0.70,
                                    overallConfirmed = step.overallChanged || aux.auxConfirmed
                                )
                                offer(
                                    CoupledBeamState(
                                        sum = delS,
                                        weight = delW,
                                        semActive = aux.semActive,
                                        semSum = aux.semSum,
                                        semWeight = aux.semWeight,
                                        monthActive = aux.monthActive,
                                        monthSum = aux.monthSum,
                                        monthWeight = aux.monthWeight,
                                        cost = state.cost + delCost,
                                        quadrantCounts = newCounts,
                                        tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                        twoMarkSteps = state.twoMarkSteps,
                                        usedEditOrDelete = true,
                                        usedUnmodeledFallback = state.usedUnmodeledFallback,
                                        resetDates = state.resetDates
                                    )
                                )
                            }

                            // 3b) EDITED_1_MARK в квадранте q (сохраняет квадрант даты урока!)
                            for (newSlot in 0 until SLOTS_PER_QUADRANT) {
                                if (newSlot == oldSlot) continue
                                val vNew = slotMark(newSlot)
                                val wNew = slotWeight(newSlot)
                                if (wNew > 3 && wNew != wOld) continue
                                val editW = state.weight - wOld + wNew
                                if (editW !in 1..effectiveMaxW) continue
                                val editS = state.sum - oldContribution + vNew * wNew
                                if (!matchesRoundedAvg(editS, editW, step.priObs)) continue

                                val dS = vNew * wNew - oldContribution
                                val dW = wNew - wOld
                                val dS_S = if (inSem) dS else 0
                                val dW_S = if (inSem) dW else 0
                                val dS_M = if (inMonth) dS else 0
                                val dW_M = if (inMonth) dW else 0
                                val aux = evaluateAuxTransition(
                                    parent = state,
                                    step = step,
                                    firstStepEpoch = firstStepEpoch,
                                    startedFromZero = startedFromZero,
                                    hasSemSeries = hasSemSeries,
                                    hasMonthSeries = hasMonthSeries,
                                    aux1Period = aux1Period,
                                    aux1IsSubset = aux1IsSubset,
                                    aux2Period = aux2Period,
                                    aux2IsSubset = aux2IsSubset,
                                    isSemAliasedToYear = isSemAliasedToYear,
                                    newPriS = editS,
                                    newPriW = editW,
                                    dS_S = dS_S,
                                    dW_S = dW_S,
                                    dS_M = dS_M,
                                    dW_M = dW_M,
                                    addS_S = 0,
                                    addW_S = 0,
                                    addS_M = 0,
                                    addW_M = 0,
                                    unwDeltaSumS = if (inSem) (vNew - vOld) else 0,
                                    unwDeltaCntS = 0,
                                    unwDeltaSumM = if (inMonth) (vNew - vOld) else 0,
                                    unwDeltaCntM = 0,
                                    maxW = effectiveMaxW,
                                    excludeExitQ = q,
                                    excludeExitSlot = oldSlot
                                )
                                val baseEditCost = when {
                                    wNew == wOld -> TRAJECTORY_EDIT_VALUE_COST
                                    vNew == vOld -> TRAJECTORY_EDIT_WEIGHT_COST
                                    else -> TRAJECTORY_EDIT_BOTH_COST
                                }
                                val directionAdjust = if (wNew == wOld && vNew > vOld) -0.10 else 0.0
                                val editCost = baseEditCost +
                                    directionAdjust +
                                    markValuePriorCost(vNew) +
                                    roundingBoundaryPenalty(editS, editW, step.priObs) +
                                    aux.auxCostDelta

                                val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                                newCounts[qOff + oldSlot] = (newCounts[qOff + oldSlot].toInt() - 1).toShort()
                                newCounts[qOff + newSlot] = (newCounts[qOff + newSlot].toInt() + 1).toShort()
                                val ev = ReconstructedMarkEvent(
                                    dateIso = step.dateIso,
                                    beforeAvg = parentAvg,
                                    afterAvg = step.priObs,
                                    kind = TrajectoryEventKind.EDITED,
                                    marks = listOf(InferredMarkPart(vNew, wNew)),
                                    previousMark = InferredMarkPart(vOld, wOld),
                                    cumulativeSum = editS,
                                    cumulativeWeight = editW,
                                    confidence = TrajectoryStepConfidence.MEDIUM,
                                    confidenceScore = 0.70,
                                    overallConfirmed = step.overallChanged || aux.auxConfirmed
                                )
                                offer(
                                    CoupledBeamState(
                                        sum = editS,
                                        weight = editW,
                                        semActive = aux.semActive,
                                        semSum = aux.semSum,
                                        semWeight = aux.semWeight,
                                        monthActive = aux.monthActive,
                                        monthSum = aux.monthSum,
                                        monthWeight = aux.monthWeight,
                                        cost = state.cost + editCost,
                                        quadrantCounts = newCounts,
                                        tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                        twoMarkSteps = state.twoMarkSteps,
                                        usedEditOrDelete = true,
                                        usedUnmodeledFallback = state.usedUnmodeledFallback,
                                        resetDates = state.resetDates
                                    )
                                )
                            }
                        }
                    }
                }

                // 3c) Сложные однодневные переходы (Tier-2: запускаются только если нет дешёвого 1-оценочного перехода)
                val bestPositiveParentCost = positiveParents.firstOrNull()?.cost ?: Double.POSITIVE_INFINITY
                val bestNextCostSoFar = nextBeam.values.minOfOrNull { it.cost } ?: Double.POSITIVE_INFINITY
                val needComplexSameDay = positiveParents.isNotEmpty() &&
                    (nextBeam.isEmpty() || bestNextCostSoFar > bestPositiveParentCost + 1.50)

                if (needComplexSameDay) {
                    // 3c-0) ADDED_HIGH_WEIGHT (w ∈ 4..5: МЦКО / итоговая диагностика)
                    val highWeightParents = positiveParents.take(minOf(positiveParents.size, 12))
                    for (state in highWeightParents) {
                        val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                            step.prevPriObs
                        } else {
                            round2(state.sum.toDouble() / state.weight.toDouble())
                        }
                        for (opt in highWeightMarkOptions) {
                            val newW = state.weight + opt.weight
                            if (newW > effectiveMaxW) continue
                            val newS = state.sum + opt.deltaSum
                            if (!matchesRoundedAvg(newS, newW, step.priObs)) continue

                            val aux = evaluateAuxTransition(
                                parent = state,
                                step = step,
                                firstStepEpoch = firstStepEpoch,
                                startedFromZero = startedFromZero,
                                hasSemSeries = hasSemSeries,
                                hasMonthSeries = hasMonthSeries,
                                aux1Period = aux1Period,
                                aux1IsSubset = aux1IsSubset,
                                aux2Period = aux2Period,
                                aux2IsSubset = aux2IsSubset,
                                isSemAliasedToYear = isSemAliasedToYear,
                                newPriS = newS,
                                newPriW = newW,
                                dS_S = opt.deltaSum,
                                dW_S = opt.weight,
                                dS_M = opt.deltaSum,
                                dW_M = opt.weight,
                                addS_S = opt.deltaSum,
                                addW_S = opt.weight,
                                addS_M = opt.deltaSum,
                                addW_M = opt.weight,
                                unwDeltaSumS = opt.mark,
                                unwDeltaCntS = 1,
                                unwDeltaSumM = opt.mark,
                                unwDeltaCntM = 1,
                                maxW = effectiveMaxW
                            )
                            val stepCost = opt.priorCost +
                                roundingBoundaryPenalty(newS, newW, step.priObs) +
                                aux.auxCostDelta
                            val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                            val idx11 = qIdx(Q_11, markWeightSlot(opt.mark, opt.weight))
                            newCounts[idx11] = (newCounts[idx11].toInt() + 1).toShort()
                            val ev = ReconstructedMarkEvent(
                                dateIso = step.dateIso,
                                beforeAvg = parentAvg,
                                afterAvg = step.priObs,
                                kind = TrajectoryEventKind.ADDED,
                                marks = listOf(InferredMarkPart(opt.mark, opt.weight)),
                                previousMark = null,
                                cumulativeSum = newS,
                                cumulativeWeight = newW,
                                confidence = TrajectoryStepConfidence.MEDIUM,
                                confidenceScore = 0.72,
                                overallConfirmed = step.overallChanged || aux.auxConfirmed
                            )
                            offer(
                                CoupledBeamState(
                                    sum = newS,
                                    weight = newW,
                                    semActive = aux.semActive,
                                    semSum = aux.semSum,
                                    semWeight = aux.semWeight,
                                    monthActive = aux.monthActive,
                                    monthSum = aux.monthSum,
                                    monthWeight = aux.monthWeight,
                                    cost = state.cost + stepCost,
                                    quadrantCounts = newCounts,
                                    tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                    twoMarkSteps = state.twoMarkSteps,
                                    usedEditOrDelete = state.usedEditOrDelete,
                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                    resetDates = state.resetDates
                                )
                            )
                        }
                    }

                    // 3c-1) ADDED_3_MARK (3-оценочный пакет за один день)
                    val threeMarkParents = positiveParents.take(minOf(positiveParents.size, 10))
                    for (state in threeMarkParents) {
                        val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                            step.prevPriObs
                        } else {
                            round2(state.sum.toDouble() / state.weight.toDouble())
                        }
                        for (opt in threeMarkOptions) {
                            val newW = state.weight + opt.deltaWeight
                            if (newW > effectiveMaxW) continue
                            val newS = state.sum + opt.deltaSum
                            if (!matchesRoundedAvg(newS, newW, step.priObs)) continue

                            val aux = evaluateAuxTransition(
                                parent = state,
                                step = step,
                                firstStepEpoch = firstStepEpoch,
                                startedFromZero = startedFromZero,
                                hasSemSeries = hasSemSeries,
                                hasMonthSeries = hasMonthSeries,
                                aux1Period = aux1Period,
                                aux1IsSubset = aux1IsSubset,
                                aux2Period = aux2Period,
                                aux2IsSubset = aux2IsSubset,
                                isSemAliasedToYear = isSemAliasedToYear,
                                newPriS = newS,
                                newPriW = newW,
                                dS_S = opt.deltaSum,
                                dW_S = opt.deltaWeight,
                                dS_M = opt.deltaSum,
                                dW_M = opt.deltaWeight,
                                addS_S = opt.deltaSum,
                                addW_S = opt.deltaWeight,
                                addS_M = opt.deltaSum,
                                addW_M = opt.deltaWeight,
                                unwDeltaSumS = opt.m1 + opt.m2 + opt.m3,
                                unwDeltaCntS = 3,
                                unwDeltaSumM = opt.m1 + opt.m2 + opt.m3,
                                unwDeltaCntM = 3,
                                maxW = effectiveMaxW
                            )
                            val stepCost = TRAJECTORY_THREE_MARK_DAY_COST +
                                opt.priorCost +
                                roundingBoundaryPenalty(newS, newW, step.priObs) +
                                aux.auxCostDelta
                            val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                            val i1 = qIdx(Q_11, markWeightSlot(opt.m1, opt.w1))
                            val i2 = qIdx(Q_11, markWeightSlot(opt.m2, opt.w2))
                            val i3 = qIdx(Q_11, markWeightSlot(opt.m3, opt.w3))
                            newCounts[i1] = (newCounts[i1].toInt() + 1).toShort()
                            newCounts[i2] = (newCounts[i2].toInt() + 1).toShort()
                            newCounts[i3] = (newCounts[i3].toInt() + 1).toShort()

                            val ev = ReconstructedMarkEvent(
                                dateIso = step.dateIso,
                                beforeAvg = parentAvg,
                                afterAvg = step.priObs,
                                kind = TrajectoryEventKind.ADDED,
                                marks = listOf(
                                    InferredMarkPart(opt.m1, opt.w1),
                                    InferredMarkPart(opt.m2, opt.w2),
                                    InferredMarkPart(opt.m3, opt.w3)
                                ),
                                previousMark = null,
                                cumulativeSum = newS,
                                cumulativeWeight = newW,
                                confidence = TrajectoryStepConfidence.MEDIUM,
                                confidenceScore = 0.65,
                                overallConfirmed = step.overallChanged || aux.auxConfirmed
                            )
                            offer(
                                CoupledBeamState(
                                    sum = newS,
                                    weight = newW,
                                    semActive = aux.semActive,
                                    semSum = aux.semSum,
                                    semWeight = aux.semWeight,
                                    monthActive = aux.monthActive,
                                    monthSum = aux.monthSum,
                                    monthWeight = aux.monthWeight,
                                    cost = state.cost + stepCost,
                                    quadrantCounts = newCounts,
                                    tail = TrajectoryNode(state.tail, stepKeyBase, ev, step.epochDay),
                                    twoMarkSteps = state.twoMarkSteps + 1,
                                    usedEditOrDelete = state.usedEditOrDelete,
                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                    resetDates = state.resetDates
                                )
                            )
                        }
                    }

                    // 3c-2) EDITED_PLUS_ADDED (правка в Q_q + новая оценка в Q_11 в один день)
                    val compoundParents = positiveParents.take(minOf(positiveParents.size, 8))
                    for (state in compoundParents) {
                        if (totalTrackedMarks(state.quadrantCounts) <= 0) continue
                        val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                            step.prevPriObs
                        } else {
                            round2(state.sum.toDouble() / state.weight.toDouble())
                        }
                        for (q in 0..3) {
                            val qOff = q * SLOTS_PER_QUADRANT
                            val inSem = !aux1IsSubset || qInSem(q)
                            val inMonth = !aux2IsSubset || qInMonth(q)
                            for (oldSlot in 0 until SLOTS_PER_QUADRANT) {
                                if (state.quadrantCounts[qOff + oldSlot] <= 0) continue
                                val vOld = slotMark(oldSlot)
                                val wOld = slotWeight(oldSlot)
                                val oldContrib = vOld * wOld

                                for (newSlot in 0 until SLOTS_PER_QUADRANT) {
                                    if (newSlot == oldSlot) continue
                                    val vNew = slotMark(newSlot)
                                    val wNew = slotWeight(newSlot)
                                    if (wNew > 3 && wNew != wOld) continue
                                    val midW = state.weight - wOld + wNew
                                    if (midW !in 1..effectiveMaxW) continue
                                    val midS = state.sum - oldContrib + vNew * wNew
                                    val editDS = vNew * wNew - oldContrib
                                    val editDW = wNew - wOld

                                    val editDeltaPenalty = when {
                                        wNew == wOld && vNew > vOld -> -0.10
                                        wNew == wOld -> 0.0
                                        vNew == vOld -> 0.30
                                        else -> 0.90
                                    }

                                    for (wAdd in 1..3) {
                                        val finalW = midW + wAdd
                                        if (finalW > effectiveMaxW) continue
                                        val sLow = maxOf(midS + 2 * wAdd, floor((step.priObs - TRAJECTORY_HARD_TOL) * finalW).toInt())
                                        val sHigh = minOf(midS + 5 * wAdd, ceil((step.priObs + TRAJECTORY_HARD_TOL) * finalW).toInt())
                                        if (sLow > sHigh) continue

                                        for (finalS in sLow..sHigh) {
                                            val addS = finalS - midS
                                            if (addS % wAdd != 0) continue
                                            val vAdd = addS / wAdd
                                            if (vAdd !in 2..5) continue
                                            if (!matchesRoundedAvg(finalS, finalW, step.priObs)) continue

                                            val dS_S = (if (inSem) editDS else 0) + addS
                                            val dW_S = (if (inSem) editDW else 0) + wAdd
                                            val dS_M = (if (inMonth) editDS else 0) + addS
                                            val dW_M = (if (inMonth) editDW else 0) + wAdd
                                            val aux = evaluateAuxTransition(
                                                parent = state,
                                                step = step,
                                                firstStepEpoch = firstStepEpoch,
                                                startedFromZero = startedFromZero,
                                                hasSemSeries = hasSemSeries,
                                                hasMonthSeries = hasMonthSeries,
                                                aux1Period = aux1Period,
                                                aux1IsSubset = aux1IsSubset,
                                                aux2Period = aux2Period,
                                                aux2IsSubset = aux2IsSubset,
                                                isSemAliasedToYear = isSemAliasedToYear,
                                                newPriS = finalS,
                                                newPriW = finalW,
                                                dS_S = dS_S,
                                                dW_S = dW_S,
                                                dS_M = dS_M,
                                                dW_M = dW_M,
                                                addS_S = addS,
                                                addW_S = wAdd,
                                                addS_M = addS,
                                                addW_M = wAdd,
                                                unwDeltaSumS = (if (inSem) (vNew - vOld) else 0) + vAdd,
                                                unwDeltaCntS = 1,
                                                unwDeltaSumM = (if (inMonth) (vNew - vOld) else 0) + vAdd,
                                                unwDeltaCntM = 1,
                                                maxW = effectiveMaxW,
                                                excludeExitQ = q,
                                                excludeExitSlot = oldSlot
                                            )
                                            val compoundCost = TRAJECTORY_EDIT_AND_ADD_COST +
                                                editDeltaPenalty +
                                                markValuePriorCost(vNew) +
                                                markValuePriorCost(vAdd) +
                                                markWeightPriorCost(wAdd, isInitialDay = false) +
                                                roundingBoundaryPenalty(finalS, finalW, step.priObs) +
                                                aux.auxCostDelta

                                            val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                                            if (newCounts[qOff + oldSlot] > 0) {
                                                newCounts[qOff + oldSlot] = (newCounts[qOff + oldSlot].toInt() - 1).toShort()
                                                newCounts[qOff + newSlot] = (newCounts[qOff + newSlot].toInt() + 1).toShort()
                                            }
                                            val addIdx = qIdx(Q_11, markWeightSlot(vAdd, wAdd))
                                            newCounts[addIdx] = (newCounts[addIdx].toInt() + 1).toShort()

                                            val midAvg = round2(midS.toDouble() / midW.toDouble())
                                            val confirmed = step.overallChanged || aux.auxConfirmed
                                            val editEv = ReconstructedMarkEvent(
                                                dateIso = step.dateIso,
                                                beforeAvg = parentAvg,
                                                afterAvg = midAvg,
                                                kind = TrajectoryEventKind.EDITED,
                                                marks = listOf(InferredMarkPart(vNew, wNew)),
                                                previousMark = InferredMarkPart(vOld, wOld),
                                                cumulativeSum = midS,
                                                cumulativeWeight = midW,
                                                confidence = TrajectoryStepConfidence.MEDIUM,
                                                confidenceScore = 0.65,
                                                overallConfirmed = confirmed
                                            )
                                            val addEv = ReconstructedMarkEvent(
                                                dateIso = step.dateIso,
                                                beforeAvg = midAvg,
                                                afterAvg = step.priObs,
                                                kind = TrajectoryEventKind.ADDED,
                                                marks = listOf(InferredMarkPart(vAdd, wAdd)),
                                                previousMark = null,
                                                cumulativeSum = finalS,
                                                cumulativeWeight = finalW,
                                                confidence = TrajectoryStepConfidence.MEDIUM,
                                                confidenceScore = 0.65,
                                                overallConfirmed = confirmed
                                            )
                                            val editNode = TrajectoryNode(state.tail, stepKeyBase, editEv, step.epochDay)
                                            val addNode = TrajectoryNode(editNode, stepKeyBase + 1, addEv, step.epochDay)

                                            offer(
                                                CoupledBeamState(
                                                    sum = finalS,
                                                    weight = finalW,
                                                    semActive = aux.semActive,
                                                    semSum = aux.semSum,
                                                    semWeight = aux.semWeight,
                                                    monthActive = aux.monthActive,
                                                    monthSum = aux.monthSum,
                                                    monthWeight = aux.monthWeight,
                                                    cost = state.cost + compoundCost,
                                                    quadrantCounts = newCounts,
                                                    tail = addNode,
                                                    twoMarkSteps = state.twoMarkSteps,
                                                    usedEditOrDelete = true,
                                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                                    resetDates = state.resetDates
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3c-3) DELETED_PLUS_ADDED (удаление из Q_q + добавление новой оценки в Q_11 в один день!)
                    for (state in compoundParents) {
                        if (totalTrackedMarks(state.quadrantCounts) <= 0) continue
                        val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                            step.prevPriObs
                        } else {
                            round2(state.sum.toDouble() / state.weight.toDouble())
                        }
                        for (q in 0..3) {
                            val qOff = q * SLOTS_PER_QUADRANT
                            val inSem = !aux1IsSubset || qInSem(q)
                            val inMonth = !aux2IsSubset || qInMonth(q)
                            for (oldSlot in 0 until SLOTS_PER_QUADRANT) {
                                if (state.quadrantCounts[qOff + oldSlot] <= 0) continue
                                val vOld = slotMark(oldSlot)
                                val wOld = slotWeight(oldSlot)
                                val oldContrib = vOld * wOld
                                val midW = state.weight - wOld
                                val midS = state.sum - oldContrib
                                if (midW < 0) continue

                                for (wAdd in 1..3) {
                                    val finalW = midW + wAdd
                                    if (finalW !in 1..effectiveMaxW) continue
                                    val sLow = maxOf(midS + 2 * wAdd, floor((step.priObs - TRAJECTORY_HARD_TOL) * finalW).toInt())
                                    val sHigh = minOf(midS + 5 * wAdd, ceil((step.priObs + TRAJECTORY_HARD_TOL) * finalW).toInt())
                                    if (sLow > sHigh) continue

                                    for (finalS in sLow..sHigh) {
                                        val addS = finalS - midS
                                        if (addS % wAdd != 0) continue
                                        val vAdd = addS / wAdd
                                        if (vAdd !in 2..5) continue
                                        if (q == Q_11 && vAdd == vOld && wAdd == wOld) continue
                                        if (!matchesRoundedAvg(finalS, finalW, step.priObs)) continue

                                        val dS_S = (if (inSem) -oldContrib else 0) + addS
                                        val dW_S = (if (inSem) -wOld else 0) + wAdd
                                        val dS_M = (if (inMonth) -oldContrib else 0) + addS
                                        val dW_M = (if (inMonth) -wOld else 0) + wAdd
                                        val aux = evaluateAuxTransition(
                                            parent = state,
                                            step = step,
                                            firstStepEpoch = firstStepEpoch,
                                            startedFromZero = startedFromZero,
                                            hasSemSeries = hasSemSeries,
                                            hasMonthSeries = hasMonthSeries,
                                            aux1Period = aux1Period,
                                            aux1IsSubset = aux1IsSubset,
                                            aux2Period = aux2Period,
                                            aux2IsSubset = aux2IsSubset,
                                            isSemAliasedToYear = isSemAliasedToYear,
                                            newPriS = finalS,
                                            newPriW = finalW,
                                            dS_S = dS_S,
                                            dW_S = dW_S,
                                            dS_M = dS_M,
                                            dW_M = dW_M,
                                            addS_S = addS,
                                            addW_S = wAdd,
                                            addS_M = addS,
                                            addW_M = wAdd,
                                            unwDeltaSumS = (if (inSem) -vOld else 0) + vAdd,
                                            unwDeltaCntS = if (inSem) 0 else 1,
                                            unwDeltaSumM = (if (inMonth) -vOld else 0) + vAdd,
                                            unwDeltaCntM = if (inMonth) 0 else 1,
                                            maxW = effectiveMaxW,
                                            excludeExitQ = q,
                                            excludeExitSlot = oldSlot
                                        )
                                        val delAddCost = TRAJECTORY_DELETE_AND_ADD_COST +
                                            markWeightPriorCost(wOld, isInitialDay = false) * 0.25 +
                                            markValuePriorCost(vAdd) +
                                            markWeightPriorCost(wAdd, isInitialDay = false) +
                                            roundingBoundaryPenalty(finalS, finalW, step.priObs) +
                                            aux.auxCostDelta

                                        val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                                        if (newCounts[qOff + oldSlot] > 0) {
                                            newCounts[qOff + oldSlot] = (newCounts[qOff + oldSlot].toInt() - 1).toShort()
                                        }
                                        val addIdx = qIdx(Q_11, markWeightSlot(vAdd, wAdd))
                                        newCounts[addIdx] = (newCounts[addIdx].toInt() + 1).toShort()

                                        val midAvg = if (midW > 0) round2(midS.toDouble() / midW.toDouble()) else 0.0
                                        val confirmed = step.overallChanged || aux.auxConfirmed
                                        val delEv = ReconstructedMarkEvent(
                                            dateIso = step.dateIso,
                                            beforeAvg = parentAvg,
                                            afterAvg = midAvg,
                                            kind = TrajectoryEventKind.DELETED,
                                            marks = emptyList(),
                                            previousMark = InferredMarkPart(vOld, wOld),
                                            cumulativeSum = midS,
                                            cumulativeWeight = midW,
                                            confidence = TrajectoryStepConfidence.MEDIUM,
                                            confidenceScore = 0.65,
                                            overallConfirmed = confirmed
                                        )
                                        val addEv = ReconstructedMarkEvent(
                                            dateIso = step.dateIso,
                                            beforeAvg = midAvg,
                                            afterAvg = step.priObs,
                                            kind = TrajectoryEventKind.ADDED,
                                            marks = listOf(InferredMarkPart(vAdd, wAdd)),
                                            previousMark = null,
                                            cumulativeSum = finalS,
                                            cumulativeWeight = finalW,
                                            confidence = TrajectoryStepConfidence.MEDIUM,
                                            confidenceScore = 0.65,
                                            overallConfirmed = confirmed
                                        )
                                        val delNode = TrajectoryNode(state.tail, stepKeyBase, delEv, step.epochDay)
                                        val addNode = TrajectoryNode(delNode, stepKeyBase + 1, addEv, step.epochDay)

                                        offer(
                                            CoupledBeamState(
                                                sum = finalS,
                                                weight = finalW,
                                                semActive = aux.semActive,
                                                semSum = aux.semSum,
                                                semWeight = aux.semWeight,
                                                monthActive = aux.monthActive,
                                                monthSum = aux.monthSum,
                                                monthWeight = aux.monthWeight,
                                                cost = state.cost + delAddCost,
                                                quadrantCounts = newCounts,
                                                tail = addNode,
                                                twoMarkSteps = state.twoMarkSteps,
                                                usedEditOrDelete = true,
                                                usedUnmodeledFallback = state.usedUnmodeledFallback,
                                                resetDates = state.resetDates
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3c-4) DOUBLE_EDITED (две правки в один день, например пересдача двух истёкших точек)
                    val bestAfterCompound = nextBeam.values.minOfOrNull { it.cost } ?: Double.POSITIVE_INFINITY
                    if (nextBeam.isEmpty() || bestAfterCompound > bestPositiveParentCost + 4.80) {
                        val doubleEditParents = positiveParents.take(minOf(positiveParents.size, 6))
                        for (state in doubleEditParents) {
                            val activePairs = ArrayList<Int>(16) // packed (q << 5) | slot
                            for (q in 0..3) {
                                val qOff = q * SLOTS_PER_QUADRANT
                                for (sl in 0 until SLOTS_PER_QUADRANT) {
                                    if (state.quadrantCounts[qOff + sl] > 0) {
                                        activePairs.add((q shl 5) or sl)
                                    }
                                }
                            }
                            if (activePairs.isEmpty()) continue
                            val parentAvg = if (!prevStepWasPriMissing && step.prevPriObs >= 1.95) {
                                step.prevPriObs
                            } else {
                                round2(state.sum.toDouble() / state.weight.toDouble())
                            }
                            for (idxA in activePairs.indices) {
                                val pA = activePairs[idxA]
                                val q1 = pA ushr 5
                                val old1 = pA and 31
                                val vOld1 = slotMark(old1)
                                val wOld1 = slotWeight(old1)
                                val inSem1 = !aux1IsSubset || qInSem(q1)
                                val inMonth1 = !aux2IsSubset || qInMonth(q1)
                                for (vNew1 in 2..5) {
                                    if (vNew1 == vOld1) continue
                                    val dS1 = (vNew1 - vOld1) * wOld1
                                    val midS = state.sum + dS1
                                    val midW = state.weight
                                    for (idxB in idxA until activePairs.size) {
                                        val pB = activePairs[idxB]
                                        val q2 = pB ushr 5
                                        val old2 = pB and 31
                                        if (idxA == idxB && state.quadrantCounts[qIdx(q1, old1)] < 2) continue
                                        val vOld2 = slotMark(old2)
                                        val wOld2 = slotWeight(old2)
                                        val inSem2 = !aux1IsSubset || qInSem(q2)
                                        val inMonth2 = !aux2IsSubset || qInMonth(q2)
                                        for (vNew2 in 2..5) {
                                            if (vNew2 == vOld2) continue
                                            val dS2 = (vNew2 - vOld2) * wOld2
                                            val finalS = midS + dS2
                                            if (!matchesRoundedAvg(finalS, midW, step.priObs)) continue

                                            val dS_S = (if (inSem1) dS1 else 0) + (if (inSem2) dS2 else 0)
                                            val dS_M = (if (inMonth1) dS1 else 0) + (if (inMonth2) dS2 else 0)
                                            val aux = evaluateAuxTransition(
                                                parent = state,
                                                step = step,
                                                firstStepEpoch = firstStepEpoch,
                                                startedFromZero = startedFromZero,
                                                hasSemSeries = hasSemSeries,
                                                hasMonthSeries = hasMonthSeries,
                                                aux1Period = aux1Period,
                                                aux1IsSubset = aux1IsSubset,
                                                aux2Period = aux2Period,
                                                aux2IsSubset = aux2IsSubset,
                                                isSemAliasedToYear = isSemAliasedToYear,
                                                newPriS = finalS,
                                                newPriW = midW,
                                                dS_S = dS_S,
                                                dW_S = 0,
                                                dS_M = dS_M,
                                                dW_M = 0,
                                                addS_S = 0,
                                                addW_S = 0,
                                                addS_M = 0,
                                                addW_M = 0,
                                                unwDeltaSumS = (if (inSem1) (vNew1 - vOld1) else 0) + (if (inSem2) (vNew2 - vOld2) else 0),
                                                unwDeltaCntS = 0,
                                                unwDeltaSumM = (if (inMonth1) (vNew1 - vOld1) else 0) + (if (inMonth2) (vNew2 - vOld2) else 0),
                                                unwDeltaCntM = 0,
                                                maxW = effectiveMaxW
                                            )
                                            val dblCost = TRAJECTORY_DOUBLE_EDIT_COST +
                                                markValuePriorCost(vNew1) +
                                                markValuePriorCost(vNew2) +
                                                roundingBoundaryPenalty(finalS, midW, step.priObs) +
                                                aux.auxCostDelta
                                            val newCounts = copyCountsIfShared(aux.counts, state.quadrantCounts)
                                            val new1 = markWeightSlot(vNew1, wOld1)
                                            val new2 = markWeightSlot(vNew2, wOld2)
                                            if (newCounts[qIdx(q1, old1)] > 0) {
                                                newCounts[qIdx(q1, old1)] = (newCounts[qIdx(q1, old1)].toInt() - 1).toShort()
                                                newCounts[qIdx(q1, new1)] = (newCounts[qIdx(q1, new1)].toInt() + 1).toShort()
                                            }
                                            if (newCounts[qIdx(q2, old2)] > 0) {
                                                newCounts[qIdx(q2, old2)] = (newCounts[qIdx(q2, old2)].toInt() - 1).toShort()
                                                newCounts[qIdx(q2, new2)] = (newCounts[qIdx(q2, new2)].toInt() + 1).toShort()
                                            }
                                            val midAvg = round2(midS.toDouble() / midW.toDouble())
                                            val confirmed = step.overallChanged || aux.auxConfirmed
                                            val ev1 = ReconstructedMarkEvent(
                                                dateIso = step.dateIso,
                                                beforeAvg = parentAvg,
                                                afterAvg = midAvg,
                                                kind = TrajectoryEventKind.EDITED,
                                                marks = listOf(InferredMarkPart(vNew1, wOld1)),
                                                previousMark = InferredMarkPart(vOld1, wOld1),
                                                cumulativeSum = midS,
                                                cumulativeWeight = midW,
                                                confidence = TrajectoryStepConfidence.MEDIUM,
                                                confidenceScore = 0.62,
                                                overallConfirmed = confirmed
                                            )
                                            val ev2 = ReconstructedMarkEvent(
                                                dateIso = step.dateIso,
                                                beforeAvg = midAvg,
                                                afterAvg = step.priObs,
                                                kind = TrajectoryEventKind.EDITED,
                                                marks = listOf(InferredMarkPart(vNew2, wOld2)),
                                                previousMark = InferredMarkPart(vOld2, wOld2),
                                                cumulativeSum = finalS,
                                                cumulativeWeight = midW,
                                                confidence = TrajectoryStepConfidence.MEDIUM,
                                                confidenceScore = 0.62,
                                                overallConfirmed = confirmed
                                            )
                                            val n1 = TrajectoryNode(state.tail, stepKeyBase, ev1, step.epochDay)
                                            val n2 = TrajectoryNode(n1, stepKeyBase + 1, ev2, step.epochDay)
                                            offer(
                                                CoupledBeamState(
                                                    sum = finalS,
                                                    weight = midW,
                                                    semActive = aux.semActive,
                                                    semSum = aux.semSum,
                                                    semWeight = aux.semWeight,
                                                    monthActive = aux.monthActive,
                                                    monthSum = aux.monthSum,
                                                    monthWeight = aux.monthWeight,
                                                    cost = state.cost + dblCost,
                                                    quadrantCounts = newCounts,
                                                    tail = n2,
                                                    twoMarkSteps = state.twoMarkSteps,
                                                    usedEditOrDelete = true,
                                                    usedUnmodeledFallback = state.usedUnmodeledFallback,
                                                    resetDates = state.resetDates
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4) PRIMARY_PERIOD_RESET (сброс основного периода на границе или при чистом скачке)
                val isBoundary = step.prevPriDate.isNotBlank() && isPeriodBoundary(step.prevPriDate, step.dateIso, period)
                val isCleanResetTarget = isExactIntegerMark(step.priObs) &&
                    abs(step.priObs - effectivePrevAvg) >= 0.20
                val allowResetBranch = positiveParents.isNotEmpty() && (
                    (period != RatingDeltaPeriod.YEAR && (isBoundary || (nextBeam.isEmpty() && isCleanResetTarget))) ||
                        (nextBeam.isEmpty() && isBoundary && isCleanResetTarget)
                    )
                if (allowResetBranch) {
                    val bestParent = positiveParents.first()
                    val resetBaseCost = bestParent.cost +
                        if (isBoundary) TRAJECTORY_BOUNDARY_RESET_COST else TRAJECTORY_NON_BOUNDARY_RESET_COST
                    val resetMap = HashMap<Long, CoupledBeamState>(16)
                    initCoupledBeamFromZero(
                        beam = resetMap,
                        step = step,
                        stepKey = stepKeyBase,
                        maxW = effectiveMaxW,
                        overallConfirmed = step.overallChanged,
                        baseCost = resetBaseCost,
                        prevTail = bestParent.tail,
                        resetDates = bestParent.resetDates + step.dateIso,
                        eventKind = TrajectoryEventKind.PERIOD_RESET,
                        beforeAvg = effectivePrevAvg,
                        hasSemSeries = hasSemSeries,
                        hasMonthSeries = hasMonthSeries,
                        aux1Period = aux1Period,
                        aux1IsSubset = aux1IsSubset,
                        aux2Period = aux2Period,
                        aux2IsSubset = aux2IsSubset,
                        isSemAliasedToYear = isSemAliasedToYear,
                        parentForAuxReset = bestParent,
                        firstStepEpoch = firstStepEpoch
                    )
                    for (rs in resetMap.values) offer(rs)
                }

                // 5) PRESERVING_REANCHOR_FALLBACK (крайний fallback с сохранением мультимножества при слиянии предмета)
                if (nextBeam.isEmpty() && sortedParents.isNotEmpty()) {
                    val bestParent = sortedParents.first()
                    val anchorW = bestParent.weight.coerceAtLeast(1)
                    val reanchorRange = 1..minOf(effectiveMaxW, maxOf(30, anchorW + 16))
                    val latticePairs = findRationalLatticePairs(step.priObs, reanchorRange)
                        .sortedBy { abs(it.first - anchorW) }
                        .take(effectiveBeamWidth)
                    for ((n, s) in latticePairs) {
                        val preservedCounts = if (n > bestParent.weight) {
                            val dW = n - bestParent.weight
                            val dS = s - bestParent.sum
                            if (dS in (2 * dW)..(5 * dW)) {
                                val nextC = bestParent.quadrantCounts.copyOf()
                                val diffComp = estimateTypicalComposition(dW, dS)
                                if (diffComp != null) {
                                    nextC[qIdx(Q_11, markWeightSlot(5, 1))] = (nextC[qIdx(Q_11, markWeightSlot(5, 1))].toInt() + diffComp.count5).toShort()
                                    nextC[qIdx(Q_11, markWeightSlot(4, 1))] = (nextC[qIdx(Q_11, markWeightSlot(4, 1))].toInt() + diffComp.count4).toShort()
                                    nextC[qIdx(Q_11, markWeightSlot(3, 1))] = (nextC[qIdx(Q_11, markWeightSlot(3, 1))].toInt() + diffComp.count3).toShort()
                                    nextC[qIdx(Q_11, markWeightSlot(2, 1))] = (nextC[qIdx(Q_11, markWeightSlot(2, 1))].toInt() + diffComp.count2).toShort()
                                }
                                nextC
                            } else {
                                seedMidYearQuadrantCounts(n, s, n, n)
                            }
                        } else {
                            seedMidYearQuadrantCounts(n, s, n, n)
                        }

                        val reSemW = if (hasSemSeries && step.semObs >= 1.95) {
                            findBestLatticeAnchorForAux(step.semObs, bestParent.semWeight.coerceAtLeast(1), minOf(45, n))
                        } else null
                        val reMonthW = if (hasMonthSeries && step.monthObs >= 1.95) {
                            findBestLatticeAnchorForAux(step.monthObs, bestParent.monthWeight.coerceAtLeast(1), minOf(45, n))
                        } else null

                        val ev = ReconstructedMarkEvent(
                            dateIso = step.dateIso,
                            beforeAvg = effectivePrevAvg,
                            afterAvg = step.priObs,
                            kind = TrajectoryEventKind.EDITED,
                            marks = emptyList(),
                            previousMark = null,
                            cumulativeSum = s,
                            cumulativeWeight = n,
                            confidence = TrajectoryStepConfidence.LOW,
                            confidenceScore = 0.35,
                            overallConfirmed = step.overallChanged
                        )
                        offer(
                            CoupledBeamState(
                                sum = s,
                                weight = n,
                                semActive = bestParent.semActive || reSemW != null,
                                semSum = reSemW?.second ?: bestParent.semSum,
                                semWeight = reSemW?.first ?: bestParent.semWeight,
                                monthActive = bestParent.monthActive || reMonthW != null,
                                monthSum = reMonthW?.second ?: bestParent.monthSum,
                                monthWeight = reMonthW?.first ?: bestParent.monthWeight,
                                cost = bestParent.cost + TRAJECTORY_UNMODELED_FALLBACK_COST + abs(n - anchorW) * 0.05,
                                quadrantCounts = preservedCounts,
                                tail = TrajectoryNode(bestParent.tail, stepKeyBase, ev, step.epochDay),
                                twoMarkSteps = bestParent.twoMarkSteps,
                                usedEditOrDelete = true,
                                usedUnmodeledFallback = true,
                                resetDates = bestParent.resetDates
                            )
                        )
                    }
                }
            }

            if (nextBeam.isEmpty()) {
                return invalidTrajectoryResult(latestAvg = latestPriAvg, snapshotsUsed = positiveSnapshotsCount)
            }
            beam = pruneCoupledBeam(nextBeam, effectiveBeamWidth)
        }

        val finalStates = beam.values.sortedWith(
            compareBy<CoupledBeamState> { it.cost }.thenBy { it.weight }.thenBy { it.sum }
        )
        if (finalStates.isEmpty()) {
            return invalidTrajectoryResult(latestAvg = latestPriAvg, snapshotsUsed = positiveSnapshotsCount)
        }

        val bestState = finalStates.first()
        val minCost = bestState.cost
        val rawWeights = finalStates.map { exp(-(it.cost - minCost).coerceAtMost(40.0)) }
        val normZ = rawWeights.sum().coerceAtLeast(1e-12)
        val stateProbs = rawWeights.map { it / normZ }

        // Собираем карты событий (stepIndex -> ReconstructedMarkEvent) для значимых состояний пучка
        val stateEventMaps = finalStates.mapIndexed { idx, st ->
            if (idx == 0 || stateProbs[idx] >= 1e-4) collectTrajectoryEventMap(st.tail) else emptyMap()
        }

        val rawBestNodes = collectTrajectoryNodes(bestState.tail)
        val scoredEvents = rawBestNodes.map { node ->
            val ev = node.event
            if (ev.kind == TrajectoryEventKind.EDITED && ev.previousMark == null && ev.marks.isEmpty()) {
                ev.copy(confidence = TrajectoryStepConfidence.LOW, confidenceScore = 0.35)
            } else {
                var exactMatchProb = 0.0
                var sameValueProb = 0.0
                var topCompetitiveUnanimousExact = true
                var topCompetitiveUnanimousValues = true
                val targetValues = ev.marks.map { it.mark }.sorted()

                for (idx in finalStates.indices) {
                    val prob = stateProbs[idx]
                    if (idx > 0 && prob < 1e-4) continue
                    val other = stateEventMaps[idx][node.stepIndex]
                    val exactSame = other != null &&
                        other.kind == ev.kind &&
                        other.marks == ev.marks &&
                        other.previousMark == ev.previousMark
                    val valueSame = other != null &&
                        other.kind == ev.kind &&
                        other.marks.map { it.mark }.sorted() == targetValues &&
                        other.previousMark?.mark == ev.previousMark?.mark

                    if (exactSame) exactMatchProb += prob
                    if (valueSame) sameValueProb += prob

                    if (finalStates[idx].cost - minCost <= 1.5) {
                        if (!exactSame) topCompetitiveUnanimousExact = false
                        if (!valueSame) topCompetitiveUnanimousValues = false
                    }
                }

                val (stepConf, stepScore) = when {
                    exactMatchProb >= 0.90 || (topCompetitiveUnanimousExact && exactMatchProb >= 0.85) ->
                        TrajectoryStepConfidence.HIGH to maxOf(0.95, exactMatchProb).coerceIn(0.95, 1.0)
                    sameValueProb >= 0.95 && topCompetitiveUnanimousValues && rawBestNodes.size >= 2 ->
                        TrajectoryStepConfidence.HIGH to (0.95 + 0.03 * exactMatchProb).coerceIn(0.95, 0.98)
                    sameValueProb >= 0.70 || exactMatchProb >= 0.65 ->
                        TrajectoryStepConfidence.MEDIUM to (0.5 * exactMatchProb + 0.5 * sameValueProb).coerceIn(0.65, 0.94)
                    else ->
                        TrajectoryStepConfidence.LOW to (0.5 * exactMatchProb + 0.5 * sameValueProb).coerceIn(0.25, 0.64)
                }
                ev.copy(confidence = stepConf, confidenceScore = round2(stepScore))
            }
        }

        val activeMarks = buildActiveDiaryMarks(scoredEvents)
        val exactComp = if (bestState.weight <= 0) {
            null
        } else if ((startedFromZero || bestState.resetDates.isNotEmpty()) && !bestState.usedUnmodeledFallback) {
            val c5 = activeMarks.filter { it.mark == 5 }.sumOf { it.weight }
            val c4 = activeMarks.filter { it.mark == 4 }.sumOf { it.weight }
            val c3 = activeMarks.filter { it.mark == 3 }.sumOf { it.weight }
            val c2 = activeMarks.filter { it.mark == 2 }.sumOf { it.weight }
            if (c5 + c4 + c3 + c2 == bestState.weight &&
                5 * c5 + 4 * c4 + 3 * c3 + 2 * c2 == bestState.sum
            ) {
                SubjectMarkComposition(
                    count5 = c5,
                    count4 = c4,
                    count3 = c3,
                    count2 = c2,
                    totalWeight = bestState.weight,
                    weightedSum = bestState.sum
                )
            } else {
                estimateTypicalComposition(bestState.weight, bestState.sum)
            }
        } else {
            estimateTypicalComposition(bestState.weight, bestState.sum)
        }

        // Агрегация постериорной вероятности по одинаковым первичным (sum, weight) (Step D)
        var terminalProb = 0.0
        for (idx in finalStates.indices) {
            val st = finalStates[idx]
            if (st.sum == bestState.sum && st.weight == bestState.weight) {
                terminalProb += stateProbs[idx]
            }
        }
        terminalProb = terminalProb.coerceIn(0.0, 1.0)

        val avgEventScore = if (scoredEvents.isEmpty()) {
            terminalProb
        } else {
            scoredEvents.map { it.confidenceScore }.average()
        }
        val allFeasibleN = finalStates.map { it.weight }.distinct().sorted()
        val competitiveN = finalStates
            .filterIndexed { idx, st -> idx == 0 || st.cost - minCost <= 1.75 }
            .map { it.weight }
            .distinct()
            .sorted()
        val hasUniqueTerminal = competitiveN.size == 1 || terminalProb >= 0.88

        val overallScore = when {
            bestState.usedUnmodeledFallback -> minOf(0.55, terminalProb * 0.65)
            scoredEvents.size <= 1 -> terminalProb.coerceIn(0.50, 0.85)
            else -> (0.60 * terminalProb + 0.40 * avgEventScore).coerceIn(0.0, 1.0)
        }
        val confidenceLabel = when {
            bestState.usedUnmodeledFallback -> CONFIDENCE_MEDIUM
            scoredEvents.size >= 2 && (hasUniqueTerminal || overallScore >= 0.92) -> CONFIDENCE_EXACT
            overallScore >= 0.75 -> CONFIDENCE_HIGH
            else -> CONFIDENCE_MEDIUM
        }

        return CumulativeTrajectoryResult(
            isValid = true,
            startedFromZero = startedFromZero,
            totalSum = bestState.sum,
            totalWeight = bestState.weight,
            latestAvg = latestPriAvg,
            events = scoredEvents,
            activeMarks = activeMarks,
            exactComposition = exactComp,
            overallConfidenceScore = round2(overallScore),
            confidence = confidenceLabel,
            survivingBeamSize = finalStates.size,
            feasibleNList = competitiveN,
            allFeasibleN = allFeasibleN,
            hasExactUniqueTerminalState = hasUniqueTerminal,
            periodResetDates = bestState.resetDates,
            usedEditOrDelete = bestState.usedEditOrDelete,
            usedUnmodeledFallback = bestState.usedUnmodeledFallback,
            twoMarkSteps = bestState.twoMarkSteps,
            snapshotsUsed = positiveSnapshotsCount
        )
    }

    private data class QuadAuxSpec(
        val aux1Period: RatingDeltaPeriod,
        val aux1IsSubset: Boolean,
        val aux2Period: RatingDeltaPeriod,
        val aux2IsSubset: Boolean
    )

    /**
     * Удобная перегрузка [solveCumulativeTrajectory] с типизированной картой вспомогательных периодов
     * (`Map<RatingDeltaPeriod, List<DatedRatingPoint>>`).
     */
    fun solveCumulativeTrajectory(
        datedHistory: List<DatedRatingPoint>,
        auxiliaryPeriodHistories: Map<RatingDeltaPeriod, List<DatedRatingPoint>>,
        overallDatedHistory: List<DatedRatingPoint> = emptyList(),
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        assumeStartsFromZero: Boolean? = null,
        beamWidth: Int = 64,
        maxTotalWeight: Int = 200,
        overallPeriodHistoriesByPeriod: Map<RatingDeltaPeriod, List<DatedRatingPoint>> = emptyMap()
    ): CumulativeTrajectoryResult = solveCumulativeTrajectory(
        datedHistory = datedHistory,
        overallDatedHistory = overallDatedHistory,
        auxiliaryPeriodHistories = emptyList(),
        period = period,
        assumeStartsFromZero = assumeStartsFromZero,
        beamWidth = beamWidth,
        maxTotalWeight = maxTotalWeight,
        auxiliaryPeriodHistoriesByPeriod = auxiliaryPeriodHistories,
        overallPeriodHistoriesByPeriod = overallPeriodHistoriesByPeriod
    )

    /**
     * Комбинирует связанный кумулятивный солвер траектории (от 1 сентября / совместного `YEAR+SEMESTER+MONTH`)
     * с классической решёткой `deAnonymizeSubjectMarks` для неполных/серединогодовых рядов.
     */
    fun deAnonymizeSubjectMarksFromDatedHistory(
        datedHistory: List<DatedRatingPoint>,
        overallDatedHistory: List<DatedRatingPoint> = emptyList(),
        auxiliaryPeriodHistories: List<List<DatedRatingPoint>> = emptyList(),
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        userSubjectWeightSum: Int = 0,
        exactMarksCountRange: IntRange = 1..200,
        assumeStartsFromZero: Boolean? = null,
        auxiliaryPeriodHistoriesByPeriod: Map<RatingDeltaPeriod, List<DatedRatingPoint>> = emptyMap(),
        overallPeriodHistoriesByPeriod: Map<RatingDeltaPeriod, List<DatedRatingPoint>> = emptyMap(),
        orphanOverallDates: Set<String> = emptySet(),
        cohortSignalsByDate: Map<String, CohortDaySignal> = emptyMap(),
        otherSubjectChangedDates: Set<String> = emptySet()
    ): SubjectMarksDeanonResult {
        val cleaned = sanitizeDatedSeries(datedHistory)
        val positiveAvgs = cleaned
            .filter { it.averageMark >= 1.95 && it.averageMark <= 5.05 }
            .map { round2(it.averageMark) }
        if (positiveAvgs.isEmpty()) {
            return invalidDeanonResult()
        }

        val trajectory = solveCumulativeTrajectory(
            datedHistory = cleaned,
            overallDatedHistory = overallDatedHistory,
            auxiliaryPeriodHistories = auxiliaryPeriodHistories,
            period = period,
            assumeStartsFromZero = assumeStartsFromZero,
            maxTotalWeight = exactMarksCountRange.last.coerceAtLeast(60),
            auxiliaryPeriodHistoriesByPeriod = auxiliaryPeriodHistoriesByPeriod,
            overallPeriodHistoriesByPeriod = overallPeriodHistoriesByPeriod,
            orphanOverallDates = orphanOverallDates,
            cohortSignalsByDate = cohortSignalsByDate,
            anchorWeightHint = userSubjectWeightSum,
            otherSubjectChangedDates = otherSubjectChangedDates
        )

        val hasCoupledAux = auxiliaryPeriodHistories.any { it.isNotEmpty() } ||
            auxiliaryPeriodHistoriesByPeriod.values.any { it.isNotEmpty() }
        val shouldUseTrajectory = trajectory.isValid &&
            !trajectory.usedUnmodeledFallback && (
                trajectory.startedFromZero ||
                    trajectory.periodResetDates.isNotEmpty() ||
                    (hasCoupledAux && (trajectory.hasExactUniqueTerminalState || trajectory.feasibleNList.size <= 3))
                )

        if (shouldUseTrajectory) {
            val bounds = computeMarkBounds(trajectory.totalWeight, trajectory.totalSum)
            val comp = trajectory.exactComposition
                ?: estimateTypicalComposition(trajectory.totalWeight, trajectory.totalSum)
            return SubjectMarksDeanonResult(
                isValid = true,
                latestAvg = trajectory.latestAvg,
                estimatedWeightSum = trajectory.totalWeight,
                estimatedWeightedSum = trajectory.totalSum,
                feasibleNList = trajectory.feasibleNList,
                allLatticeFeasibleN = trajectory.allFeasibleN,
                feasibleNFormatted = formatFeasibleNList(trajectory.feasibleNList, trajectory.totalWeight),
                confidence = trajectory.confidence,
                typicalComposition = comp?.formatted ?: "—",
                composition = comp,
                minFives = bounds.minFives,
                maxFives = bounds.maxFives,
                minTwos = bounds.minTwos,
                maxTwos = bounds.maxTwos,
                bounds = bounds,
                inferredTransitionSteps = trajectory.events.map { it.formattedStep },
                snapshotsUsed = trajectory.snapshotsUsed,
                trajectoryResult = trajectory,
                isExactTrajectory = true
            )
        }

        val fallbackRange = if (userSubjectWeightSum > 50) {
            exactMarksCountRange.first.coerceAtLeast(1)..(userSubjectWeightSum + 20).coerceAtMost(140)
        } else {
            exactMarksCountRange.first.coerceAtLeast(1)..exactMarksCountRange.last.coerceAtMost(60)
        }
        val latticeResult = deAnonymizeSubjectMarks(
            historyAvgs = positiveAvgs,
            userSubjectWeightSum = userSubjectWeightSum,
            exactMarksCountRange = fallbackRange
        )
        return latticeResult.copy(
            trajectoryResult = trajectory.takeIf { it.isValid },
            isExactTrajectory = false
        )
    }

    /**
     * Удобная перегрузка [deAnonymizeSubjectMarksFromDatedHistory] с типизированной картой вспомогательных периодов.
     */
    fun deAnonymizeSubjectMarksFromDatedHistory(
        datedHistory: List<DatedRatingPoint>,
        auxiliaryPeriodHistories: Map<RatingDeltaPeriod, List<DatedRatingPoint>>,
        overallDatedHistory: List<DatedRatingPoint> = emptyList(),
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        userSubjectWeightSum: Int = 0,
        exactMarksCountRange: IntRange = 1..200,
        assumeStartsFromZero: Boolean? = null,
        overallPeriodHistoriesByPeriod: Map<RatingDeltaPeriod, List<DatedRatingPoint>> = emptyMap()
    ): SubjectMarksDeanonResult = deAnonymizeSubjectMarksFromDatedHistory(
        datedHistory = datedHistory,
        overallDatedHistory = overallDatedHistory,
        auxiliaryPeriodHistories = emptyList(),
        period = period,
        userSubjectWeightSum = userSubjectWeightSum,
        exactMarksCountRange = exactMarksCountRange,
        assumeStartsFromZero = assumeStartsFromZero,
        auxiliaryPeriodHistoriesByPeriod = auxiliaryPeriodHistories,
        overallPeriodHistoriesByPeriod = overallPeriodHistoriesByPeriod
    )

    /**
     * Агрегатор для экрана «Чужой дневник»: собирает восстановленные оценки, события и доверие
     * по каждому сохранённому предмету одноклассника из локального хранилища снимков.
     */
    fun buildClassmateDiary(
        context: Context?,
        personId: String,
        subjectNamesById: Map<Long, String> = emptyMap(),
        overallHistory: List<DatedRatingPoint> = emptyList(),
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        profileId: Long = 0L,
        displayName: String = ""
    ): List<ClassmateSubjectDiaryEntry> {
        val allSnapshots = synchronized(lock) { loadAllLocked(context) }
        return buildClassmateDiaryFromSnapshots(
            snapshots = allSnapshots,
            personId = personId,
            subjectNamesById = subjectNamesById,
            overallHistory = overallHistory,
            period = period,
            profileId = profileId,
            displayName = displayName
        )
    }

    /**
     * Чистая JVM-перегрузка [buildClassmateDiary], принимающая список снимков напрямую (для юнит-тестов).
     */
    fun buildClassmateDiaryFromSnapshots(
        snapshots: List<ClassmateRatingSnapshot>,
        personId: String,
        subjectNamesById: Map<Long, String> = emptyMap(),
        overallHistory: List<DatedRatingPoint> = emptyList(),
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        profileId: Long = 0L,
        displayName: String = ""
    ): List<ClassmateSubjectDiaryEntry> {
        val sKey = studentKey(personId, profileId, displayName)
        val periodSnapshots = snapshots.filter { it.period == period }
        val overallSnaps = periodSnapshots.filter { it.subjectKey == SUBJECT_KEY_ALL }.sortedBy { it.dateIso }
        val resolvedOverallHistory = if (overallHistory.isNotEmpty()) {
            overallHistory
        } else {
            overallSnaps.mapNotNull { snap ->
                val entry = findMatchingEntry(snap.entries, sKey, profileId, displayName) ?: return@mapNotNull null
                if (!entry.averageMark.isFinite() || entry.averageMark <= 0.0) return@mapNotNull null
                DatedRatingPoint(
                    dateIso = snap.dateIso,
                    averageMark = round2(entry.averageMark),
                    rankPlace = entry.rankPlace.coerceAtLeast(0)
                )
            }
        }
        val overallByPeriod = LinkedHashMap<RatingDeltaPeriod, List<DatedRatingPoint>>()
        for (p in RatingDeltaPeriod.entries) {
            val pts = snapshots
                .filter { it.period == p && it.subjectKey == SUBJECT_KEY_ALL }
                .sortedBy { it.dateIso }
                .mapNotNull { snap ->
                    val entry = findMatchingEntry(snap.entries, sKey, profileId, displayName) ?: return@mapNotNull null
                    if (!entry.averageMark.isFinite() || entry.averageMark <= 0.0) return@mapNotNull null
                    DatedRatingPoint(
                        dateIso = snap.dateIso,
                        averageMark = round2(entry.averageMark),
                        rankPlace = entry.rankPlace.coerceAtLeast(0)
                    )
                }
            if (pts.isNotEmpty()) {
                overallByPeriod[p] = pts
            }
        }
        val earliestOverallDate = overallSnaps.firstOrNull()?.dateIso

        val bySubjectForPeriod = periodSnapshots
            .filter { it.subjectKey != SUBJECT_KEY_ALL }
            .groupBy { it.subjectKey }

        val auxBySubjectKey = snapshots
            .filter { it.period != period && it.subjectKey != SUBJECT_KEY_ALL }
            .groupBy { it.subjectKey }

        val subjectHistoriesById = LinkedHashMap<Long, List<DatedRatingPoint>>()
        val auxHistoriesByPeriodById = LinkedHashMap<Long, Map<RatingDeltaPeriod, List<DatedRatingPoint>>>()
        val cohortSignalsBySubjectId = LinkedHashMap<Long, Map<String, CohortDaySignal>>()

        for ((subjKey, snaps) in bySubjectForPeriod) {
            val subjectId = subjectIdFromKey(subjKey)?.takeIf { it > 0L } ?: continue
            val ordered = snaps.sortedBy { it.dateIso }
            val fullSeries = extractStudentDatedSeriesWithGaps(
                orderedSubjectSnaps = ordered,
                earliestOverallDate = earliestOverallDate,
                studentKey = sKey,
                profileId = profileId,
                displayName = displayName
            )
            if (fullSeries.none { it.averageMark >= 1.95 }) continue
            subjectHistoriesById[subjectId] = fullSeries

            val cohortMap = computeCohortSignalsByDate(ordered)
            if (cohortMap.isNotEmpty()) {
                cohortSignalsBySubjectId[subjectId] = cohortMap
            }

            val auxSnaps = auxBySubjectKey[subjKey].orEmpty()
            if (auxSnaps.isNotEmpty()) {
                val perMap = LinkedHashMap<RatingDeltaPeriod, List<DatedRatingPoint>>()
                for ((otherPeriod, perSnaps) in auxSnaps.groupBy { it.period }) {
                    val orderedAux = perSnaps.sortedBy { it.dateIso }
                    val pts = extractStudentDatedSeriesWithGaps(
                        orderedSubjectSnaps = orderedAux,
                        earliestOverallDate = null,
                        studentKey = sKey,
                        profileId = profileId,
                        displayName = displayName
                    )
                    if (pts.isNotEmpty()) {
                        perMap[otherPeriod] = pts
                    }
                }
                if (perMap.isNotEmpty()) {
                    auxHistoriesByPeriodById[subjectId] = perMap
                }
            }
        }

        return buildClassmateDiaryFromSeries(
            subjectHistoriesById = subjectHistoriesById,
            subjectNamesById = subjectNamesById,
            overallHistory = resolvedOverallHistory,
            auxiliaryPeriodHistoriesBySubjectId = emptyMap(),
            period = period,
            auxiliaryPeriodHistoriesByPeriodBySubjectId = auxHistoriesByPeriodById,
            overallPeriodHistoriesByPeriod = overallByPeriod,
            cohortSignalsBySubjectId = cohortSignalsBySubjectId
        )
    }

    /**
     * Гарантирует человекочитаемое название предмета: никогда не пропускает сырые
     * технические идентификаторы вроде «SUBJ_37175860», «37175860» или «Предмет #37175860».
     */
    fun sanitizeSubjectDisplayName(
        rawName: String?,
        fallback: String = "Профильный предмет"
    ): String {
        val trimmed = rawName?.trim().orEmpty()
        if (trimmed.isBlank()) return fallback
        if (trimmed.startsWith("SUBJ_", ignoreCase = true)) return fallback
        if (trimmed.startsWith("Предмет #", ignoreCase = true)) return fallback
        if (trimmed.all { it.isDigit() }) return fallback
        return trimmed
    }

    /**
     * Чистая JVM-перегрузка [buildClassmateDiary], принимающая готовые ряды `subjectId -> List<DatedRatingPoint>`.
     */
    fun buildClassmateDiaryFromSeries(
        subjectHistoriesById: Map<Long, List<DatedRatingPoint>>,
        subjectNamesById: Map<Long, String> = emptyMap(),
        overallHistory: List<DatedRatingPoint> = emptyList(),
        auxiliaryPeriodHistoriesBySubjectId: Map<Long, List<List<DatedRatingPoint>>> = emptyMap(),
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        auxiliaryPeriodHistoriesByPeriodBySubjectId: Map<Long, Map<RatingDeltaPeriod, List<DatedRatingPoint>>> = emptyMap(),
        overallPeriodHistoriesByPeriod: Map<RatingDeltaPeriod, List<DatedRatingPoint>> = emptyMap(),
        cohortSignalsBySubjectId: Map<Long, Map<String, CohortDaySignal>> = emptyMap()
    ): List<ClassmateSubjectDiaryEntry> {
        // Предскан дат видимых дельт по всем предметам для атрибуции orphan OVERALL дельт (Раздел 7.1)
        val visibleDeltaDatesBySubject = HashMap<Long, Set<String>>(subjectHistoriesById.size * 2)
        val allVisibleSubjectDeltaDates = HashSet<String>()
        for ((subjectId, rawSeries) in subjectHistoriesById) {
            val sDates = LinkedHashSet<String>()
            sDates.addAll(extractChangedDates(rawSeries))
            auxiliaryPeriodHistoriesByPeriodBySubjectId[subjectId]?.values?.forEach { aux ->
                sDates.addAll(extractChangedDates(aux))
            }
            auxiliaryPeriodHistoriesBySubjectId[subjectId]?.forEach { aux ->
                sDates.addAll(extractChangedDates(aux))
            }
            visibleDeltaDatesBySubject[subjectId] = sDates
            allVisibleSubjectDeltaDates.addAll(sDates)
        }
        val allOverallChangedDates = LinkedHashSet<String>()
        allOverallChangedDates.addAll(extractChangedDates(overallHistory))
        overallPeriodHistoriesByPeriod.values.forEach { ov ->
            allOverallChangedDates.addAll(extractChangedDates(ov))
        }
        val orphanOverallDates = if (subjectHistoriesById.size >= 2) {
            allOverallChangedDates - allVisibleSubjectDeltaDates
        } else {
            emptySet()
        }

        val result = mutableListOf<ClassmateSubjectDiaryEntry>()
        for ((subjectId, rawSeries) in subjectHistoriesById) {
            val cleaned = sanitizeDatedSeries(rawSeries)
            val positivePoints = cleaned.filter { it.averageMark >= 1.95 && it.averageMark <= 5.05 }
            if (positivePoints.isEmpty()) continue

            val otherSubjectDates = if (subjectHistoriesById.size >= 2) {
                val ownDates = visibleDeltaDatesBySubject[subjectId].orEmpty()
                val others = HashSet<String>()
                for ((otherId, dSet) in visibleDeltaDatesBySubject) {
                    if (otherId != subjectId) others.addAll(dSet)
                }
                others - ownDates
            } else {
                emptySet()
            }

            val deanon = deAnonymizeSubjectMarksFromDatedHistory(
                datedHistory = cleaned,
                overallDatedHistory = overallHistory,
                auxiliaryPeriodHistories = auxiliaryPeriodHistoriesBySubjectId[subjectId].orEmpty(),
                period = period,
                auxiliaryPeriodHistoriesByPeriod = auxiliaryPeriodHistoriesByPeriodBySubjectId[subjectId].orEmpty(),
                overallPeriodHistoriesByPeriod = overallPeriodHistoriesByPeriod,
                orphanOverallDates = orphanOverallDates,
                cohortSignalsByDate = cohortSignalsBySubjectId[subjectId].orEmpty(),
                otherSubjectChangedDates = otherSubjectDates
            )
            if (!deanon.isValid) continue

            val latestCleaned = cleaned.last()
            val traj = deanon.trajectoryResult
            val subjName = sanitizeSubjectDisplayName(subjectNamesById[subjectId], fallback = "Профильный предмет")

            result.add(
                ClassmateSubjectDiaryEntry(
                    subjectId = subjectId,
                    subjectName = subjName,
                    currentAvg = traj?.latestAvg ?: positivePoints.last().averageMark,
                    currentRank = latestCleaned.rankPlace.takeIf { it > 0 },
                    marks = traj?.activeMarks.orEmpty(),
                    events = traj?.events.orEmpty(),
                    estimatedTotalWeight = deanon.estimatedWeightSum.takeIf { it > 0 },
                    estimatedTotalSum = deanon.estimatedWeightedSum.takeIf { it > 0 },
                    confidence = deanon.confidence,
                    confidenceScore = traj?.overallConfidenceScore ?: when (deanon.confidence) {
                        CONFIDENCE_EXACT -> 0.96
                        CONFIDENCE_HIGH -> 0.85
                        else -> 0.60
                    },
                    daysTracked = positivePoints.size,
                    composition = deanon.composition,
                    isExactTrajectory = deanon.isExactTrajectory
                )
            )
        }
        return result.sortedBy { it.subjectName.lowercase(Locale.getDefault()) }
    }

    // ==================== МЕХАНИКА №2: Кросс-предметный поиск скрытых работ ====================

    /**
     * МЕХАНИКА №2 — Кросс-предметный поиск скрытых работ (работ, которые пользователь НЕ писал!).
     *
     * - Сканирует `subjectDeltasBySubjectId` по всем предметам и находит каждый предмет `s*`,
     *   где средний балл одноклассника изменился.
     * - Если `s*` НЕ входит в `userGradedSubjectsToday` — помечает `isHiddenWorkNotWrittenByUser = true`
     *   с пояснением «Скрытая работа по «$subjectName» (вы её не писали) — вероятно получена $inferredMarks».
     * - Если общий рейтинг одноклассника изменился, но по загруженным предметам дельт не найдено —
     *   выставляет `isHiddenWorkNotWrittenByUser = true` с пояснением
     *   «Изменился общий балл (возможна оценка по предмету/работе, которой нет в вашем журнале)»
     *   и расчётом вероятной оценки по дельте общего рейтинга.
     */
    fun detectCrossSubjectHiddenMarks(
        overallBefore: Double,
        overallAfter: Double,
        period: RatingDeltaPeriod = RatingDeltaPeriod.SEMESTER,
        subjectDeltasBySubjectId: Map<String, Pair<Double, Double>>,
        userGradedSubjectsToday: Set<String>,
        subjectNamesById: Map<String, String> = emptyMap(),
        userSubjectWeightSums: Map<String, Int> = emptyMap(),
        overallEstimatedWeightCount: Int = defaultWeightCountFor(period)
    ): CrossSubjectHiddenMarkReport {
        val cleanOverallBefore = if (overallBefore.isFinite() && overallBefore > 0.0) round2(overallBefore) else 0.0
        val cleanOverallAfter = if (overallAfter.isFinite() && overallAfter > 0.0) round2(overallAfter) else 0.0
        val overallDelta = if (cleanOverallAfter > 0.0 && cleanOverallBefore > 0.0) {
            round2(cleanOverallAfter - cleanOverallBefore)
        } else if (cleanOverallBefore <= 0.0 && cleanOverallAfter > 0.0) {
            cleanOverallAfter
        } else {
            0.0
        }
        val overallChanged = cleanOverallAfter > 0.0 && (
            cleanOverallBefore <= 0.0 || abs(cleanOverallAfter - cleanOverallBefore) >= DELTA_EPS
            )

        val normalizedUserGraded = userGradedSubjectsToday
            .flatMap { token ->
                val trimmed = token.trim()
                val canonical = canonicalSubjectToken(trimmed)
                listOf(trimmed.lowercase(Locale.getDefault()), canonical)
            }
            .filter { it.isNotBlank() }
            .toSet()

        val canonicalNamesById = HashMap<String, String>()
        subjectNamesById.forEach { (k, v) ->
            if (v.isNotBlank()) {
                canonicalNamesById[k.trim()] = v.trim()
                canonicalNamesById[canonicalSubjectToken(k)] = v.trim()
            }
        }
        val canonicalWeightsById = HashMap<String, Int>()
        userSubjectWeightSums.forEach { (k, v) ->
            if (v > 0) {
                canonicalWeightsById[k.trim()] = v
                canonicalWeightsById[canonicalSubjectToken(k)] = v
            }
        }

        val findings = mutableListOf<SubjectDeltaFinding>()
        for ((rawSubjectId, pair) in subjectDeltasBySubjectId) {
            val before = pair.first
            val after = pair.second
            if (!before.isFinite() || !after.isFinite() || after <= 0.0) continue
            val rBefore = if (before > 0.0) round2(before) else 0.0
            val rAfter = round2(after)
            val subjChanged = rBefore <= 0.0 || abs(rAfter - rBefore) >= DELTA_EPS
            if (!subjChanged) continue

            val canonicalId = canonicalSubjectToken(rawSubjectId)
            val resolvedSubjectName = canonicalNamesById[rawSubjectId.trim()]
                ?: canonicalNamesById[canonicalId]
            val subjectName = sanitizeSubjectDisplayName(resolvedSubjectName, fallback = "Профильный предмет")

            val userHadGradeInSubject = canonicalId in normalizedUserGraded ||
                rawSubjectId.trim().lowercase(Locale.getDefault()) in normalizedUserGraded ||
                subjectName.lowercase(Locale.getDefault()) in normalizedUserGraded

            val isHidden = !userHadGradeInSubject
            val subjWeight = canonicalWeightsById[rawSubjectId.trim()]
                ?: canonicalWeightsById[canonicalId]
                ?: defaultSubjectWeightCountFor(period)

            val inference = inferMarksFromRatingDelta(
                beforeAvg = rBefore,
                afterAvg = rAfter,
                period = period,
                estimatedWeightCount = subjWeight,
                userHadWorkOnDate = !isHidden
            )
            val inferredMarksSummary = inference.candidates
                .take(2)
                .joinToString(" / ") { it.label }
                .ifBlank { if (rAfter > rBefore) "~5 (×1)" else "~3 (×1)" }

            val explanation = if (isHidden) {
                "Скрытая работа по «$subjectName» (вы её не писали) — вероятно получена $inferredMarksSummary"
            } else {
                "Изменение по «$subjectName» (${fmt2(rBefore)} → ${fmt2(rAfter)}) — вероятно $inferredMarksSummary"
            }

            findings.add(
                SubjectDeltaFinding(
                    subjectId = rawSubjectId,
                    subjectName = subjectName,
                    beforeAvg = rBefore,
                    afterAvg = rAfter,
                    delta = round2(rAfter - rBefore),
                    isHiddenWorkNotWrittenByUser = isHidden,
                    inferredMarksSummary = inferredMarksSummary,
                    inference = inference,
                    explanation = explanation
                )
            )
        }

        val sortedFindings = findings.sortedWith(
            compareByDescending<SubjectDeltaFinding> { it.isHiddenWorkNotWrittenByUser }
                .thenByDescending { abs(it.delta) }
        )
        val hiddenFindings = sortedFindings.filter { it.isHiddenWorkNotWrittenByUser }

        if (sortedFindings.isNotEmpty()) {
            val topText = if (hiddenFindings.isNotEmpty()) {
                hiddenFindings.joinToString("\n") { it.explanation }
            } else {
                sortedFindings.first().explanation
            }
            return CrossSubjectHiddenMarkReport(
                overallChanged = overallChanged,
                overallBefore = cleanOverallBefore,
                overallAfter = cleanOverallAfter,
                overallDelta = overallDelta,
                period = period,
                findings = sortedFindings,
                hiddenFindings = hiddenFindings,
                isHiddenWorkNotWrittenByUser = hiddenFindings.isNotEmpty(),
                summaryText = topText,
                overallFallbackInference = null
            )
        }

        if (overallChanged) {
            val fallbackInference = inferMarksFromRatingDelta(
                beforeAvg = cleanOverallBefore,
                afterAvg = cleanOverallAfter,
                period = period,
                estimatedWeightCount = overallEstimatedWeightCount,
                userHadWorkOnDate = false
            )
            val inferredSummary = fallbackInference.candidates
                .take(2)
                .joinToString(" / ") { it.label }
            val summary = if (inferredSummary.isNotBlank()) {
                "$OVERALL_CHANGED_NO_SUBJECT_DELTA_HINT — вероятно $inferredSummary"
            } else {
                OVERALL_CHANGED_NO_SUBJECT_DELTA_HINT
            }
            return CrossSubjectHiddenMarkReport(
                overallChanged = true,
                overallBefore = cleanOverallBefore,
                overallAfter = cleanOverallAfter,
                overallDelta = overallDelta,
                period = period,
                findings = emptyList(),
                hiddenFindings = emptyList(),
                isHiddenWorkNotWrittenByUser = true,
                summaryText = summary,
                overallFallbackInference = fallbackInference
            )
        }

        return CrossSubjectHiddenMarkReport(
            overallChanged = false,
            overallBefore = cleanOverallBefore,
            overallAfter = cleanOverallAfter,
            overallDelta = 0.0,
            period = period,
            findings = emptyList(),
            hiddenFindings = emptyList(),
            isHiddenWorkNotWrittenByUser = false,
            summaryText = "Изменений по общему баллу и проверенным предметам не обнаружено",
            overallFallbackInference = null
        )
    }

    // ==================== Хранилище снимков (до 230 дней за год, компактный файл) ====================

    /**
     * Формирует [ClassmateRatingSnapshot] из списка [AcademicClassRankItem] без немедленной записи на диск
     * (для пакетного сохранения при бэкфилле через [recordSnapshotsBatch]).
     */
    fun buildSnapshotFromRanks(
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        ranks: List<AcademicClassRankItem>,
        dateIso: String = todayIso(),
        nowMs: Long = System.currentTimeMillis()
    ): ClassmateRatingSnapshot? {
        val normalizedKey = normalizeSubjectKey(subjectKey)
        val cleanDate = cleanIsoDate(dateIso).ifBlank { todayIso(nowMs) }
        val entries = ranks.mapNotNull { item ->
            val avg = if (period == RatingDeltaPeriod.MONTH && item.averageMark30 > 0.0) {
                item.averageMark30
            } else {
                item.averageMark
            }
            val place = if (period == RatingDeltaPeriod.MONTH && item.rankPlace30 > 0) {
                item.rankPlace30
            } else {
                item.rankPlace
            }
            if (!avg.isFinite() || avg <= 0.0) return@mapNotNull null
            ClassmateRatingSnapshotEntry(
                personId = item.personId.trim(),
                displayName = item.displayName.trim(),
                averageMark = round2(avg),
                rankPlace = place.coerceAtLeast(0),
                isCurrentUser = item.isCurrentUser,
                profileId = item.profileId
            )
        }
        if (entries.isEmpty()) return null
        return ClassmateRatingSnapshot(
            dateIso = cleanDate,
            period = period,
            subjectKey = normalizedKey,
            entries = entries,
            recordedAtMs = nowMs
        )
    }

    /**
     * Сохраняет дневной снимок рейтинга для выбранного периода и предмета.
     * Для [RatingDeltaPeriod.MONTH] автоматически использует `averageMark30` / `rankPlace30`
     * при их наличии, либо `averageMark` / `rankPlace`.
     */
    fun recordSnapshot(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        ranks: List<AcademicClassRankItem>,
        dateIso: String = todayIso(),
        nowMs: Long = System.currentTimeMillis()
    ): List<ClassmateRatingSnapshot> {
        val snapshot = buildSnapshotFromRanks(
            period = period,
            subjectKey = subjectKey,
            ranks = ranks,
            dateIso = dateIso,
            nowMs = nowMs
        ) ?: return listSnapshots(context, period, normalizeSubjectKey(subjectKey))
        return recordSnapshotEntries(
            context = context,
            period = period,
            subjectKey = snapshot.subjectKey,
            entries = snapshot.entries,
            dateIso = snapshot.dateIso,
            nowMs = nowMs
        )
    }

    fun recordSnapshotEntries(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        entries: List<ClassmateRatingSnapshotEntry>,
        dateIso: String = todayIso(),
        nowMs: Long = System.currentTimeMillis()
    ): List<ClassmateRatingSnapshot> {
        val normalizedKey = normalizeSubjectKey(subjectKey)
        val cleanDate = cleanIsoDate(dateIso).ifBlank { todayIso(nowMs) }
        val sanitizedEntries = entries.filter { it.averageMark.isFinite() && it.averageMark > 0.0 }
        if (sanitizedEntries.isEmpty()) {
            return listSnapshots(context, period, normalizedKey)
        }

        val newSnapshot = ClassmateRatingSnapshot(
            dateIso = cleanDate,
            period = period,
            subjectKey = normalizedKey,
            entries = sanitizedEntries,
            recordedAtMs = nowMs
        )

        synchronized(lock) {
            val all = loadAllLocked(context)
            val updated = upsertAndTrimSnapshots(all, listOf(newSnapshot))
            saveAllLocked(context, updated)
            return updated
                .filter { it.period == period && it.subjectKey == normalizedKey }
                .sortedBy { it.dateIso }
        }
    }

    /**
     * Пакетно записывает несколько снимков за одну блокировку и одну атомарную запись на диск.
     * Используется фоновым бэкфиллом учебного года.
     */
    fun recordSnapshotsBatch(
        context: Context?,
        snapshots: List<ClassmateRatingSnapshot>
    ) {
        val sanitized = snapshots.mapNotNull { snap ->
            val cleanDate = cleanIsoDate(snap.dateIso)
            if (cleanDate.isBlank()) return@mapNotNull null
            val validEntries = snap.entries.filter { it.averageMark.isFinite() && it.averageMark > 0.0 }
            if (validEntries.isEmpty()) return@mapNotNull null
            snap.copy(
                dateIso = cleanDate,
                subjectKey = normalizeSubjectKey(snap.subjectKey),
                entries = validEntries
            )
        }
        if (sanitized.isEmpty()) return

        synchronized(lock) {
            val all = loadAllLocked(context)
            val updated = upsertAndTrimSnapshots(all, sanitized)
            saveAllLocked(context, updated)
        }
    }

    /**
     * Возвращает множество ISO-дат (`YYYY-MM-DD`), уже сохранённых для `(period, subjectKey)`.
     */
    fun getStoredDates(
        context: Context?,
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        subjectKey: String = SUBJECT_KEY_ALL
    ): Set<String> {
        val normalizedKey = normalizeSubjectKey(subjectKey)
        synchronized(lock) {
            return loadAllLocked(context)
                .asSequence()
                .filter { it.period == period && it.subjectKey == normalizedKey }
                .map { it.dateIso }
                .toHashSet()
        }
    }

    /**
     * Возвращает карту `subjectKey -> Set<dateIso>` для инкрементального бэкфилла.
     */
    fun getStoredDatesBySubject(
        context: Context?,
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR
    ): Map<String, Set<String>> {
        synchronized(lock) {
            val result = LinkedHashMap<String, MutableSet<String>>()
            for (snap in loadAllLocked(context)) {
                if (snap.period != period) continue
                result.getOrPut(snap.subjectKey) { HashSet() }.add(snap.dateIso)
            }
            return result
        }
    }

    /**
     * Возвращает многодневный хронологический ряд `(dateIso, averageMark, rankPlace)` для ученика
     * по выбранному периоду и предмету за весь сохранённый учебный год.
     */
    fun getStudentDatedHistory(
        context: Context?,
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        subjectKey: String = SUBJECT_KEY_ALL,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = ""
    ): List<DatedRatingPoint> {
        val series = listSnapshots(context, period, subjectKey)
        return series.mapNotNull { snap ->
            val entry = findMatchingEntry(snap.entries, studentKey, profileId, displayName)
                ?: return@mapNotNull null
            if (!entry.averageMark.isFinite() || entry.averageMark <= 0.0) return@mapNotNull null
            DatedRatingPoint(
                dateIso = snap.dateIso,
                averageMark = round2(entry.averageMark),
                rankPlace = entry.rankPlace.coerceAtLeast(0)
            )
        }
    }

    /**
     * Возвращает годовой многодневный ряд средних баллов ученика по предмету (`subjectId == null` -> общий рейтинг)
     * для непосредственной передачи в [deAnonymizeSubjectMarks].
     */
    fun getStudentYearAvgHistory(
        context: Context?,
        subjectId: Long?,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        fallbackCurrentAvg: Double = 0.0
    ): List<Double> = getStudentAvgHistory(
        context = context,
        period = RatingDeltaPeriod.YEAR,
        subjectKey = subjectKeyFor(subjectId),
        studentKey = studentKey,
        profileId = profileId,
        displayName = displayName,
        fallbackCurrentAvg = fallbackCurrentAvg
    )

    /**
     * Выполняет математическое рассекречивание оценок ученика по предмету напрямую на основе
     * многодневной истории из хранилища (включая выгруженный бэкфилл за учебный год).
     */
    fun deAnonymizeSubjectForStudent(
        context: Context?,
        subjectId: Long,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        userSubjectWeightSum: Int = 0,
        fallbackCurrentAvg: Double = 0.0,
        exactMarksCountRange: IntRange? = null
    ): SubjectMarksDeanonResult {
        val subjKey = subjectKeyFor(subjectId)
        val orderedSubjectSnaps = listSnapshots(context, period, subjKey)
        val earliestOverallDate = listSnapshots(context, period, SUBJECT_KEY_ALL).firstOrNull()?.dateIso
        val extracted = extractStudentDatedSeriesWithGaps(
            orderedSubjectSnaps = orderedSubjectSnaps,
            earliestOverallDate = earliestOverallDate,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName
        )
        val datedHistory = buildList {
            addAll(extracted)
            if (fallbackCurrentAvg.isFinite() && fallbackCurrentAvg >= 1.95 && fallbackCurrentAvg <= 5.05) {
                val roundedFallback = round2(fallbackCurrentAvg)
                val lastPositive = extracted.lastOrNull { it.averageMark >= 1.95 }
                if (lastPositive == null || abs(lastPositive.averageMark - roundedFallback) >= DELTA_EPS) {
                    add(DatedRatingPoint(dateIso = todayIso(), averageMark = roundedFallback, rankPlace = 0))
                }
            }
        }
        val overallDated = getStudentDatedHistory(
            context = context,
            period = period,
            subjectKey = SUBJECT_KEY_ALL,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName
        )
        val overallByPeriod = LinkedHashMap<RatingDeltaPeriod, List<DatedRatingPoint>>()
        for (p in RatingDeltaPeriod.entries) {
            val ov = getStudentDatedHistory(
                context = context,
                period = p,
                subjectKey = SUBJECT_KEY_ALL,
                studentKey = studentKey,
                profileId = profileId,
                displayName = displayName
            )
            if (ov.isNotEmpty()) {
                overallByPeriod[p] = ov
            }
        }
        val auxiliaryHistoriesByPeriod = LinkedHashMap<RatingDeltaPeriod, List<DatedRatingPoint>>()
        for (otherPeriod in RatingDeltaPeriod.entries) {
            if (otherPeriod == period) continue
            val otherSnaps = listSnapshots(context, otherPeriod, subjKey)
            val extractedAux = extractStudentDatedSeriesWithGaps(
                orderedSubjectSnaps = otherSnaps,
                earliestOverallDate = null,
                studentKey = studentKey,
                profileId = profileId,
                displayName = displayName
            )
            if (extractedAux.isNotEmpty()) {
                auxiliaryHistoriesByPeriod[otherPeriod] = extractedAux
            }
        }
        val cohortSignalsByDate = computeCohortSignalsByDate(orderedSubjectSnaps)
        val effectiveRange = exactMarksCountRange
            ?: if (userSubjectWeightSum > 50) {
                1..(userSubjectWeightSum + 20).coerceAtMost(200)
            } else {
                1..200
            }
        return deAnonymizeSubjectMarksFromDatedHistory(
            datedHistory = datedHistory,
            overallDatedHistory = overallDated,
            auxiliaryPeriodHistories = emptyList(),
            period = period,
            userSubjectWeightSum = userSubjectWeightSum,
            exactMarksCountRange = effectiveRange,
            auxiliaryPeriodHistoriesByPeriod = auxiliaryHistoriesByPeriod,
            overallPeriodHistoriesByPeriod = overallByPeriod,
            cohortSignalsByDate = cohortSignalsByDate
        )
    }

    fun listSnapshots(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL
    ): List<ClassmateRatingSnapshot> {
        val normalizedKey = normalizeSubjectKey(subjectKey)
        synchronized(lock) {
            return loadAllLocked(context)
                .filter { it.period == period && it.subjectKey == normalizedKey }
                .sortedBy { it.dateIso }
        }
    }

    fun listAllSnapshots(context: Context?): List<ClassmateRatingSnapshot> {
        synchronized(lock) {
            return loadAllLocked(context)
        }
    }

    fun countStoredSubjects(
        context: Context?,
        period: RatingDeltaPeriod
    ): Int {
        synchronized(lock) {
            return loadAllLocked(context)
                .asSequence()
                .filter { it.period == period && it.subjectKey != SUBJECT_KEY_ALL }
                .map { it.subjectKey }
                .distinct()
                .count()
        }
    }

    /**
     * Возвращает хронологическую историю дневных средних баллов конкретного ученика
     * для пары `(period, subjectKey)` (для передачи в `deAnonymizeSubjectMarks`).
     */
    fun getStudentAvgHistory(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        fallbackCurrentAvg: Double = 0.0
    ): List<Double> {
        val series = listSnapshots(context, period, subjectKey)
        return extractStudentAvgHistory(
            series = series,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName,
            fallbackCurrentAvg = fallbackCurrentAvg
        )
    }

    fun extractStudentAvgHistory(
        series: List<ClassmateRatingSnapshot>,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        fallbackCurrentAvg: Double = 0.0
    ): List<Double> {
        val history = mutableListOf<Double>()
        for (snap in series.sortedBy { it.dateIso }) {
            val entry = findMatchingEntry(snap.entries, studentKey, profileId, displayName) ?: continue
            if (entry.averageMark.isFinite() && entry.averageMark > 0.0) {
                history.add(round2(entry.averageMark))
            }
        }
        if (fallbackCurrentAvg.isFinite() && fallbackCurrentAvg > 0.0) {
            val roundedFallback = round2(fallbackCurrentAvg)
            if (history.isEmpty() || abs(history.last() - roundedFallback) >= DELTA_EPS) {
                history.add(roundedFallback)
            }
        }
        return history
    }

    /**
     * Возвращает карту `subjectKey -> Pair(beforeAvg, afterAvg)` по всем сохранённым предметам
     * для указанного ученика и периода (для МЕХАНИКИ №2 `detectCrossSubjectHiddenMarks`).
     */
    fun collectStudentSubjectDeltas(
        context: Context?,
        period: RatingDeltaPeriod,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = ""
    ): Map<String, Pair<Double, Double>> {
        val all = synchronized(lock) { loadAllLocked(context) }
        val bySubject = all
            .filter { it.period == period && it.subjectKey != SUBJECT_KEY_ALL }
            .groupBy { it.subjectKey }

        val result = LinkedHashMap<String, Pair<Double, Double>>()
        for ((subjectKey, snaps) in bySubject) {
            val ordered = snaps.sortedBy { it.dateIso }
            val studentAvgs = ordered.mapNotNull { snap ->
                findMatchingEntry(snap.entries, studentKey, profileId, displayName)
                    ?.averageMark
                    ?.takeIf { it.isFinite() && it > 0.0 }
                    ?.let { round2(it) }
            }
            if (studentAvgs.size >= 2) {
                result[subjectKey] = studentAvgs[studentAvgs.lastIndex - 1] to studentAvgs.last()
            }
        }
        return result
    }

    /**
     * Возвращает карту `subjectKey -> List<Double>` (история средних по каждому сохранённому предмету)
     * для конкретного ученика — используется в шторке одноклассника для разбора состава оценок.
     */
    fun collectStudentSubjectHistories(
        context: Context?,
        period: RatingDeltaPeriod,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = ""
    ): Map<String, List<Double>> {
        val all = synchronized(lock) { loadAllLocked(context) }
        val bySubject = all
            .filter { it.period == period && it.subjectKey != SUBJECT_KEY_ALL }
            .groupBy { it.subjectKey }

        val result = LinkedHashMap<String, List<Double>>()
        for ((subjectKey, snaps) in bySubject) {
            val avgs = extractStudentAvgHistory(
                series = snaps,
                studentKey = studentKey,
                profileId = profileId,
                displayName = displayName
            )
            if (avgs.isNotEmpty()) {
                result[subjectKey] = avgs
            }
        }
        return result
    }

    /**
     * Возвращает последнюю пару `(beforeAvg, afterAvg)` по общему рейтингу (`SUBJECT_KEY_ALL`)
     * для указанного ученика и периода.
     */
    fun getStudentLatestOverallPair(
        context: Context?,
        period: RatingDeltaPeriod,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        fallbackCurrentAvg: Double = 0.0
    ): Pair<Double, Double> {
        val series = listSnapshots(context, period, SUBJECT_KEY_ALL)
        val avgs = series.mapNotNull { snap ->
            findMatchingEntry(snap.entries, studentKey, profileId, displayName)
                ?.averageMark
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { round2(it) }
        }
        return when {
            avgs.size >= 2 -> avgs[avgs.lastIndex - 1] to avgs.last()
            avgs.size == 1 -> avgs.first() to avgs.first()
            fallbackCurrentAvg.isFinite() && fallbackCurrentAvg > 0.0 -> {
                val r = round2(fallbackCurrentAvg)
                r to r
            }
            else -> 0.0 to 0.0
        }
    }

    /**
     * Формирует хронологию изменений балла и угаданных оценок одноклассника по дням
     * за последние [maxDays] дней (для блока «История динамики (30 дней)»).
     */
    fun getStudentHistoryTimeline(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        estimatedWeightCount: Int = defaultWeightCountFor(period),
        maxDays: Int = 30
    ): List<StudentHistoryChangeEvent> {
        val series = listSnapshots(context, period, subjectKey)
        return extractStudentHistoryTimeline(
            series = series,
            period = period,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName,
            estimatedWeightCount = estimatedWeightCount,
            maxDays = maxDays
        )
    }

    fun extractStudentHistoryTimeline(
        series: List<ClassmateRatingSnapshot>,
        period: RatingDeltaPeriod,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        estimatedWeightCount: Int = defaultWeightCountFor(period),
        maxDays: Int = 30
    ): List<StudentHistoryChangeEvent> {
        val recent = series.sortedBy { it.dateIso }.takeLast(maxDays.coerceAtLeast(2))
        val points = recent.mapNotNull { snap ->
            val entry = findMatchingEntry(snap.entries, studentKey, profileId, displayName) ?: return@mapNotNull null
            if (!entry.averageMark.isFinite() || entry.averageMark <= 0.0) return@mapNotNull null
            Triple(snap.dateIso, round2(entry.averageMark), entry.rankPlace)
        }
        if (points.size < 2) return emptyList()

        val events = mutableListOf<StudentHistoryChangeEvent>()
        for (i in 1 until points.size) {
            val (prevDate, prevAvg, prevRank) = points[i - 1]
            val (currDate, currAvg, currRank) = points[i]
            val delta = round2(currAvg - prevAvg)
            if (abs(delta) < DELTA_EPS) continue
            val inf = inferMarksFromRatingDelta(
                beforeAvg = prevAvg,
                afterAvg = currAvg,
                period = period,
                estimatedWeightCount = estimatedWeightCount,
                userHadWorkOnDate = true
            )
            val inferredSummary = inf.candidates
                .take(2)
                .joinToString(" / ") { it.label }
                .ifBlank { if (delta > 0.0) "~5 (×1)" else "~3 (×1)" }
            events.add(
                StudentHistoryChangeEvent(
                    dateBefore = prevDate,
                    dateAfter = currDate,
                    beforeAvg = prevAvg,
                    afterAvg = currAvg,
                    delta = delta,
                    rankBefore = prevRank,
                    rankAfter = currRank,
                    inferredMarksSummary = inferredSummary
                )
            )
        }
        return events.reversed()
    }

    /**
     * Сравнение среднего балла одноклассника с баллом текущего пользователя
     * («Обгоняет вас на +0.12» / «Отстаёт от вас на 0.08» / «Наравне с вами»).
     */
    fun formatComparisonWithUser(
        classmateAvg: Double,
        userAvg: Double,
        isCurrentUser: Boolean = false
    ): String? {
        if (isCurrentUser) return null
        if (!classmateAvg.isFinite() || classmateAvg <= 0.0 || !userAvg.isFinite() || userAvg <= 0.0) return null
        val diff = round2(classmateAvg - userAvg)
        return when {
            diff >= DELTA_EPS -> "Обгоняет вас на +${fmt2(diff)}"
            diff <= -DELTA_EPS -> "Отстаёт от вас на ${fmt2(abs(diff))}"
            else -> "Наравне с вами (${fmt2(userAvg)})"
        }
    }

    fun getLatestComparisonDates(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL
    ): Pair<String, String>? {
        val series = listSnapshots(context, period, subjectKey)
        if (series.size < 2) return null
        val prev = series[series.lastIndex - 1]
        val latest = series.last()
        return prev.dateIso to latest.dateIso
    }

    /**
     * Сравнивает два последних дневных снимка для указанного периода и предмета
     * и возвращает дельты по всем ученикам, чей средний балл изменился (|delta| >= 0.005).
     */
    fun computeClassmateDeltas(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        estimatedWeightCount: Int = defaultWeightCountFor(period),
        userHadWorkOnDate: Boolean = false
    ): List<ClassmateRatingDelta> {
        val series = listSnapshots(context, period, subjectKey)
        if (series.size < 2) return emptyList()
        val previous = series[series.lastIndex - 1]
        val current = series.last()
        return computeClassmateDeltas(
            previousSnapshot = previous,
            currentSnapshot = current,
            estimatedWeightCount = estimatedWeightCount,
            userHadWorkOnDate = userHadWorkOnDate
        )
    }

    /**
     * Чистая функция сравнения двух снимков (предыдущий день vs текущий день).
     */
    fun computeClassmateDeltas(
        previousSnapshot: ClassmateRatingSnapshot,
        currentSnapshot: ClassmateRatingSnapshot,
        estimatedWeightCount: Int = defaultWeightCountFor(currentSnapshot.period),
        userHadWorkOnDate: Boolean = false
    ): List<ClassmateRatingDelta> {
        if (previousSnapshot.entries.isEmpty() || currentSnapshot.entries.isEmpty()) return emptyList()

        val prevByKey = LinkedHashMap<String, ClassmateRatingSnapshotEntry>()
        previousSnapshot.entries.forEach { entry ->
            prevByKey[studentKey(entry)] = entry
        }

        val deltas = mutableListOf<ClassmateRatingDelta>()
        for (curr in currentSnapshot.entries) {
            val key = studentKey(curr)
            val prev = prevByKey[key]
                ?: findMatchingEntry(previousSnapshot.entries, key, curr.profileId, curr.displayName)
                ?: continue

            val inference = inferMarksFromRatingDelta(
                beforeAvg = prev.averageMark,
                afterAvg = curr.averageMark,
                period = currentSnapshot.period,
                estimatedWeightCount = estimatedWeightCount,
                userHadWorkOnDate = userHadWorkOnDate
            )
            if (!inference.hasChange) continue

            val rankDelta = if (prev.rankPlace > 0 && curr.rankPlace > 0) {
                prev.rankPlace - curr.rankPlace
            } else {
                0
            }

            deltas.add(
                ClassmateRatingDelta(
                    studentKey = key,
                    personId = curr.personId.ifBlank { prev.personId },
                    profileId = if (curr.profileId > 0L) curr.profileId else prev.profileId,
                    displayName = curr.displayName.ifBlank { prev.displayName },
                    isCurrentUser = curr.isCurrentUser || prev.isCurrentUser,
                    period = currentSnapshot.period,
                    subjectKey = currentSnapshot.subjectKey,
                    dateBefore = previousSnapshot.dateIso,
                    dateAfter = currentSnapshot.dateIso,
                    beforeAvg = prev.averageMark,
                    afterAvg = curr.averageMark,
                    delta = inference.delta,
                    rankBefore = prev.rankPlace,
                    rankAfter = curr.rankPlace,
                    rankDelta = rankDelta,
                    inference = inference
                )
            )
        }

        return deltas.sortedWith(
            compareByDescending<ClassmateRatingDelta> { abs(it.delta) }
                .thenBy { if (it.rankAfter > 0) it.rankAfter else Int.MAX_VALUE }
        )
    }

    // ==================== МЕХАНИКА №3: Инференс дельт за Год / Полугодие / Месяц ====================

    /**
     * Математический расчёт вероятных полученных оценок по изменению среднего балла
     * для любого из 3 периодов (`MONTH`: 6..20, `SEMESTER`: 15..50, `YEAR`: 35..120).
     *
     * Решает `round2((S_0 + M * W) / (N + W)) == round2(afterAvg)` (используя точную целочисленную
     * сумму `S_0`, когда `round2(S_0 / N) == beforeAvg`, и непрерывную аппроксимацию `beforeAvg * N`
     * для общего GPA) для `M ∈ {5, 4, 3, 2}`, `W ∈ {1, 2, 3}` (и пары из 2 оценок при большом скачке).
     */
    fun inferMarksFromRatingDelta(
        beforeAvg: Double,
        afterAvg: Double,
        period: RatingDeltaPeriod,
        estimatedWeightCount: Int = defaultWeightCountFor(period),
        userHadWorkOnDate: Boolean = false
    ): InferredRatingDeltaResult {
        if (!beforeAvg.isFinite() || !afterAvg.isFinite() || afterAvg <= 0.0) {
            return InferredRatingDeltaResult(
                hasChange = false,
                beforeAvg = if (beforeAvg.isFinite()) beforeAvg else 0.0,
                afterAvg = if (afterAvg.isFinite()) afterAvg else 0.0,
                delta = 0.0,
                period = period,
                candidates = emptyList(),
                includesUnwrittenWorkHint = false,
                unwrittenWorkNote = null,
                disclaimer = GENERAL_DISCLAIMER
            )
        }

        val roundedBefore = round2(beforeAvg)
        val roundedAfter = round2(afterAvg)
        val rawDelta = roundedAfter - roundedBefore
        val roundedDelta = round2(rawDelta)

        // Первая оценка в периоде
        if (roundedBefore <= 0.0 && roundedAfter in 1.99..5.01) {
            val mark = round(roundedAfter).toInt().coerceIn(2, 5)
            val part = InferredMarkPart(mark = mark, weight = 1)
            return InferredRatingDeltaResult(
                hasChange = true,
                beforeAvg = 0.0,
                afterAvg = roundedAfter,
                delta = roundedAfter,
                period = period,
                candidates = listOf(
                    InferredMarkCandidate(
                        marks = listOf(part),
                        label = part.formatted,
                        estimatedPriorWeight = 0,
                        predictedAfterAvg = mark.toDouble(),
                        residual = abs(mark - roundedAfter),
                        isExactRound2Match = abs(mark - roundedAfter) < 0.01,
                        score = 0.0
                    )
                ),
                includesUnwrittenWorkHint = !userHadWorkOnDate,
                unwrittenWorkNote = if (!userHadWorkOnDate) UNWRITTEN_WORK_HINT else null,
                disclaimer = GENERAL_DISCLAIMER
            )
        }

        if (abs(rawDelta) < DELTA_EPS) {
            return InferredRatingDeltaResult(
                hasChange = false,
                beforeAvg = roundedBefore,
                afterAvg = roundedAfter,
                delta = 0.0,
                period = period,
                candidates = emptyList(),
                includesUnwrittenWorkHint = false,
                unwrittenWorkNote = null,
                disclaimer = GENERAL_DISCLAIMER
            )
        }

        val periodRange = weightRangeFor(period)
        val centerN = if (estimatedWeightCount > 0) estimatedWeightCount else defaultWeightCountFor(period)
        val minN = minOf(maxOf(1, (centerN * 0.45).toInt()), periodRange.first).coerceAtLeast(1)
        val maxN = maxOf((centerN * 1.65).toInt(), periodRange.last).coerceAtMost(240)
        val isIncrease = rawDelta > 0.0

        // Предвычисляем наиболее точное базовое S для каждого N (целое S из решётки или beforeAvg * N)
        val priorSum = DoubleArray(maxN + 1)
        val isLatticePrior = BooleanArray(maxN + 1)
        for (n in minN..maxN) {
            val intS = round(roundedBefore * n).toInt().coerceIn(2 * n, 5 * n)
            if (abs(round2(intS.toDouble() / n.toDouble()) - roundedBefore) < 1e-6) {
                priorSum[n] = intS.toDouble()
                isLatticePrior[n] = true
            } else {
                priorSum[n] = roundedBefore * n.toDouble()
                isLatticePrior[n] = false
            }
        }

        // 1. Поиск решений из 1 оценки: round2((S_0 + M * W) / (N + W)) == roundedAfter
        val exactSingle = mutableListOf<InferredMarkCandidate>()
        val approxSingle = mutableListOf<InferredMarkCandidate>()

        for (mark in 5 downTo 2) {
            if (isIncrease && mark <= roundedBefore + 1e-6) continue
            if (!isIncrease && mark >= roundedBefore - 1e-6) continue

            for (weight in 1..3) {
                var bestExact: InferredMarkCandidate? = null
                var bestApprox: InferredMarkCandidate? = null

                for (n in minN..maxN) {
                    val rawPred = (priorSum[n] + mark * weight) / (n + weight).toDouble()
                    val predRound2 = round2(rawPred)
                    val residual = abs(rawPred - roundedAfter)
                    val relNDist = abs(n - centerN).toDouble() / centerN.toDouble()
                    val weightPenalty = (weight - 1) * 0.12
                    val latticeBonus = if (isLatticePrior[n]) -0.04 else 0.0
                    val score = relNDist + weightPenalty + latticeBonus + residual * 12.0

                    val part = InferredMarkPart(mark = mark, weight = weight)
                    val cand = InferredMarkCandidate(
                        marks = listOf(part),
                        label = part.formatted,
                        estimatedPriorWeight = n,
                        predictedAfterAvg = predRound2,
                        residual = residual,
                        isExactRound2Match = abs(predRound2 - roundedAfter) < 1e-6,
                        score = score
                    )

                    if (cand.isExactRound2Match) {
                        if (bestExact == null || cand.score < bestExact.score) {
                            bestExact = cand
                        }
                    } else {
                        val approxCand = cand.copy(score = score + residual * 80.0 + 1.5)
                        if (bestApprox == null || approxCand.score < bestApprox.score) {
                            bestApprox = approxCand
                        }
                    }
                }

                if (bestExact != null) {
                    exactSingle.add(bestExact)
                } else if (bestApprox != null) {
                    approxSingle.add(bestApprox)
                }
            }
        }

        if (exactSingle.isNotEmpty()) {
            val top3 = exactSingle
                .sortedWith(compareBy<InferredMarkCandidate> { it.score }.thenBy { it.residual })
                .take(3)
            return buildResult(
                beforeAvg = roundedBefore,
                afterAvg = roundedAfter,
                delta = roundedDelta,
                period = period,
                candidates = top3,
                userHadWorkOnDate = userHadWorkOnDate
            )
        }

        // 2. Если 1 оценка не объясняет скачок — ищем комбинацию из 2 оценок
        val exactPair = mutableListOf<InferredMarkCandidate>()
        val approxPair = mutableListOf<InferredMarkCandidate>()

        for (m1 in 5 downTo 2) {
            for (w1 in 1..3) {
                for (m2 in 5 downTo 2) {
                    for (w2 in 1..3) {
                        if (m2 > m1 || (m2 == m1 && w2 > w1)) continue

                        val totalAddedWeight = w1 + w2
                        val addedAvg = (m1 * w1 + m2 * w2).toDouble() / totalAddedWeight.toDouble()
                        if (isIncrease && addedAvg <= roundedBefore + 1e-6) continue
                        if (!isIncrease && addedAvg >= roundedBefore - 1e-6) continue

                        var bestExact: InferredMarkCandidate? = null
                        var bestApprox: InferredMarkCandidate? = null

                        for (n in minN..maxN) {
                            val rawPred = (priorSum[n] + m1 * w1 + m2 * w2) / (n + totalAddedWeight).toDouble()
                            val predRound2 = round2(rawPred)
                            val residual = abs(rawPred - roundedAfter)
                            val relNDist = abs(n - centerN).toDouble() / centerN.toDouble()
                            val weightPenalty = (totalAddedWeight - 2) * 0.10
                            val latticeBonus = if (isLatticePrior[n]) -0.04 else 0.0
                            val coherencePenalty = when {
                                isIncrease && (m1 < roundedBefore || m2 < roundedBefore) -> 0.25
                                !isIncrease && (m1 > roundedBefore || m2 > roundedBefore) -> 0.25
                                else -> 0.0
                            }
                            val score = relNDist + weightPenalty + latticeBonus + coherencePenalty + residual * 12.0

                            val p1 = InferredMarkPart(mark = m1, weight = w1)
                            val p2 = InferredMarkPart(mark = m2, weight = w2)
                            val cand = InferredMarkCandidate(
                                marks = listOf(p1, p2),
                                label = "${p1.formatted} + ${p2.formatted}",
                                estimatedPriorWeight = n,
                                predictedAfterAvg = predRound2,
                                residual = residual,
                                isExactRound2Match = abs(predRound2 - roundedAfter) < 1e-6,
                                score = score
                            )

                            if (cand.isExactRound2Match) {
                                if (bestExact == null || cand.score < bestExact.score) {
                                    bestExact = cand
                                }
                            } else {
                                val approxCand = cand.copy(score = score + residual * 80.0 + 2.0)
                                if (bestApprox == null || approxCand.score < bestApprox.score) {
                                    bestApprox = approxCand
                                }
                            }
                        }

                        if (bestExact != null) {
                            exactPair.add(bestExact)
                        } else if (bestApprox != null) {
                            approxPair.add(bestApprox)
                        }
                    }
                }
            }
        }

        val finalCandidates = when {
            exactPair.isNotEmpty() -> exactPair
                .sortedWith(compareBy<InferredMarkCandidate> { it.score }.thenBy { it.residual })
                .take(3)
            else -> (approxSingle + approxPair)
                .sortedWith(compareBy<InferredMarkCandidate> { it.residual }.thenBy { it.score })
                .take(3)
        }

        return buildResult(
            beforeAvg = roundedBefore,
            afterAvg = roundedAfter,
            delta = roundedDelta,
            period = period,
            candidates = finalCandidates,
            userHadWorkOnDate = userHadWorkOnDate
        )
    }

    // ==================== МЕХАНИКА №4: Многотабличная кросс-проверка (Overall Y/S/M ↔ Subjects ↔ Cohort ↔ User) ====================

    internal fun shiftIsoDatePublic(isoDate: String, deltaDays: Int): String? =
        shiftIsoDate(isoDate, deltaDays)

    /**
     * Количество календарных дней между двумя ISO-датами (`YYYY-MM-DD`).
     * Возвращает `1`, если хотя бы одна из дат не является валидной ISO-датой.
     */
    fun daysBetweenIso(dateBefore: String, dateAfter: String): Int {
        val e1 = parseIsoEpochDay(dateBefore) ?: return 1
        val e2 = parseIsoEpochDay(dateAfter) ?: return 1
        return (e2 - e1).toInt().coerceAtLeast(0)
    }

    /**
     * Разбивает хронологический ряд точек на непрерывные сегменты с разрывом не более [maxGapDays] дней.
     * Крупные пробелы (например, редкие снимки `30.09 -> 31.10 -> 11.11` от МЭШ) никогда не
     * обрабатываются как однодневное выставление оценки.
     */
    fun splitContinuousSegments(
        points: List<DatedRatingPoint>,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS
    ): List<ContinuousSegment> {
        val cleaned = sanitizeDatedSeries(points).filter { it.averageMark >= 1.95 && it.averageMark <= 5.05 }
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.size == 1) return listOf(ContinuousSegment(points = cleaned, precedingGapDays = 0))

        val limit = maxGapDays.coerceAtLeast(1)
        val segments = mutableListOf<ContinuousSegment>()
        var current = mutableListOf(cleaned.first())
        var currentPrecedingGap = 0

        for (i in 1 until cleaned.size) {
            val prev = cleaned[i - 1]
            val curr = cleaned[i]
            val gap = if (prev.dateIso.length == 10 && curr.dateIso.length == 10) {
                daysBetweenIso(prev.dateIso, curr.dateIso)
            } else {
                1
            }
            if (gap > limit) {
                segments.add(ContinuousSegment(points = current, precedingGapDays = currentPrecedingGap))
                current = mutableListOf(curr)
                currentPrecedingGap = gap
            } else {
                current.add(curr)
            }
        }
        segments.add(ContinuousSegment(points = current, precedingGapDays = currentPrecedingGap))
        return segments
    }

    /**
     * Возвращает последнюю пару последовательных дат снимков с разрывом `<= maxGapDays` дней.
     * Если последние два снимка разделены крупным пропуском (`gapDays > maxGapDays`), возвращает `null`.
     */
    fun getLatestContinuousComparisonDates(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS
    ): Pair<String, String>? {
        val series = listSnapshots(context, period, subjectKey)
        return findLatestContinuousPair(series, maxGapDays)?.let { (prev, curr) -> prev.dateIso to curr.dateIso }
    }

    private fun findLatestContinuousPair(
        orderedSeries: List<ClassmateRatingSnapshot>,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS
    ): Pair<ClassmateRatingSnapshot, ClassmateRatingSnapshot>? {
        if (orderedSeries.size < 2) return null
        val prev = orderedSeries[orderedSeries.lastIndex - 1]
        val curr = orderedSeries.last()
        val gap = daysBetweenIso(prev.dateIso, curr.dateIso)
        return if (gap in 1..maxGapDays.coerceAtLeast(1)) prev to curr else null
    }

    /**
     * Строит календарь точных весов работ и сумм весов по предметам/периодам
     * из собственного журнала текущего пользователя (`subjectSummaries`).
     */
    fun buildUserWorkWeightCalendar(
        subjectSummaries: List<SubjectSummary>,
        todayIso: String = todayIso()
    ): UserWorkWeightCalendar {
        if (subjectSummaries.isEmpty()) {
            return UserWorkWeightCalendar(
                weightsBySubjectAndDate = emptyMap(),
                allWeightsByDate = emptyMap(),
                subjectWeightSumsByPeriod = emptyMap(),
                overallWeightSumsByPeriod = emptyMap(),
                activeSubjectsCount = 0
            )
        }

        val bySubjAndDate = LinkedHashMap<String, MutableMap<String, MutableList<Int>>>()
        val allByDate = LinkedHashMap<String, MutableList<Int>>()
        val subjWeightsYear = LinkedHashMap<String, Int>()
        val subjWeightsSem = LinkedHashMap<String, Int>()
        val subjWeightsMonth = LinkedHashMap<String, Int>()
        var activeSubjects = 0

        for (subj in subjectSummaries) {
            val validMarks = subj.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
            if (validMarks.isEmpty()) continue
            activeSubjects++

            val subjKey = if (subj.subjectId > 0L) subjectKeyFor(subj.subjectId) else subj.subject.trim()
            if (subjKey.isNotBlank()) {
                val dateMap = bySubjAndDate.getOrPut(subjKey) { LinkedHashMap() }
                for (m in validMarks) {
                    val w = m.weight.roundToInt().coerceIn(1, 5)
                    val d = cleanIsoDate(m.date)
                    if (d.length == 10) {
                        dateMap.getOrPut(d) { mutableListOf() }.add(w)
                        allByDate.getOrPut(d) { mutableListOf() }.add(w)
                    }
                    val created = cleanIsoDate(m.createdAt.orEmpty())
                    if (created.length == 10 && created != d) {
                        dateMap.getOrPut(created) { mutableListOf() }.add(w)
                        allByDate.getOrPut(created) { mutableListOf() }.add(w)
                    }
                }
                val yw = filterSubjectMarksForPeriod(subj, RatingDeltaPeriod.YEAR, todayIso)
                    .sumOf { it.weight.coerceIn(1.0, 5.0) }.roundToInt().coerceAtLeast(0)
                val sw = filterSubjectMarksForPeriod(subj, RatingDeltaPeriod.SEMESTER, todayIso)
                    .sumOf { it.weight.coerceIn(1.0, 5.0) }.roundToInt().coerceAtLeast(0)
                val mw = filterSubjectMarksForPeriod(subj, RatingDeltaPeriod.MONTH, todayIso)
                    .sumOf { it.weight.coerceIn(1.0, 5.0) }.roundToInt().coerceAtLeast(0)
                if (yw > 0) subjWeightsYear[subjKey] = yw
                if (sw > 0) subjWeightsSem[subjKey] = sw
                if (mw > 0) subjWeightsMonth[subjKey] = mw
            }
        }

        val overallByPeriod = LinkedHashMap<RatingDeltaPeriod, Int>()
        val sumY = subjWeightsYear.values.sum()
        val sumS = subjWeightsSem.values.sum()
        val sumM = subjWeightsMonth.values.sum()
        if (sumY > 0) overallByPeriod[RatingDeltaPeriod.YEAR] = sumY
        if (sumS > 0) overallByPeriod[RatingDeltaPeriod.SEMESTER] = sumS
        if (sumM > 0) overallByPeriod[RatingDeltaPeriod.MONTH] = sumM

        return UserWorkWeightCalendar(
            weightsBySubjectAndDate = bySubjAndDate.mapValues { (_, dm) ->
                dm.mapValues { (_, list) -> list.sortedDescending() }
            },
            allWeightsByDate = allByDate.mapValues { (_, list) -> list.sortedDescending() },
            subjectWeightSumsByPeriod = mapOf(
                RatingDeltaPeriod.YEAR to subjWeightsYear,
                RatingDeltaPeriod.SEMESTER to subjWeightsSem,
                RatingDeltaPeriod.MONTH to subjWeightsMonth
            ),
            overallWeightSumsByPeriod = overallByPeriod,
            activeSubjectsCount = activeSubjects
        )
    }

    /**
     * Самокалибровка формулы расчёта общего рейтинга МЭШ и режима округления по собственной строке
     * и собственным оценкам пользователя:
     * тестирует ОБА режима округления (`HALF_UP` и `HALF_EVEN`) и ВСЕ 3 формулы агрегации
     * (`WEIGHTED_ALL_MARKS`, `AVG_OF_SUBJECT_AVGS`, `AVG_OF_ROUNDED_SUBJECT_AVGS`),
     * выбирая комбинацию с минимальным расхождением (`0.00`).
     */
    fun calibrateOverallFormula(
        subjectSummaries: List<SubjectSummary>,
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double>,
        todayIso: String = todayIso(),
        userSubjectReportedAvgByKey: Map<String, Double> = emptyMap()
    ): OverallFormulaCalibration {
        val calendar = buildUserWorkWeightCalendar(subjectSummaries, todayIso)
        if (subjectSummaries.isEmpty()) {
            return OverallFormulaCalibration(
                formula = OverallAggregationFormula.UNKNOWN,
                formulaByPeriod = emptyMap(),
                userWeightSumYear = calendar.overallWeightSum(RatingDeltaPeriod.YEAR),
                userWeightSumSemester = calendar.overallWeightSum(RatingDeltaPeriod.SEMESTER),
                userWeightSumMonth = calendar.overallWeightSum(RatingDeltaPeriod.MONTH),
                activeSubjectsCount = calendar.activeSubjectsCount,
                residualError = 1.0,
                roundingMode = AverageRoundingMode.HALF_UP
            )
        }

        // 1) Проверяем точность округления HALF_UP vs HALF_EVEN на уровне отдельных предметов пользователя
        fun computeSubjectRoundingError(mode: AverageRoundingMode): Pair<Double, Int> {
            var errSum = 0.0
            var compared = 0
            for (subj in subjectSummaries) {
                val marks = filterSubjectMarksForPeriod(subj, RatingDeltaPeriod.YEAR, todayIso)
                if (marks.isEmpty()) continue
                val subjKey = if (subj.subjectId > 0L) subjectKeyFor(subj.subjectId) else subj.subject.trim()
                val reported = userSubjectReportedAvgByKey[subjKey]
                    ?: userSubjectReportedAvgByKey[canonicalSubjectToken(subjKey)]
                    ?: subj.averageMark.takeIf { it.isFinite() && it >= 1.95 && it <= 5.05 }
                    ?: continue
                val sDouble = marks.sumOf { it.effectiveValue * it.weight.coerceIn(1.0, 5.0) }
                val wDouble = marks.sumOf { it.weight.coerceIn(1.0, 5.0) }
                if (wDouble <= 0.0) continue
                val isIntegerWeights = marks.all { abs(it.weight - round(it.weight)) < 1e-6 }
                val pred = if (isIntegerWeights) {
                    round2Fraction(round(sDouble).toInt(), round(wDouble).toInt(), mode)
                } else {
                    round2(sDouble / wDouble, mode)
                }
                errSum += abs(pred - round2(reported))
                compared++
            }
            return errSum to compared
        }

        val candidateFormulas = listOf(
            OverallAggregationFormula.WEIGHTED_ALL_MARKS,
            OverallAggregationFormula.AVG_OF_SUBJECT_AVGS,
            OverallAggregationFormula.AVG_OF_ROUNDED_SUBJECT_AVGS
        )

        var bestMode = AverageRoundingMode.HALF_UP
        var bestTotalErr = Double.POSITIVE_INFINITY
        var bestFormulaByPeriod: Map<RatingDeltaPeriod, OverallAggregationFormula> = emptyMap()
        var bestErrByPeriod: Map<RatingDeltaPeriod, Double> = emptyMap()

        for (mode in listOf(AverageRoundingMode.HALF_UP, AverageRoundingMode.HALF_EVEN)) {
            val (subjErr, subjCompared) = computeSubjectRoundingError(mode)
            val formulaByPeriod = LinkedHashMap<RatingDeltaPeriod, OverallAggregationFormula>()
            val errByPeriod = LinkedHashMap<RatingDeltaPeriod, Double>()
            var periodsErrSum = 0.0

            for (period in listOf(RatingDeltaPeriod.YEAR, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.MONTH)) {
                val observed = userOverallAvgByPeriod[period]?.takeIf { it.isFinite() && it >= 1.95 && it <= 5.05 }
                    ?: continue
                val observedRounded = round2(observed)
                var totalS = 0.0
                var totalW = 0.0
                var allIntWeights = true
                val unroundedSubjAvgs = mutableListOf<Double>()
                val roundedSubjAvgs = mutableListOf<Double>()

                for (subj in subjectSummaries) {
                    val marks = filterSubjectMarksForPeriod(subj, period, todayIso)
                    if (marks.isEmpty()) continue
                    if (marks.any { abs(it.weight - round(it.weight)) >= 1e-6 }) allIntWeights = false
                    val s = marks.sumOf { it.effectiveValue * it.weight.coerceIn(1.0, 5.0) }
                    val w = marks.sumOf { it.weight.coerceIn(1.0, 5.0) }
                    if (w > 0.0) {
                        totalS += s
                        totalW += w
                        val exactSubjAvg = s / w
                        unroundedSubjAvgs.add(exactSubjAvg)
                        val rSubjAvg = if (marks.all { abs(it.weight - round(it.weight)) < 1e-6 }) {
                            round2Fraction(round(s).toInt(), round(w).toInt(), mode)
                        } else {
                            round2(exactSubjAvg, mode)
                        }
                        roundedSubjAvgs.add(rSubjAvg)
                    }
                }
                if (totalW <= 0.0 || unroundedSubjAvgs.isEmpty()) continue

                val predWeighted = if (allIntWeights) {
                    round2Fraction(round(totalS).toInt(), round(totalW).toInt(), mode)
                } else {
                    round2(totalS / totalW, mode)
                }
                val predAvgUnrounded = round2(unroundedSubjAvgs.average(), mode)
                val predAvgRounded = round2(roundedSubjAvgs.average(), mode)

                val errMap = mapOf(
                    OverallAggregationFormula.WEIGHTED_ALL_MARKS to abs(predWeighted - observedRounded),
                    OverallAggregationFormula.AVG_OF_SUBJECT_AVGS to abs(predAvgUnrounded - observedRounded),
                    OverallAggregationFormula.AVG_OF_ROUNDED_SUBJECT_AVGS to abs(predAvgRounded - observedRounded)
                )

                // При равенстве ошибок приоритет: WEIGHTED_ALL_MARKS -> AVG_OF_SUBJECT_AVGS -> AVG_OF_ROUNDED_SUBJECT_AVGS
                var chosenFormula = OverallAggregationFormula.WEIGHTED_ALL_MARKS
                var chosenErr = errMap[chosenFormula] ?: Double.POSITIVE_INFINITY
                for (f in candidateFormulas) {
                    val e = errMap[f] ?: Double.POSITIVE_INFINITY
                    if (e < chosenErr - 1e-6) {
                        chosenErr = e
                        chosenFormula = f
                    }
                }
                formulaByPeriod[period] = chosenFormula
                errByPeriod[period] = chosenErr
                periodsErrSum += chosenErr
            }

            val totalErr = subjErr + periodsErrSum
            val hasAnyComparison = subjCompared > 0 || errByPeriod.isNotEmpty()
            if (hasAnyComparison && totalErr < bestTotalErr - 1e-6) {
                bestTotalErr = totalErr
                bestMode = mode
                bestFormulaByPeriod = formulaByPeriod
                bestErrByPeriod = errByPeriod
            } else if (!hasAnyComparison && mode == AverageRoundingMode.HALF_UP) {
                bestMode = mode
                bestFormulaByPeriod = formulaByPeriod
                bestErrByPeriod = errByPeriod
            }
        }

        val primaryPeriod = when {
            bestFormulaByPeriod.containsKey(RatingDeltaPeriod.YEAR) -> RatingDeltaPeriod.YEAR
            bestFormulaByPeriod.containsKey(RatingDeltaPeriod.SEMESTER) -> RatingDeltaPeriod.SEMESTER
            bestFormulaByPeriod.containsKey(RatingDeltaPeriod.MONTH) -> RatingDeltaPeriod.MONTH
            else -> null
        }
        val primaryFormula = primaryPeriod?.let { bestFormulaByPeriod[it] } ?: OverallAggregationFormula.UNKNOWN
        val primaryErr = primaryPeriod?.let { bestErrByPeriod[it] }
            ?: if (bestTotalErr.isFinite()) bestTotalErr else 1.0

        return OverallFormulaCalibration(
            formula = primaryFormula,
            formulaByPeriod = bestFormulaByPeriod,
            userWeightSumYear = calendar.overallWeightSum(RatingDeltaPeriod.YEAR),
            userWeightSumSemester = calendar.overallWeightSum(RatingDeltaPeriod.SEMESTER),
            userWeightSumMonth = calendar.overallWeightSum(RatingDeltaPeriod.MONTH),
            activeSubjectsCount = calendar.activeSubjectsCount,
            residualError = primaryErr,
            roundingMode = bestMode
        )
    }

    private fun filterSubjectMarksForPeriod(
        subject: SubjectSummary,
        period: RatingDeltaPeriod,
        todayIso: String
    ): List<MarkItem> {
        val allValid = subject.marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
        if (allValid.isEmpty()) return emptyList()
        return when (period) {
            RatingDeltaPeriod.YEAR -> allValid
            RatingDeltaPeriod.MONTH -> {
                val cutoff = shiftIsoDate(todayIso, -30)
                if (cutoff != null) {
                    allValid.filter { m ->
                        val d = cleanIsoDate(m.date)
                        d.isBlank() || d >= cutoff
                    }
                } else {
                    allValid
                }
            }
            RatingDeltaPeriod.SEMESTER -> {
                val activePeriod = subject.periods.firstOrNull { p ->
                    p.startDate.isNotBlank() && p.endDate.isNotBlank() && todayIso in p.startDate..p.endDate
                } ?: subject.periods.lastOrNull { it.marks.isNotEmpty() || it.average > 0.0 }
                val periodMarks = activePeriod?.marks
                    ?.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
                    .orEmpty()
                when {
                    periodMarks.isNotEmpty() -> periodMarks
                    activePeriod != null && activePeriod.startDate.isNotBlank() && activePeriod.endDate.isNotBlank() -> {
                        allValid.filter { m ->
                            val d = cleanIsoDate(m.date)
                            d.isNotBlank() && d in activePeriod.startDate..activePeriod.endDate
                        }
                    }
                    else -> {
                        val cutoff = shiftIsoDate(todayIso, -130)
                        if (cutoff != null) {
                            allValid.filter { m ->
                                val d = cleanIsoDate(m.date)
                                d.isBlank() || d >= cutoff
                            }
                        } else {
                            allValid
                        }
                    }
                }
            }
        }
    }

    /**
     * Вычисляет когортный сигнал по классу для предмета:
     * - долю одноклассников с изменившимся средним баллом (`changedFraction`);
     * - доминирующий вес работы в классе (`dominantWeight ∈ {1, 2, 3}`), определённый
     *   совместно по всем ~25–30 одноклассникам на дату `t` (только для непрерывных шагов `<= 5` дн.).
     */
    fun inferCohortSignalsForSubject(
        orderedSubjectSnaps: List<ClassmateRatingSnapshot>,
        priorWeightEstimate: Int = 0,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS
    ): Map<String, CohortDaySignal> {
        if (orderedSubjectSnaps.size < 2) return emptyMap()
        val result = HashMap<String, CohortDaySignal>(orderedSubjectSnaps.size)
        var prevDate = ""
        var prevByKey = LinkedHashMap<String, Double>()

        for (snap in orderedSubjectSnaps) {
            val currByKey = LinkedHashMap<String, Double>(snap.entries.size * 2)
            for (e in snap.entries) {
                if (e.averageMark.isFinite() && e.averageMark >= 1.95 && e.averageMark <= 5.05) {
                    currByKey[studentKey(e)] = round2(e.averageMark)
                }
            }
            if (prevByKey.isNotEmpty() && currByKey.size >= 4) {
                val gapDays = if (prevDate.length == 10 && snap.dateIso.length == 10) {
                    daysBetweenIso(prevDate, snap.dateIso)
                } else {
                    1
                }
                var compared = 0
                val changedPairs = ArrayList<Pair<Double, Double>>()
                for ((k, currAvg) in currByKey) {
                    val prevAvg = prevByKey[k]
                    if (prevAvg != null) {
                        compared++
                        if (abs(currAvg - prevAvg) >= DELTA_EPS) {
                            changedPairs.add(prevAvg to currAvg)
                        }
                    } else {
                        compared++
                    }
                }
                val totalChanged = changedPairs.size + (compared - currByKey.keys.count { prevByKey.containsKey(it) }).coerceAtLeast(0)
                if (compared >= 4 && totalChanged > 0) {
                    val dominantWeight = if (gapDays <= maxGapDays && changedPairs.size >= 3) {
                        inferDominantWeightFromClassTransitions(changedPairs, priorWeightEstimate)
                    } else {
                        0
                    }
                    result[snap.dateIso] = CohortDaySignal(
                        changedFraction = totalChanged.toDouble() / compared.toDouble(),
                        dominantWeight = dominantWeight
                    )
                }
            }
            prevDate = snap.dateIso
            prevByKey = currByKey
        }
        return result
    }

    private fun inferDominantWeightFromClassTransitions(
        transitions: List<Pair<Double, Double>>,
        priorWeightEstimate: Int
    ): Int {
        if (transitions.size < 3) return 0
        val votes = DoubleArray(4) // 1..3
        val feasibleCount = IntArray(4)
        val hasAnchor = priorWeightEstimate > 0
        val minN = if (hasAnchor) maxOf(2, priorWeightEstimate - 5) else 3
        val maxN = if (hasAnchor) minOf(80, priorWeightEstimate + 5) else 28
        val anchor = if (hasAnchor) priorWeightEstimate else 10

        for ((beforeAvg, afterAvg) in transitions) {
            val isUp = afterAvg > beforeAvg
            val bestDistByW = DoubleArray(4) { Double.POSITIVE_INFINITY }
            for (w in 1..3) {
                for (n in minN..maxN) {
                    val s = round(beforeAvg * n).toInt().coerceIn(2 * n, 5 * n)
                    if (abs(round2(s.toDouble() / n.toDouble()) - beforeAvg) >= 1e-6) continue
                    for (m in 5 downTo 2) {
                        if (isUp && m <= beforeAvg + 1e-6) continue
                        if (!isUp && m >= beforeAvg - 1e-6) continue
                        val pred = round2((s + m * w).toDouble() / (n + w).toDouble())
                        if (abs(pred - afterAvg) < 1e-6) {
                            val dist = abs(n - anchor).toDouble()
                            if (dist < bestDistByW[w]) {
                                bestDistByW[w] = dist
                            }
                        }
                    }
                }
            }
            val feasibleWs = (1..3).filter { bestDistByW[it].isFinite() }
            if (feasibleWs.isEmpty()) continue
            for (w in feasibleWs) feasibleCount[w]++
            if (feasibleWs.size == 1) {
                votes[feasibleWs.first()] += 2.2
            } else {
                val bestW = feasibleWs.minWithOrNull(
                    compareBy<Int> { bestDistByW[it] }.thenBy { it }
                ) ?: feasibleWs.first()
                votes[bestW] += 1.0
                for (w in feasibleWs) {
                    if (w != bestW) votes[w] += 0.20
                }
            }
        }

        val ranked = (1..3).sortedWith(
            compareByDescending<Int> { votes[it] }
                .thenByDescending { feasibleCount[it] }
                .thenBy { it }
        )
        val bestW = ranked[0]
        val secondW = ranked[1]
        val minFeasible = ceil(transitions.size * 0.55).toInt().coerceAtLeast(3)
        return if (
            votes[bestW] >= 3.0 &&
            feasibleCount[bestW] >= minFeasible &&
            (votes[bestW] >= votes[secondW] * 1.22 || votes[bestW] - votes[secondW] >= 1.5)
        ) {
            bestW
        } else {
            0
        }
    }

    /**
     * Форматирует список подтвердивших таблиц в компактную строку для UI
     * (например, «Предмет + Общий (Год/Мес) + Класс» или «Год + Полугодие + Месяц»).
     */
    fun formatEvidenceTablesSummary(evidenceTables: List<String>): String {
        if (evidenceTables.isEmpty()) return ""
        val clean = evidenceTables.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val overallParts = mutableListOf<String>()
        val otherParts = mutableListOf<String>()
        for (item in clean) {
            when (item) {
                EVIDENCE_OVERALL_YEAR -> overallParts.add("Год")
                EVIDENCE_OVERALL_SEMESTER -> overallParts.add("Полугодие")
                EVIDENCE_OVERALL_MONTH -> overallParts.add("Мес")
                else -> otherParts.add(item)
            }
        }
        val result = mutableListOf<String>()
        val subjectPart = otherParts.firstOrNull { it.startsWith(EVIDENCE_SUBJECT) }
        if (subjectPart != null) {
            result.add(subjectPart)
        }
        if (overallParts.isNotEmpty()) {
            if (subjectPart == null && otherParts.isEmpty()) {
                result.add(overallParts.joinToString(" + ") { if (it == "Мес") "Месяц" else it })
            } else {
                result.add("Общий (${overallParts.joinToString("/")})")
            }
        }
        for (item in otherParts) {
            if (item != subjectPart) result.add(item)
        }
        return result.joinToString(" + ")
    }

    // ==================== NEXT-GEN FEATURE 5: Ручные якоря (Manual Fact Anchors) ====================

    private data class ManualAnchorDto(
        @SerializedName("studentKey") val studentKey: String? = null,
        @SerializedName("subjectKey") val subjectKey: String? = null,
        @SerializedName("date") val date: String? = null,
        @SerializedName("markValue") val markValue: Int? = null,
        @SerializedName("weight") val weight: Int? = null
    )

    private data class ManualAnchorsEnvelopeDto(
        @SerializedName("anchors") val anchors: List<ManualAnchorDto?>? = null
    )

    fun saveManualAnchor(context: Context?, anchor: ManualMarkAnchor) {
        val cleanStudent = anchor.studentKey.trim()
        val cleanDate = cleanIsoDate(anchor.date)
        if (cleanStudent.isBlank() || cleanDate.length != 10) return
        val sanitized = ManualMarkAnchor(
            studentKey = cleanStudent,
            subjectKey = normalizeSubjectKey(anchor.subjectKey),
            date = cleanDate,
            markValue = anchor.markValue.coerceIn(2, 5),
            weight = anchor.weight.coerceIn(1, 5)
        )
        synchronized(lock) {
            val current = loadManualAnchorsLocked(context).toMutableList()
            current.removeAll {
                it.studentKey == sanitized.studentKey &&
                    normalizeSubjectKey(it.subjectKey) == sanitized.subjectKey &&
                    cleanIsoDate(it.date) == sanitized.date
            }
            current.add(sanitized)
            val sorted = current.sortedWith(compareBy<ManualMarkAnchor> { it.date }.thenBy { it.studentKey }.thenBy { it.subjectKey })
            saveManualAnchorsLocked(context, sorted)
        }
    }

    fun removeManualAnchor(context: Context?, studentKey: String, subjectKey: String, date: String) {
        val cleanStudent = studentKey.trim()
        val cleanSubj = normalizeSubjectKey(subjectKey)
        val cleanDate = cleanIsoDate(date)
        if (cleanStudent.isBlank() || cleanDate.length != 10) return
        synchronized(lock) {
            val current = loadManualAnchorsLocked(context)
            val updated = current.filterNot {
                it.studentKey == cleanStudent &&
                    normalizeSubjectKey(it.subjectKey) == cleanSubj &&
                    cleanIsoDate(it.date) == cleanDate
            }
            if (updated.size != current.size) {
                saveManualAnchorsLocked(context, updated)
            }
        }
    }

    fun getManualAnchors(
        context: Context?,
        studentKey: String? = null,
        subjectKey: String? = null
    ): List<ManualMarkAnchor> {
        val all = synchronized(lock) { loadManualAnchorsLocked(context) }
        val targetStudent = studentKey?.trim()?.takeIf { it.isNotBlank() }
        val targetSubj = subjectKey?.trim()?.takeIf { it.isNotBlank() }?.let { normalizeSubjectKey(it) }
        return all.filter { a ->
            (targetStudent == null || a.studentKey == targetStudent) &&
                (targetSubj == null || normalizeSubjectKey(a.subjectKey) == targetSubj)
        }
    }

    private fun loadManualAnchorsLocked(context: Context?): List<ManualMarkAnchor> {
        val appCtx = context?.applicationContext ?: context
        if (manualAnchorsLoaded && appCtx == null) return inMemoryManualAnchors
        if (appCtx != null && !manualAnchorsLoaded) {
            val raw = runCatching {
                appCtx.getSharedPreferences(MANUAL_ANCHORS_PREFS_NAME, Context.MODE_PRIVATE)
                    ?.getString(KEY_MANUAL_ANCHORS_JSON, null)
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val parsed = deserializeManualAnchors(raw)
                inMemoryManualAnchors = parsed
            }
            manualAnchorsLoaded = true
        }
        return inMemoryManualAnchors
    }

    private fun saveManualAnchorsLocked(context: Context?, anchors: List<ManualMarkAnchor>) {
        inMemoryManualAnchors = anchors
        manualAnchorsLoaded = true
        val appCtx = context?.applicationContext ?: context ?: return
        runCatching {
            val json = serializeManualAnchors(anchors)
            appCtx.getSharedPreferences(MANUAL_ANCHORS_PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putString(KEY_MANUAL_ANCHORS_JSON, json)
                ?.apply()
        }
    }

    fun serializeManualAnchors(anchors: List<ManualMarkAnchor>): String {
        val dto = ManualAnchorsEnvelopeDto(
            anchors = anchors.map {
                ManualAnchorDto(
                    studentKey = it.studentKey,
                    subjectKey = normalizeSubjectKey(it.subjectKey),
                    date = cleanIsoDate(it.date),
                    markValue = it.markValue.coerceIn(2, 5),
                    weight = it.weight.coerceIn(1, 5)
                )
            }
        )
        return gson.toJson(dto)
    }

    fun deserializeManualAnchors(raw: String?): List<ManualMarkAnchor> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val env = gson.fromJson(raw, ManualAnchorsEnvelopeDto::class.java)
            env?.anchors.orEmpty().mapNotNull { dto ->
                val sk = dto?.studentKey?.trim().orEmpty()
                val d = cleanIsoDate(dto?.date.orEmpty())
                val mv = dto?.markValue ?: return@mapNotNull null
                if (sk.isBlank() || d.length != 10 || mv !in 2..5) return@mapNotNull null
                ManualMarkAnchor(
                    studentKey = sk,
                    subjectKey = normalizeSubjectKey(dto.subjectKey),
                    date = d,
                    markValue = mv,
                    weight = (dto.weight ?: 1).coerceIn(1, 5)
                )
            }
        }.getOrDefault(emptyList())
    }

    // ==================== NEXT-GEN FEATURE 1: Rank-Order Tie-Breaking Probe ====================

    /**
     * Вычисляет суженный интервал `[lowExact, highExact]` для точного неокруглённого среднего балла
     * одноклассника, если его 2-значный округлённый балл совпадает с баллом текущего пользователя
     * и известен точный неокруглённый балл пользователя `userExactAvg = S_u / W_u`.
     */
    fun computeRankProbeInterval(
        targetStudentKey: String,
        snapshotEntries: List<ClassmateRatingSnapshotEntry>,
        userExactAvg: Double,
        roundingMode: AverageRoundingMode = AverageRoundingMode.HALF_UP,
        targetProfileId: Long = 0L,
        targetDisplayName: String = ""
    ): RankProbeInterval? {
        if (snapshotEntries.size < 2 || !userExactAvg.isFinite() || userExactAvg < 1.95 || userExactAvg > 5.05) {
            return null
        }
        val userIdx = snapshotEntries.indexOfFirst { it.isCurrentUser }
        if (userIdx < 0) return null
        val targetIdx = findMatchingEntryIndex(snapshotEntries, targetStudentKey, targetProfileId, targetDisplayName)
        if (targetIdx < 0 || targetIdx == userIdx) return null

        val userEntry = snapshotEntries[userIdx]
        val targetEntry = snapshotEntries[targetIdx]
        if (!userEntry.averageMark.isFinite() || !targetEntry.averageMark.isFinite()) return null

        val uRounded = round2(userEntry.averageMark, roundingMode)
        val tRounded = round2(targetEntry.averageMark, roundingMode)
        if (abs(tRounded - uRounded) >= 1e-6) return null
        // Санитарная проверка: переданный userExactAvg обязан округляться до отображаемого балла пользователя
        if (abs(round2(userExactAvg, roundingMode) - uRounded) >= 1e-6) return null

        val useRankPlace = targetEntry.rankPlace > 0 && userEntry.rankPlace > 0 &&
            targetEntry.rankPlace != userEntry.rankPlace
        val tPos = if (useRankPlace) targetEntry.rankPlace else targetIdx
        val uPos = if (useRankPlace) userEntry.rankPlace else userIdx
        if (tPos == uPos) return null

        val baseLow = (tRounded - 0.005).coerceAtLeast(2.0)
        val baseHigh = (tRounded + 0.005).coerceAtMost(5.0)

        return if (tPos < uPos) {
            // Одноклассник стоит ВЫШЕ пользователя => exact_c >= userExactAvg
            RankProbeInterval(
                roundedAvg = tRounded,
                lowExact = maxOf(baseLow, userExactAvg),
                highExact = baseHigh,
                tightenedByUser = true
            )
        } else {
            // Одноклассник стоит НИЖЕ пользователя => exact_c <= userExactAvg
            RankProbeInterval(
                roundedAvg = tRounded,
                lowExact = baseLow,
                highExact = minOf(baseHigh, userExactAvg),
                tightenedByUser = true
            )
        }
    }

    /**
     * Перегрузка [computeRankProbeInterval] для живого отсортированного списка [AcademicClassRankItem].
     */
    fun computeRankProbeIntervalFromRanks(
        targetStudentKey: String,
        currentRankOrder: List<AcademicClassRankItem>,
        userExactAvg: Double,
        roundingMode: AverageRoundingMode = AverageRoundingMode.HALF_UP,
        targetProfileId: Long = 0L,
        targetDisplayName: String = ""
    ): RankProbeInterval? {
        if (currentRankOrder.size < 2) return null
        val entries = currentRankOrder.map { item ->
            ClassmateRatingSnapshotEntry(
                personId = item.personId,
                displayName = item.displayName,
                averageMark = item.averageMark,
                rankPlace = item.rankPlace,
                isCurrentUser = item.isCurrentUser,
                profileId = item.profileId
            )
        }
        return computeRankProbeInterval(
            targetStudentKey = targetStudentKey,
            snapshotEntries = entries,
            userExactAvg = userExactAvg,
            roundingMode = roundingMode,
            targetProfileId = targetProfileId,
            targetDisplayName = targetDisplayName
        )
    }

    /**
     * Обнаруживает перестановку позиций (rank swap) между двумя последовательными снимками среди учеников
     * с одинаковым округлённым средним баллом.
     * Возвращает `Pair(swapDirection, swappedWithUser)`:
     * - `+1`: целевой ученик обогнал одного или нескольких учеников с тем же округлённым баллом;
     * - `-1`: целевого ученика обогнали;
     * - `0`: перестановки не было.
     */
    fun detectTiedRankSwap(
        targetStudentKey: String,
        beforeEntries: List<ClassmateRatingSnapshotEntry>,
        afterEntries: List<ClassmateRatingSnapshotEntry>,
        userExactBefore: Double? = null,
        userExactAfter: Double? = null,
        targetProfileId: Long = 0L,
        targetDisplayName: String = ""
    ): Pair<Int, Boolean> {
        val tIdxB = findMatchingEntryIndex(beforeEntries, targetStudentKey, targetProfileId, targetDisplayName)
        val tIdxA = findMatchingEntryIndex(afterEntries, targetStudentKey, targetProfileId, targetDisplayName)
        if (tIdxB < 0 || tIdxA < 0) return 0 to false

        val tB = beforeEntries[tIdxB]
        val tA = afterEntries[tIdxA]
        if (!tB.averageMark.isFinite() || !tA.averageMark.isFinite()) return 0 to false
        val rB = round2(tB.averageMark)
        val rA = round2(tA.averageMark)
        if (abs(rB - rA) >= DELTA_EPS) return 0 to false

        val afterByKey = HashMap<String, Pair<Int, ClassmateRatingSnapshotEntry>>(afterEntries.size * 2)
        afterEntries.forEachIndexed { idx, e -> afterByKey[studentKey(e)] = idx to e }

        var overtookCount = 0
        var overtakenCount = 0
        var swappedUpWithUser = false
        var swappedDownWithUser = false

        beforeEntries.forEachIndexed { pIdxB, pB ->
            if (pIdxB == tIdxB) return@forEachIndexed
            val pKey = studentKey(pB)
            val (pIdxA, pA) = afterByKey[pKey] ?: return@forEachIndexed
            if (abs(round2(pB.averageMark) - rB) >= 1e-6) return@forEachIndexed
            if (abs(round2(pA.averageMark) - rA) >= 1e-6) return@forEachIndexed

            val useRankB = tB.rankPlace > 0 && pB.rankPlace > 0 && tB.rankPlace != pB.rankPlace
            val useRankA = tA.rankPlace > 0 && pA.rankPlace > 0 && tA.rankPlace != pA.rankPlace
            val tPosB = if (useRankB) tB.rankPlace else tIdxB
            val pPosB = if (useRankB) pB.rankPlace else pIdxB
            val tPosA = if (useRankA) tA.rankPlace else tIdxA
            val pPosA = if (useRankA) pA.rankPlace else pIdxA

            if (tPosB > pPosB && tPosA < pPosA) {
                overtookCount++
                if (pB.isCurrentUser || pA.isCurrentUser) {
                    val userDidNotDrop = userExactBefore == null || userExactAfter == null ||
                        userExactAfter >= userExactBefore - 1e-9
                    if (userDidNotDrop) swappedUpWithUser = true
                }
            } else if (tPosB < pPosB && tPosA > pPosA) {
                overtakenCount++
                if (pB.isCurrentUser || pA.isCurrentUser) {
                    val userDidNotRise = userExactBefore == null || userExactAfter == null ||
                        userExactAfter <= userExactBefore + 1e-9
                    if (userDidNotRise) swappedDownWithUser = true
                }
            }
        }

        return when {
            swappedUpWithUser -> 1 to true
            swappedDownWithUser -> -1 to true
            overtookCount > 0 && overtakenCount == 0 -> 1 to false
            overtakenCount > 0 && overtookCount == 0 -> -1 to false
            else -> 0 to false
        }
    }

    private fun findMatchingEntryIndex(
        entries: List<ClassmateRatingSnapshotEntry>,
        studentKey: String,
        profileId: Long,
        displayName: String
    ): Int {
        val exact = entries.indexOfFirst { studentKey(it) == studentKey }
        if (exact >= 0) return exact
        val ciKey = entries.indexOfFirst { studentKey(it).equals(studentKey, ignoreCase = true) }
        if (ciKey >= 0) return ciKey
        if (profileId > 0L) {
            val byProfile = entries.indexOfFirst { it.profileId == profileId }
            if (byProfile >= 0) return byProfile
        }
        val cleanName = displayName.trim()
        if (cleanName.isNotBlank()) {
            return entries.indexOfFirst { it.displayName.equals(cleanName, ignoreCase = true) }
        }
        return -1
    }

    // ==================== NEXT-GEN FEATURE 2: Auto-Subgroup Graph Discovery (Jaccard Clustering) ====================

    /**
     * Автоматически обнаруживает разбиение класса на 2 подгруппы по предмету (например, английский /
     * информатика / технология) на основе попарного индекса Жаккара дат ненулевых скачков среднего балла.
     *
     * Если класс чётко делится на 2 кластера (`inter-cluster Jaccard < 0.20`, `intra-cluster >= 0.45`,
     * минимум 4 ученика в каждой подгруппе), возвращает отображение `studentKey -> 0 | 1`.
     * Если класс единый — возвращает всех учеников с `subgroupId = 0`.
     */
    fun discoverSubjectSubgroups(
        snapshots: List<ClassmateRatingSnapshot>,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS
    ): Map<String, Int> {
        if (snapshots.isEmpty()) return emptyMap()
        val ordered = snapshots
            .filter { it.dateIso.length == 10 }
            .associateBy { it.dateIso }
            .values
            .sortedBy { it.dateIso }

        val allStudents = LinkedHashSet<String>()
        for (snap in ordered) {
            for (e in snap.entries) {
                if (e.averageMark.isFinite() && e.averageMark >= 1.95) {
                    allStudents.add(studentKey(e))
                }
            }
        }
        if (ordered.size < 3 || allStudents.size < 8) {
            return allStudents.associateWith { 0 }
        }

        val jumpDatesByStudent = LinkedHashMap<String, MutableSet<String>>()
        for (i in 1 until ordered.size) {
            val prev = ordered[i - 1]
            val curr = ordered[i]
            val gap = daysBetweenIso(prev.dateIso, curr.dateIso)
            if (gap !in 1..maxGapDays.coerceAtLeast(1)) continue
            val prevByKey = HashMap<String, Double>(prev.entries.size * 2)
            for (e in prev.entries) {
                if (e.averageMark.isFinite() && e.averageMark >= 1.95) {
                    prevByKey[studentKey(e)] = round2(e.averageMark)
                }
            }
            for (e in curr.entries) {
                if (!e.averageMark.isFinite() || e.averageMark < 1.95) continue
                val key = studentKey(e)
                val pAvg = prevByKey[key] ?: continue
                if (abs(round2(e.averageMark) - pAvg) >= DELTA_EPS) {
                    jumpDatesByStudent.getOrPut(key) { LinkedHashSet() }.add(curr.dateIso)
                }
            }
        }

        val active = jumpDatesByStudent.entries
            .filter { it.value.isNotEmpty() }
            .map { it.key }
            .sorted()
        if (active.size < 8) {
            return allStudents.associateWith { 0 }
        }

        val n = active.size
        val sets = Array(n) { jumpDatesByStudent[active[it]].orEmpty() }
        val jaccard = Array(n) { DoubleArray(n) }
        for (i in 0 until n) {
            jaccard[i][i] = 1.0
            for (j in i + 1 until n) {
                val sA = sets[i]
                val sB = sets[j]
                var inter = 0
                for (d in sA) if (d in sB) inter++
                val union = sA.size + sB.size - inter
                val score = if (union > 0) inter.toDouble() / union.toDouble() else 0.0
                jaccard[i][j] = score
                jaccard[j][i] = score
            }
        }

        // Выбираем пару наиболее «далёких» по Жаккару учеников как начальные центры 2 кластеров
        var seedA = 0
        var seedB = 1
        var minJ = Double.POSITIVE_INFINITY
        var bestActivitySum = -1
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val sim = jaccard[i][j]
                val actSum = sets[i].size + sets[j].size
                if (sim < minJ - 1e-9 || (abs(sim - minJ) <= 1e-9 && actSum > bestActivitySum)) {
                    minJ = sim
                    bestActivitySum = actSum
                    seedA = i
                    seedB = j
                }
            }
        }

        if (minJ >= 0.45) {
            return allStudents.associateWith { 0 }
        }

        val cluster = IntArray(n) { i ->
            when {
                i == seedA -> 0
                i == seedB -> 1
                jaccard[i][seedA] >= jaccard[i][seedB] -> 0
                else -> 1
            }
        }

        // Итеративное уточнение кластеров по среднему внутрикластерному Жаккару
        for (iter in 0 until 15) {
            var changed = false
            for (i in 0 until n) {
                var sum0 = 0.0
                var cnt0 = 0
                var sum1 = 0.0
                var cnt1 = 0
                for (j in 0 until n) {
                    if (j == i) continue
                    if (cluster[j] == 0) {
                        sum0 += jaccard[i][j]
                        cnt0++
                    } else {
                        sum1 += jaccard[i][j]
                        cnt1++
                    }
                }
                val avg0 = if (cnt0 > 0) sum0 / cnt0 else 0.0
                val avg1 = if (cnt1 > 0) sum1 / cnt1 else 0.0
                val target = if (avg0 >= avg1) 0 else 1
                if (target != cluster[i]) {
                    val ownCount = if (cluster[i] == 0) cnt0 + 1 else cnt1 + 1
                    if (ownCount > 1) {
                        cluster[i] = target
                        changed = true
                    }
                }
            }
            if (!changed) break
        }

        val c0 = (0 until n).filter { cluster[it] == 0 }
        val c1 = (0 until n).filter { cluster[it] == 1 }
        if (c0.size < 4 || c1.size < 4) {
            return allStudents.associateWith { 0 }
        }

        fun meanIntra(indices: List<Int>): Double {
            var sum = 0.0
            var pairs = 0
            for (a in 0 until indices.size) {
                for (b in a + 1 until indices.size) {
                    sum += jaccard[indices[a]][indices[b]]
                    pairs++
                }
            }
            return if (pairs > 0) sum / pairs else 0.0
        }

        var interSum = 0.0
        var interPairs = 0
        for (a in c0) {
            for (b in c1) {
                interSum += jaccard[a][b]
                interPairs++
            }
        }
        val interMean = if (interPairs > 0) interSum / interPairs else 1.0
        val intra0 = meanIntra(c0)
        val intra1 = meanIntra(c1)

        if (interMean < 0.20 && intra0 >= 0.45 && intra1 >= 0.45) {
            // Детерминированная нумерация подгрупп: кластер с минимальным лексикографическим ключом получает 0
            val flip = active[c1.first()] < active[c0.first()]
            val result = LinkedHashMap<String, Int>(allStudents.size * 2)
            for (s in allStudents) result[s] = 0
            for (idx in c0) result[active[idx]] = if (flip) 1 else 0
            for (idx in c1) result[active[idx]] = if (flip) 0 else 1
            return result
        }

        return allStudents.associateWith { 0 }
    }

    // ==================== NEXT-GEN FEATURE 3: Pending Debt Matching (Досдачи контрольных) ====================

    /**
     * Обнаруживает открытые и закрытые «долги» по контрольным работам (`weight >= 2`):
     * - Если в день `missedDate` >= 55% подгруппы ученика получили скачок с доминирующим весом `w >= 2`,
     *   а у данного ученика `Δ == 0` и его средний балл далёк от целого (`> 0.15` от `{2, 3, 4, 5}`),
     *   фиксируется открытый долг `(studentKey, subjectKey, w, missedDate)`.
     * - Если в течение `1..14` дней у ученика происходит одиночный скачок (остальная подгруппа плоская),
     *   долг помечается закрытым (`resolvedDate = makeUpDate`), что позволяет усилить гипотезу `w = debt.weight`
     *   и пометить переход как `"Досдача КР"`.
     */
    fun detectPendingDebts(
        snapshots: List<ClassmateRatingSnapshot>,
        subgroupByStudent: Map<String, Int> = emptyMap(),
        cohortSignals: Map<String, CohortDaySignal> = emptyMap(),
        cohortSignalsBySubgroup: Map<Int, Map<String, CohortDaySignal>> = emptyMap(),
        userWeightsByDate: Map<String, List<Int>> = emptyMap(),
        userStudentKey: String? = null,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        maxMakeUpWindowDays: Int = 14
    ): List<PendingWorkDebt> {
        if (snapshots.size < 2) return emptyList()
        val ordered = snapshots
            .filter { it.dateIso.length == 10 }
            .associateBy { it.dateIso }
            .values
            .sortedBy { it.dateIso }
        if (ordered.size < 2) return emptyList()

        val subjectKey = normalizeSubjectKey(ordered.first().subjectKey)
        val effectiveCohort = if (cohortSignals.isEmpty() && cohortSignalsBySubgroup.isEmpty()) {
            inferCohortSignalsForSubject(ordered, priorWeightEstimate = 0, maxGapDays = maxGapDays)
        } else {
            cohortSignals
        }

        val openByStudent = LinkedHashMap<String, MutableList<PendingWorkDebt>>()
        val resolvedDebts = mutableListOf<PendingWorkDebt>()
        val userSubgroup = userStudentKey?.let { subgroupByStudent[it] ?: 0 }

        for (i in 1 until ordered.size) {
            val prev = ordered[i - 1]
            val curr = ordered[i]
            val gap = daysBetweenIso(prev.dateIso, curr.dateIso)
            if (gap !in 1..maxGapDays.coerceAtLeast(1)) continue

            val prevByKey = HashMap<String, Double>(prev.entries.size * 2)
            for (e in prev.entries) {
                if (e.averageMark.isFinite() && e.averageMark >= 1.95 && e.averageMark <= 5.05) {
                    prevByKey[studentKey(e)] = round2(e.averageMark)
                }
            }

            // Группируем учеников по подгруппам
            val membersBySubgroup = LinkedHashMap<Int, MutableList<Triple<String, Double, Double>>>()
            for (e in curr.entries) {
                if (!e.averageMark.isFinite() || e.averageMark < 1.95 || e.averageMark > 5.05) continue
                val key = studentKey(e)
                val pAvg = prevByKey[key] ?: continue
                val cAvg = round2(e.averageMark)
                val sg = subgroupByStudent[key] ?: 0
                membersBySubgroup.getOrPut(sg) { mutableListOf() }.add(Triple(key, pAvg, cAvg))
            }

            for ((sg, members) in membersBySubgroup) {
                if (members.size < 4) continue
                val changed = members.filter { abs(it.third - it.second) >= DELTA_EPS }
                val flat = members.filter { abs(it.third - it.second) < DELTA_EPS }
                val frac = changed.size.toDouble() / members.size.toDouble()

                val sgSig = cohortSignalsBySubgroup[sg]?.get(curr.dateIso)
                    ?: effectiveCohort[curr.dateIso]
                val userMaxW = if (userSubgroup == null || userSubgroup == sg) {
                    val exact = userWeightsByDate[curr.dateIso].orEmpty()
                    val near = if (exact.isNotEmpty()) exact else {
                        shiftIsoDate(curr.dateIso, -1)?.let { userWeightsByDate[it] }.orEmpty()
                    }
                    near.maxOrNull() ?: 0
                } else {
                    0
                }
                val dayWeight = when {
                    (sgSig?.dominantWeight ?: 0) >= 2 -> sgSig!!.dominantWeight
                    userMaxW >= 2 -> userMaxW
                    else -> 0
                }

                // 1) Массовый скачок подгруппы (>= 55%) на контрольную веса >= 2 -> открываем долги для плоских учеников
                if (frac >= 0.55 && dayWeight >= 2) {
                    for ((sKey, _, cAvg) in flat) {
                        val distToInt = minOf(
                            abs(cAvg - 2.0),
                            abs(cAvg - 3.0),
                            abs(cAvg - 4.0),
                            abs(cAvg - 5.0)
                        )
                        if (distToInt > 0.15) {
                            val list = openByStudent.getOrPut(sKey) { mutableListOf() }
                            if (list.none { it.missedDate == curr.dateIso }) {
                                list.add(
                                    PendingWorkDebt(
                                        studentKey = sKey,
                                        subjectKey = subjectKey,
                                        weight = dayWeight,
                                        missedDate = curr.dateIso,
                                        resolvedDate = null
                                    )
                                )
                            }
                        }
                    }
                    continue
                }

                // 2) Одиночный скачок (остальная подгруппа плоская) -> проверяем закрытие долга в окне 1..14 дней
                val maxSoloCount = maxOf(1, (members.size * 0.20).toInt())
                if (changed.isNotEmpty() && changed.size <= maxSoloCount && frac <= 0.25) {
                    for ((sKey, _, _) in changed) {
                        val openList = openByStudent[sKey] ?: continue
                        val matchIdx = openList.indexOfFirst { debt ->
                            val dt = daysBetweenIso(debt.missedDate, curr.dateIso)
                            dt in 1..maxMakeUpWindowDays
                        }
                        if (matchIdx >= 0) {
                            val debt = openList.removeAt(matchIdx)
                            resolvedDebts.add(debt.copy(resolvedDate = curr.dateIso))
                        }
                    }
                }
            }
        }

        val all = ArrayList<PendingWorkDebt>(resolvedDebts.size + 8)
        all.addAll(resolvedDebts)
        openByStudent.values.forEach { all.addAll(it) }
        return all.sortedWith(compareBy<PendingWorkDebt> { it.missedDate }.thenBy { it.studentKey })
    }

    // ==================== NEXT-GEN FEATURE 5B: Forward/Backward Cascade for Manual Anchors ====================

    /**
     * Выполняет прямой и обратный проход по решётке `(N, S)` внутри непрерывного сегмента,
     * если в сегменте есть хотя бы один ручной якорь [ManualMarkAnchor], чтобы распространить
     * суженное множество допустимых состояний `(N, S)` как вперёд (на следующие дни),
     * так и назад (на предыдущие дни).
     */
    private fun computeAnchoredCascadeForSegment(
        segmentPoints: List<DatedRatingPoint>,
        anchorsByDate: Map<String, ManualMarkAnchor>,
        roundingMode: AverageRoundingMode,
        maxN: Int = 65
    ): Map<String, Set<Pair<Int, Int>>> {
        if (segmentPoints.size < 2 || anchorsByDate.isEmpty()) return emptyMap()
        if (segmentPoints.none { anchorsByDate.containsKey(it.dateIso) }) return emptyMap()

        val k = segmentPoints.size
        val fwd = Array<MutableSet<Pair<Int, Int>>>(k) { LinkedHashSet() }
        val stepEdges = Array<MutableMap<Pair<Int, Int>, MutableSet<Pair<Int, Int>>>>(k) { HashMap() }

        val initPairs = findRationalLatticePairs(segmentPoints[0].averageMark, 1..maxN, roundingMode)
        fwd[0].addAll(initPairs)
        if (fwd[0].isEmpty()) return emptyMap()

        for (t in 1 until k) {
            val prevAvg = segmentPoints[t - 1].averageMark
            val currAvg = segmentPoints[t].averageMark
            val currDate = segmentPoints[t].dateIso
            val anchor = anchorsByDate[currDate]
            val edges = stepEdges[t]

            fun addEdge(from: Pair<Int, Int>, to: Pair<Int, Int>) {
                fwd[t].add(to)
                edges.getOrPut(from) { HashSet() }.add(to)
            }

            if (anchor != null) {
                val dW = anchor.weight
                val dS = anchor.markValue * anchor.weight
                for (st in fwd[t - 1]) {
                    val n2 = st.first + dW
                    if (n2 > maxN) continue
                    val s2 = st.second + dS
                    if (abs(round2Fraction(s2, n2, roundingMode) - currAvg) < 1e-6) {
                        addEdge(st, n2 to s2)
                    }
                }
                // Если пользователь ввёл якорь, который не стыкуется с предыдущими состояниями, мягко сбрасываемся
                if (fwd[t].isEmpty()) {
                    val fresh = findRationalLatticePairs(currAvg, (dW + 1)..maxN, roundingMode)
                    for (to in fresh) {
                        val n1 = to.first - dW
                        val s1 = to.second - dS
                        if (n1 >= 1 && s1 in (2 * n1)..(5 * n1) &&
                            abs(round2Fraction(s1, n1, roundingMode) - prevAvg) < 1e-6
                        ) {
                            fwd[t - 1].add(n1 to s1)
                            addEdge(n1 to s1, to)
                        }
                    }
                }
            } else if (abs(currAvg - prevAvg) < DELTA_EPS) {
                for (st in fwd[t - 1]) {
                    addEdge(st, st)
                    for (opt in singleMarkOptions) {
                        val n2 = st.first + opt.weight
                        if (n2 > maxN) continue
                        val s2 = st.second + opt.deltaSum
                        if (abs(round2Fraction(s2, n2, roundingMode) - currAvg) < 1e-6) {
                            addEdge(st, n2 to s2)
                        }
                    }
                }
            } else {
                for (st in fwd[t - 1]) {
                    for (opt in singleMarkOptions) {
                        val n2 = st.first + opt.weight
                        if (n2 > maxN) continue
                        val s2 = st.second + opt.deltaSum
                        if (abs(round2Fraction(s2, n2, roundingMode) - currAvg) < 1e-6) {
                            addEdge(st, n2 to s2)
                        }
                    }
                }
                if (fwd[t].isEmpty()) {
                    for (st in fwd[t - 1]) {
                        for (opt in twoMarkOptions) {
                            val n2 = st.first + opt.deltaWeight
                            if (n2 > maxN) continue
                            val s2 = st.second + opt.deltaSum
                            if (abs(round2Fraction(s2, n2, roundingMode) - currAvg) < 1e-6) {
                                addEdge(st, n2 to s2)
                            }
                        }
                    }
                }
            }
            if (fwd[t].isEmpty()) return emptyMap()
        }

        // Обратный проход (Backward Cascade): оставляем только состояния, ведущие к выжившим конечным состояниям
        val bwd = Array<MutableSet<Pair<Int, Int>>>(k) { LinkedHashSet() }
        bwd[k - 1].addAll(fwd[k - 1])
        for (t in k - 1 downTo 1) {
            val edges = stepEdges[t]
            val targetSet = bwd[t]
            for ((from, toSet) in edges) {
                if (toSet.any { it in targetSet }) {
                    bwd[t - 1].add(from)
                }
            }
            if (bwd[t - 1].isEmpty()) return emptyMap()
        }

        val out = LinkedHashMap<String, Set<Pair<Int, Int>>>(k * 2)
        for (t in 0 until k) {
            out[segmentPoints[t].dateIso] = bwd[t]
        }
        return out
    }

    private data class TablePairObservation(
        val period: RatingDeltaPeriod,
        val subjectKey: String,
        val beforeAvg: Double,
        val afterAvg: Double,
        val delta: Double,
        val changed: Boolean
    )

    private data class OverallConsistencyScore(
        val confirmed: Boolean,
        val contradicted: Boolean,
        val penalty: Double,
        val exactMatch: Boolean,
        val matchedN: Int?
    )

    private class MultiTableSnapshotIndex(
        val byTable: Map<Pair<RatingDeltaPeriod, String>, List<ClassmateRatingSnapshot>>,
        val subjectKeys: List<String>,
        val subjectSummaries: List<SubjectSummary>,
        val userCalendar: UserWorkWeightCalendar,
        val calibration: OverallFormulaCalibration,
        val subjectNamesByKey: Map<String, String>,
        val cohortBySubject: Map<String, Map<String, CohortDaySignal>>,
        val subgroupsBySubject: Map<String, Map<String, Int>>,
        val splitSubjects: Set<String>,
        val cohortBySubjectAndSubgroup: Map<String, Map<Int, Map<String, CohortDaySignal>>>,
        val debtsBySubject: Map<String, List<PendingWorkDebt>>,
        val makeUpDebtByKey: Map<Triple<String, String, String>, PendingWorkDebt>,
        val userStudentKey: String?,
        val manualAnchors: List<ManualMarkAnchor>,
        val currentRankOrderEntries: List<ClassmateRatingSnapshotEntry>,
        val userExactAvgOverride: Double?,
        val latestDateIso: String
    ) {
        fun tableSeries(period: RatingDeltaPeriod, subjectKey: String): List<ClassmateRatingSnapshot> =
            byTable[period to normalizeSubjectKey(subjectKey)].orEmpty()

        fun isSubjectSplit(subjectKey: String): Boolean =
            normalizeSubjectKey(subjectKey) in splitSubjects

        fun isSameSubgroupAsUser(subjectKey: String, studentKey: String): Boolean {
            val norm = normalizeSubjectKey(subjectKey)
            if (norm !in splitSubjects) return true
            val uKey = userStudentKey ?: return true
            val map = subgroupsBySubject[norm] ?: return true
            val uSg = map[uKey] ?: return true
            val sSg = map[studentKey] ?: return true
            return uSg == sSg
        }

        fun cohortSignalForStudent(subjectKey: String, studentKey: String, dateIso: String): CohortDaySignal? {
            val norm = normalizeSubjectKey(subjectKey)
            if (norm in splitSubjects) {
                val sg = subgroupsBySubject[norm]?.get(studentKey)
                if (sg != null) {
                    cohortBySubjectAndSubgroup[norm]?.get(sg)?.get(dateIso)?.let { return it }
                }
            }
            return cohortBySubject[norm]?.get(dateIso)
        }

        fun userWeightsForStudent(
            subjectKey: String,
            studentKey: String,
            dateIso: String,
            toleranceDays: Int = 1
        ): List<Int> {
            if (!isSameSubgroupAsUser(subjectKey, studentKey)) return emptyList()
            return userCalendar.weightsForSubjectNearDate(subjectKey, dateIso, toleranceDays)
        }

        fun makeUpDebtFor(subjectKey: String, studentKey: String, dateIso: String): PendingWorkDebt? {
            val norm = normalizeSubjectKey(subjectKey)
            makeUpDebtByKey[Triple(norm, studentKey, dateIso)]?.let { return it }
            return null
        }

        fun manualAnchorFor(
            studentKey: String,
            subjectKey: String,
            dateIso: String,
            fallbackSubjectKeys: List<String> = emptyList()
        ): ManualMarkAnchor? {
            if (manualAnchors.isEmpty()) return null
            val norm = normalizeSubjectKey(subjectKey)
            val cleanDate = cleanIsoDate(dateIso)
            manualAnchors.firstOrNull {
                it.studentKey == studentKey &&
                    normalizeSubjectKey(it.subjectKey) == norm &&
                    cleanIsoDate(it.date) == cleanDate
            }?.let { return it }
            for (fb in fallbackSubjectKeys) {
                val fbNorm = normalizeSubjectKey(fb)
                manualAnchors.firstOrNull {
                    it.studentKey == studentKey &&
                        normalizeSubjectKey(it.subjectKey) == fbNorm &&
                        cleanIsoDate(it.date) == cleanDate
                }?.let { return it }
            }
            return null
        }

        fun manualAnchorsForStudentInTable(
            studentKey: String,
            subjectKey: String,
            allowAllFallback: Boolean = false
        ): Map<String, ManualMarkAnchor> {
            if (manualAnchors.isEmpty()) return emptyMap()
            val norm = normalizeSubjectKey(subjectKey)
            val out = LinkedHashMap<String, ManualMarkAnchor>()
            for (a in manualAnchors) {
                if (a.studentKey != studentKey) continue
                val aSubj = normalizeSubjectKey(a.subjectKey)
                if (aSubj == norm) {
                    out[cleanIsoDate(a.date)] = a
                }
            }
            if (allowAllFallback && norm != SUBJECT_KEY_ALL) {
                for (a in manualAnchors) {
                    if (a.studentKey != studentKey) continue
                    if (normalizeSubjectKey(a.subjectKey) == SUBJECT_KEY_ALL) {
                        out.putIfAbsent(cleanIsoDate(a.date), a)
                    }
                }
            }
            return out
        }

        fun userExactAvgOnDate(
            period: RatingDeltaPeriod,
            subjectKey: String,
            dateIso: String,
            reportedAvg: Double
        ): Double? {
            val rMode = calibration.roundingMode
            val reportedRounded = round2(reportedAvg, rMode)
            if (userExactAvgOverride != null &&
                userExactAvgOverride.isFinite() &&
                abs(round2(userExactAvgOverride, rMode) - reportedRounded) < 1e-6 &&
                dateIso >= latestDateIso
            ) {
                return userExactAvgOverride
            }
            if (subjectSummaries.isEmpty()) return null
            val norm = normalizeSubjectKey(subjectKey)
            if (norm != SUBJECT_KEY_ALL) {
                val subj = subjectSummaries.firstOrNull {
                    (it.subjectId > 0L && subjectKeyFor(it.subjectId) == norm) ||
                        it.subject.trim() == norm
                } ?: return null

                fun computeSubjExact(cutoffIso: String?): Double? {
                    val base = filterSubjectMarksForPeriod(subj, period, cutoffIso ?: latestDateIso)
                    val filtered = if (cutoffIso != null) {
                        base.filter { m ->
                            val d = cleanIsoDate(m.date)
                            d.isBlank() || d <= cutoffIso
                        }
                    } else {
                        base
                    }
                    if (filtered.isEmpty()) return null
                    val s = filtered.sumOf { it.effectiveValue * it.weight.coerceIn(1.0, 5.0) }
                    val w = filtered.sumOf { it.weight.coerceIn(1.0, 5.0) }
                    if (w <= 0.0) return null
                    val exact = s / w
                    val pred = if (filtered.all { abs(it.weight - round(it.weight)) < 1e-6 }) {
                        round2Fraction(round(s).toInt(), round(w).toInt(), rMode)
                    } else {
                        round2(exact, rMode)
                    }
                    return if (abs(pred - reportedRounded) < 1e-6) exact else null
                }
                return computeSubjExact(dateIso) ?: computeSubjExact(null)
            }

            // Overall exact avg from subjectSummaries
            val formula = calibration.formulaByPeriod[period] ?: calibration.formula
            fun computeOverallExact(cutoffIso: String?): Double? {
                var totalS = 0.0
                var totalW = 0.0
                val unroundedAvgs = mutableListOf<Double>()
                val roundedAvgs = mutableListOf<Double>()
                for (subj in subjectSummaries) {
                    val base = filterSubjectMarksForPeriod(subj, period, cutoffIso ?: latestDateIso)
                    val filtered = if (cutoffIso != null) {
                        base.filter { m ->
                            val d = cleanIsoDate(m.date)
                            d.isBlank() || d <= cutoffIso
                        }
                    } else {
                        base
                    }
                    if (filtered.isEmpty()) continue
                    val s = filtered.sumOf { it.effectiveValue * it.weight.coerceIn(1.0, 5.0) }
                    val w = filtered.sumOf { it.weight.coerceIn(1.0, 5.0) }
                    if (w > 0.0) {
                        totalS += s
                        totalW += w
                        unroundedAvgs.add(s / w)
                        roundedAvgs.add(round2(s / w, rMode))
                    }
                }
                if (totalW <= 0.0 || unroundedAvgs.isEmpty()) return null
                val exact = when (formula) {
                    OverallAggregationFormula.AVG_OF_SUBJECT_AVGS -> unroundedAvgs.average()
                    OverallAggregationFormula.AVG_OF_ROUNDED_SUBJECT_AVGS -> roundedAvgs.average()
                    else -> totalS / totalW
                }
                return if (abs(round2(exact, rMode) - reportedRounded) < 1e-6) exact else null
            }
            return computeOverallExact(dateIso) ?: computeOverallExact(null)
        }

        fun snapshotEntriesForDate(
            period: RatingDeltaPeriod,
            subjectKey: String,
            dateIso: String
        ): List<ClassmateRatingSnapshotEntry> {
            val series = tableSeries(period, subjectKey)
            val snap = findSnapshotAtOrNear(series, dateIso, maxBackDays = 0, maxForwardDays = 0)
            val isLatest = series.lastOrNull()?.dateIso == dateIso || dateIso == latestDateIso
            if (isLatest && currentRankOrderEntries.size >= 2) {
                return currentRankOrderEntries
            }
            return snap?.entries.orEmpty()
        }

        fun rankProbeFor(
            period: RatingDeltaPeriod,
            subjectKey: String,
            dateIso: String,
            studentKey: String,
            profileId: Long,
            displayName: String
        ): RankProbeInterval? {
            val entries = snapshotEntriesForDate(period, subjectKey, dateIso)
            if (entries.size < 2) return null
            val userEntry = entries.firstOrNull { it.isCurrentUser } ?: return null
            if (!userEntry.averageMark.isFinite() || userEntry.averageMark < 1.95) return null
            val userExact = userExactAvgOnDate(period, subjectKey, dateIso, userEntry.averageMark) ?: return null
            return computeRankProbeInterval(
                targetStudentKey = studentKey,
                snapshotEntries = entries,
                userExactAvg = userExact,
                roundingMode = calibration.roundingMode,
                targetProfileId = profileId,
                targetDisplayName = displayName
            )
        }

        fun tiedRankSwapFor(
            period: RatingDeltaPeriod,
            subjectKey: String,
            dateBefore: String,
            dateAfter: String,
            studentKey: String,
            profileId: Long,
            displayName: String
        ): Pair<Int, Boolean> {
            val beforeEntries = snapshotEntriesForDate(period, subjectKey, dateBefore)
            val afterEntries = snapshotEntriesForDate(period, subjectKey, dateAfter)
            if (beforeEntries.size < 2 || afterEntries.size < 2) return 0 to false
            val uB = beforeEntries.firstOrNull { it.isCurrentUser }
            val uA = afterEntries.firstOrNull { it.isCurrentUser }
            val uExactB = uB?.takeIf { it.averageMark >= 1.95 }?.let {
                userExactAvgOnDate(period, subjectKey, dateBefore, it.averageMark)
            }
            val uExactA = uA?.takeIf { it.averageMark >= 1.95 }?.let {
                userExactAvgOnDate(period, subjectKey, dateAfter, it.averageMark)
            }
            return detectTiedRankSwap(
                targetStudentKey = studentKey,
                beforeEntries = beforeEntries,
                afterEntries = afterEntries,
                userExactBefore = uExactB,
                userExactAfter = uExactA,
                targetProfileId = profileId,
                targetDisplayName = displayName
            )
        }

        fun findStudentPairInTable(
            period: RatingDeltaPeriod,
            subjectKey: String,
            dateBefore: String,
            dateAfter: String,
            studentKey: String,
            profileId: Long,
            displayName: String,
            maxLookupSlackDays: Int = 2
        ): TablePairObservation? {
            val series = tableSeries(period, subjectKey)
            if (series.size < 2) return null

            val afterSnap = findSnapshotAtOrNear(series, dateAfter, maxBackDays = 0, maxForwardDays = 0)
                ?: return null
            val beforeSnap = findSnapshotAtOrNear(series, dateBefore, maxBackDays = maxLookupSlackDays, maxForwardDays = 0)
                ?.takeIf { it.dateIso < afterSnap.dateIso }
                ?: return null

            val eBefore = findMatchingEntry(beforeSnap.entries, studentKey, profileId, displayName) ?: return null
            val eAfter = findMatchingEntry(afterSnap.entries, studentKey, profileId, displayName) ?: return null
            if (!eBefore.averageMark.isFinite() || eBefore.averageMark < 1.95) return null
            if (!eAfter.averageMark.isFinite() || eAfter.averageMark < 1.95) return null

            val b = round2(eBefore.averageMark)
            val a = round2(eAfter.averageMark)
            val d = round2(a - b)
            return TablePairObservation(
                period = period,
                subjectKey = normalizeSubjectKey(subjectKey),
                beforeAvg = b,
                afterAvg = a,
                delta = d,
                changed = abs(d) >= DELTA_EPS
            )
        }

        fun collectSubjectObservationsOnTransition(
            dateBefore: String,
            dateAfter: String,
            studentKey: String,
            profileId: Long,
            displayName: String,
            preferredPeriod: RatingDeltaPeriod = RatingDeltaPeriod.YEAR
        ): List<TablePairObservation> {
            val out = ArrayList<TablePairObservation>()
            for (sKey in subjectKeys) {
                val obs = findStudentPairInTable(
                    period = RatingDeltaPeriod.YEAR,
                    subjectKey = sKey,
                    dateBefore = dateBefore,
                    dateAfter = dateAfter,
                    studentKey = studentKey,
                    profileId = profileId,
                    displayName = displayName
                ) ?: if (preferredPeriod != RatingDeltaPeriod.YEAR) {
                    findStudentPairInTable(
                        period = preferredPeriod,
                        subjectKey = sKey,
                        dateBefore = dateBefore,
                        dateAfter = dateAfter,
                        studentKey = studentKey,
                        profileId = profileId,
                        displayName = displayName
                    )
                } else {
                    null
                }
                if (obs != null) out.add(obs)
            }
            return out
        }

        fun collectOverallObservationsOnTransition(
            dateBefore: String,
            dateAfter: String,
            studentKey: String,
            profileId: Long,
            displayName: String
        ): Map<RatingDeltaPeriod, TablePairObservation> {
            val map = LinkedHashMap<RatingDeltaPeriod, TablePairObservation>()
            for (p in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
                val obs = findStudentPairInTable(
                    period = p,
                    subjectKey = SUBJECT_KEY_ALL,
                    dateBefore = dateBefore,
                    dateAfter = dateAfter,
                    studentKey = studentKey,
                    profileId = profileId,
                    displayName = displayName
                )
                if (obs != null) map[p] = obs
            }
            return map
        }

        fun subjectDisplayName(subjectKey: String): String {
            val canonical = canonicalSubjectToken(subjectKey)
            val raw = subjectNamesByKey[subjectKey]
                ?: subjectNamesByKey[canonical]
            return sanitizeSubjectDisplayName(raw, fallback = "Предмет")
        }

        fun cohortSignalFor(subjectKey: String, dateIso: String): CohortDaySignal? =
            cohortBySubject[normalizeSubjectKey(subjectKey)]?.get(dateIso)

        private fun findSnapshotAtOrNear(
            ordered: List<ClassmateRatingSnapshot>,
            targetIso: String,
            maxBackDays: Int,
            maxForwardDays: Int
        ): ClassmateRatingSnapshot? {
            if (ordered.isEmpty() || targetIso.length != 10) return null
            var lo = 0
            var hi = ordered.lastIndex
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val cmp = ordered[mid].dateIso.compareTo(targetIso)
                when {
                    cmp == 0 -> return ordered[mid]
                    cmp < 0 -> lo = mid + 1
                    else -> hi = mid - 1
                }
            }
            // hi is largest index < targetIso; lo is smallest index > targetIso
            if (maxBackDays > 0 && hi >= 0) {
                val cand = ordered[hi]
                if (daysBetweenIso(cand.dateIso, targetIso) <= maxBackDays) return cand
            }
            if (maxForwardDays > 0 && lo <= ordered.lastIndex) {
                val cand = ordered[lo]
                if (daysBetweenIso(targetIso, cand.dateIso) <= maxForwardDays) return cand
            }
            return null
        }
    }

    private fun buildMultiTableIndex(
        allSnapshots: List<ClassmateRatingSnapshot>,
        subjectSummaries: List<SubjectSummary>,
        subjectNamesById: Map<String, String>,
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double>,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        currentRankOrder: List<AcademicClassRankItem> = emptyList(),
        userExactAvgOverride: Double? = null,
        manualAnchors: List<ManualMarkAnchor>? = null
    ): MultiTableSnapshotIndex {
        val grouped = LinkedHashMap<Pair<RatingDeltaPeriod, String>, MutableList<ClassmateRatingSnapshot>>()
        val subjKeySet = LinkedHashSet<String>()
        var detectedUserKey: String? = null
        for (snap in allSnapshots) {
            val normKey = normalizeSubjectKey(snap.subjectKey)
            grouped.getOrPut(snap.period to normKey) { mutableListOf() }.add(snap)
            if (normKey != SUBJECT_KEY_ALL) {
                subjKeySet.add(normKey)
            }
            if (detectedUserKey == null) {
                snap.entries.firstOrNull { it.isCurrentUser }?.let { detectedUserKey = studentKey(it) }
            }
        }
        val currentRankEntries = currentRankOrder.map { item ->
            if (detectedUserKey == null && item.isCurrentUser) {
                detectedUserKey = studentKey(item)
            }
            ClassmateRatingSnapshotEntry(
                personId = item.personId,
                displayName = item.displayName,
                averageMark = item.averageMark,
                rankPlace = item.rankPlace,
                isCurrentUser = item.isCurrentUser,
                profileId = item.profileId
            )
        }
        val sortedByTable = grouped.mapValues { (_, list) -> list.sortedBy { it.dateIso } }

        val latestDate = allSnapshots.maxOfOrNull { it.dateIso }?.takeIf { it.length == 10 } ?: todayIso()
        val calendar = buildUserWorkWeightCalendar(subjectSummaries, latestDate)

        // Если caller не передал userOverallAvgByPeriod явно — извлекаем из последних снимков (isCurrentUser == true)
        val mergedUserOverall = LinkedHashMap<RatingDeltaPeriod, Double>(userOverallAvgByPeriod)
        for (p in RatingDeltaPeriod.entries) {
            if (!mergedUserOverall.containsKey(p)) {
                val latestOverallSnap = sortedByTable[p to SUBJECT_KEY_ALL]?.lastOrNull()
                val me = latestOverallSnap?.entries?.firstOrNull { it.isCurrentUser }
                if (me != null && me.averageMark.isFinite() && me.averageMark >= 1.95) {
                    mergedUserOverall[p] = round2(me.averageMark)
                }
            }
        }

        // Извлекаем также предметные средние пользователя из последних снимков для калибровки HALF_UP vs HALF_EVEN
        val userSubjReported = LinkedHashMap<String, Double>()
        for (sKey in subjKeySet) {
            val latestSubjSnap = sortedByTable[RatingDeltaPeriod.YEAR to sKey]?.lastOrNull()
                ?: sortedByTable[RatingDeltaPeriod.SEMESTER to sKey]?.lastOrNull()
            val me = latestSubjSnap?.entries?.firstOrNull { it.isCurrentUser }
            if (me != null && me.averageMark.isFinite() && me.averageMark >= 1.95) {
                userSubjReported[sKey] = round2(me.averageMark)
            }
        }
        val calibration = calibrateOverallFormula(
            subjectSummaries = subjectSummaries,
            userOverallAvgByPeriod = mergedUserOverall,
            todayIso = latestDate,
            userSubjectReportedAvgByKey = userSubjReported
        )

        val canonicalNames = LinkedHashMap<String, String>()
        subjectNamesById.forEach { (k, v) ->
            if (v.isNotBlank()) {
                canonicalNames[k.trim()] = v.trim()
                canonicalNames[canonicalSubjectToken(k)] = v.trim()
            }
        }
        for (s in subjectSummaries) {
            if (s.subjectId > 0L && s.subject.isNotBlank()) {
                val key = subjectKeyFor(s.subjectId)
                canonicalNames.putIfAbsent(key, s.subject.trim())
                canonicalNames.putIfAbsent(s.subjectId.toString(), s.subject.trim())
            }
        }

        val cohortBySubject = HashMap<String, Map<String, CohortDaySignal>>(subjKeySet.size * 2)
        val subgroupsBySubject = HashMap<String, Map<String, Int>>(subjKeySet.size * 2)
        val splitSubjects = HashSet<String>()
        val cohortBySubjectAndSubgroup = HashMap<String, Map<Int, Map<String, CohortDaySignal>>>(subjKeySet.size * 2)
        val debtsBySubject = HashMap<String, List<PendingWorkDebt>>(subjKeySet.size * 2)
        val makeUpDebtByKey = HashMap<Triple<String, String, String>, PendingWorkDebt>()

        for (sKey in subjKeySet) {
            val snaps = sortedByTable[RatingDeltaPeriod.YEAR to sKey]
                ?: sortedByTable[RatingDeltaPeriod.SEMESTER to sKey]
                ?: sortedByTable[RatingDeltaPeriod.MONTH to sKey]
                ?: continue
            val priorW = calendar.subjectWeightSum(sKey, RatingDeltaPeriod.YEAR)
            val signals = inferCohortSignalsForSubject(snaps, priorWeightEstimate = priorW, maxGapDays = maxGapDays)
            if (signals.isNotEmpty()) {
                cohortBySubject[sKey] = signals
            }

            // Feature 2: Auto-Subgroup Graph Discovery (Jaccard Co-Jump Clustering)
            val subgroups = discoverSubjectSubgroups(snaps, maxGapDays = maxGapDays)
            if (subgroups.isNotEmpty()) {
                subgroupsBySubject[sKey] = subgroups
            }
            val distinctGroups = subgroups.values.toSet()
            val sgSignalsMap = LinkedHashMap<Int, Map<String, CohortDaySignal>>()
            if (distinctGroups.size >= 2) {
                splitSubjects.add(sKey)
                val userSg = detectedUserKey?.let { subgroups[it] }
                for (sg in distinctGroups) {
                    val sgSnaps = snaps.map { snap ->
                        snap.copy(entries = snap.entries.filter { subgroups[studentKey(it)] == sg })
                    }
                    val sgPriorW = if (userSg == sg) priorW else 0
                    val sgSig = inferCohortSignalsForSubject(sgSnaps, priorWeightEstimate = sgPriorW, maxGapDays = maxGapDays)
                    if (sgSig.isNotEmpty()) {
                        sgSignalsMap[sg] = sgSig
                    }
                }
                if (sgSignalsMap.isNotEmpty()) {
                    cohortBySubjectAndSubgroup[sKey] = sgSignalsMap
                }
            }

            // Feature 3: Pending Debt Matching (Досдачи контрольных)
            val debts = detectPendingDebts(
                snapshots = snaps,
                subgroupByStudent = subgroups,
                cohortSignals = signals,
                cohortSignalsBySubgroup = sgSignalsMap,
                userWeightsByDate = calendar.weightsBySubjectAndDate[sKey].orEmpty(),
                userStudentKey = detectedUserKey,
                maxGapDays = maxGapDays
            )
            if (debts.isNotEmpty()) {
                debtsBySubject[sKey] = debts
                for (d in debts) {
                    val resDate = d.resolvedDate ?: continue
                    makeUpDebtByKey[Triple(sKey, d.studentKey, resDate)] = d
                }
            }
        }

        val resolvedAnchors = manualAnchors ?: synchronized(lock) { inMemoryManualAnchors }

        return MultiTableSnapshotIndex(
            byTable = sortedByTable,
            subjectKeys = subjKeySet.toList(),
            subjectSummaries = subjectSummaries,
            userCalendar = calendar,
            calibration = calibration,
            subjectNamesByKey = canonicalNames,
            cohortBySubject = cohortBySubject,
            subgroupsBySubject = subgroupsBySubject,
            splitSubjects = splitSubjects,
            cohortBySubjectAndSubgroup = cohortBySubjectAndSubgroup,
            debtsBySubject = debtsBySubject,
            makeUpDebtByKey = makeUpDebtByKey,
            userStudentKey = detectedUserKey,
            manualAnchors = resolvedAnchors,
            currentRankOrderEntries = currentRankEntries,
            userExactAvgOverride = userExactAvgOverride,
            latestDateIso = latestDate
        )
    }

    private fun evidenceNameForOverallPeriod(period: RatingDeltaPeriod): String = when (period) {
        RatingDeltaPeriod.YEAR -> EVIDENCE_OVERALL_YEAR
        RatingDeltaPeriod.SEMESTER -> EVIDENCE_OVERALL_SEMESTER
        RatingDeltaPeriod.MONTH -> EVIDENCE_OVERALL_MONTH
    }

    private fun scoreCandidateAgainstOverallTable(
        marks: List<InferredMarkPart>,
        ovObs: TablePairObservation,
        index: MultiTableSnapshotIndex,
        subjectDelta: Double? = null,
        isIsolatedChange: Boolean = true
    ): OverallConsistencyScore {
        val dS = marks.sumOf { it.mark * it.weight }
        val dW = marks.sumOf { it.weight }
        if (dW <= 0) {
            return OverallConsistencyScore(false, false, 0.0, false, null)
        }
        val mAvg = dS.toDouble() / dW.toDouble()
        val imp = when (ovObs.period) {
            RatingDeltaPeriod.MONTH -> 1.85
            RatingDeltaPeriod.SEMESTER -> 1.35
            RatingDeltaPeriod.YEAR -> 0.85
        }

        // 1) Проверка направления (знака) при изолированном изменении
        if (isIsolatedChange && ovObs.changed) {
            if (ovObs.delta > 0.0 && mAvg <= ovObs.beforeAvg - 0.05) {
                return OverallConsistencyScore(
                    confirmed = false,
                    contradicted = true,
                    penalty = 6.5 * imp,
                    exactMatch = false,
                    matchedN = null
                )
            }
            if (ovObs.delta < 0.0 && mAvg >= ovObs.beforeAvg + 0.05) {
                return OverallConsistencyScore(
                    confirmed = false,
                    contradicted = true,
                    penalty = 6.5 * imp,
                    exactMatch = false,
                    matchedN = null
                )
            }
        }

        val periodFormula = index.calibration.formulaByPeriod[ovObs.period] ?: index.calibration.formula
        val activeSubjs = index.calibration.activeSubjectsCount.takeIf { it > 0 } ?: 12
        val rMode = index.calibration.roundingMode

        // 2) Если таблица откалибрована как AVG_OF_SUBJECT_AVGS или AVG_OF_ROUNDED_SUBJECT_AVGS и есть дельта предмета
        if (isIsolatedChange &&
            (periodFormula == OverallAggregationFormula.AVG_OF_SUBJECT_AVGS ||
                periodFormula == OverallAggregationFormula.AVG_OF_ROUNDED_SUBJECT_AVGS) &&
            subjectDelta != null &&
            ovObs.period != RatingDeltaPeriod.MONTH
        ) {
            val expectedDelta = subjectDelta / activeSubjs.toDouble()
            val diff = abs(ovObs.delta - expectedDelta)
            return when {
                diff <= 0.025 -> OverallConsistencyScore(
                    confirmed = ovObs.changed,
                    contradicted = false,
                    penalty = if (ovObs.changed) -0.55 * imp else 0.0,
                    exactMatch = diff <= 0.015,
                    matchedN = null
                )
                ovObs.changed && (subjectDelta * ovObs.delta < 0.0) -> OverallConsistencyScore(
                    confirmed = false,
                    contradicted = true,
                    penalty = 5.0 * imp,
                    exactMatch = false,
                    matchedN = null
                )
                else -> OverallConsistencyScore(
                    confirmed = false,
                    contradicted = false,
                    penalty = diff * 18.0,
                    exactMatch = false,
                    matchedN = null
                )
            }
        }

        // 3) Точная проверка на рациональной решётке WEIGHTED_ALL_MARKS с учётом откалиброванного режима округления:
        //    round2((S_ov + dS) / (N_ov + dW), rMode) == ovObs.afterAvg
        val calWeight = index.userCalendar.overallWeightSum(ovObs.period)
        val centerN = when {
            calWeight > 0 -> calWeight
            else -> defaultWeightCountFor(ovObs.period)
        }
        val (minN, maxN) = when (ovObs.period) {
            RatingDeltaPeriod.MONTH -> {
                val lo = minOf(maxOf(1, (centerN * 0.30).toInt()), 5)
                val hi = maxOf((centerN * 2.3).toInt(), 30).coerceAtMost(60)
                lo to hi
            }
            RatingDeltaPeriod.SEMESTER -> {
                val lo = minOf(maxOf(3, (centerN * 0.35).toInt()), 14)
                val hi = maxOf((centerN * 2.0).toInt(), 60).coerceAtMost(120)
                lo to hi
            }
            RatingDeltaPeriod.YEAR -> {
                val lo = minOf(maxOf(8, (centerN * 0.35).toInt()), 30)
                val hi = maxOf((centerN * 2.0).toInt(), 120).coerceAtMost(240)
                lo to hi
            }
        }

        var bestExactRelDist = Double.POSITIVE_INFINITY
        var bestExactN: Int? = null
        var minResid = Double.POSITIVE_INFINITY

        for (n in minN..maxN) {
            val sInt = round(ovObs.beforeAvg * n).toInt().coerceIn(2 * n, 5 * n)
            val isLattice = abs(round2Fraction(sInt, n, rMode) - ovObs.beforeAvg) < 1e-6
            val sVal = if (isLattice) sInt.toDouble() else ovObs.beforeAvg * n.toDouble()
            val rawAfter = (sVal + dS) / (n + dW).toDouble()
            val pred = if (isLattice) round2Fraction(sInt + dS, n + dW, rMode) else round2(rawAfter, rMode)
            val resid = abs(rawAfter - ovObs.afterAvg)
            if (resid < minResid) minResid = resid
            val exact = abs(pred - ovObs.afterAvg) < 1e-6 ||
                (isLattice && rMode == AverageRoundingMode.HALF_UP && matchesRoundedAvg(sInt + dS, n + dW, ovObs.afterAvg))
            if (exact) {
                val relDist = abs(n - centerN).toDouble() / centerN.toDouble().coerceAtLeast(1.0)
                val latticeAdj = if (isLattice) 0.0 else 1.5
                val metric = relDist + latticeAdj
                if (metric < bestExactRelDist) {
                    bestExactRelDist = metric
                    bestExactN = n
                }
            }
        }

        if (bestExactN != null) {
            if (!isIsolatedChange) {
                return OverallConsistencyScore(
                    confirmed = ovObs.changed && bestExactRelDist <= 0.8,
                    contradicted = false,
                    penalty = if (ovObs.changed) -0.25 * imp + bestExactRelDist * 0.25 else 0.0,
                    exactMatch = true,
                    matchedN = bestExactN
                )
            }
            return if (ovObs.changed) {
                val penalty = -0.95 * imp + bestExactRelDist.coerceAtMost(1.8) * 0.72 * imp
                OverallConsistencyScore(
                    confirmed = bestExactRelDist <= 1.25,
                    contradicted = false,
                    penalty = penalty,
                    exactMatch = true,
                    matchedN = bestExactN
                )
            } else {
                // Overall остался плоским: кандидат допустим, если не противоречит плоскому Overall
                OverallConsistencyScore(
                    confirmed = false,
                    contradicted = false,
                    penalty = bestExactRelDist.coerceAtMost(1.5) * 0.15 * imp,
                    exactMatch = true,
                    matchedN = bestExactN
                )
            }
        }

        if (!isIsolatedChange) {
            return OverallConsistencyScore(false, false, 0.20, false, null)
        }

        // Нет точного совпадения в этой таблице Overall
        return if (minResid <= 0.014) {
            OverallConsistencyScore(
                confirmed = false,
                contradicted = false,
                penalty = 1.1 * imp + minResid * 40.0,
                exactMatch = false,
                matchedN = null
            )
        } else {
            OverallConsistencyScore(
                confirmed = false,
                contradicted = true,
                penalty = 4.2 * imp + minResid * 55.0,
                exactMatch = false,
                matchedN = null
            )
        }
    }

    private fun scoreCandidateAgainstUserWeights(
        marks: List<InferredMarkPart>,
        userWeights: List<Int>
    ): Pair<Double, Boolean> {
        if (userWeights.isEmpty()) return 0.0 to false
        val candWeights = marks.map { it.weight }.sortedDescending()
        val sortedUser = userWeights.sortedDescending()
        if (candWeights == sortedUser) {
            return -1.35 to true // Точное совпадение набора весов (например, ×2 vs ×1+×1!)
        }
        val candSum = candWeights.sum()
        val userSum = sortedUser.sum()
        if (marks.size == 1 && marks.first().weight in sortedUser) {
            return -0.65 to true
        }
        if (candSum == userSum) {
            // Сумма весов совпадает, но разбиение отличается (напр., ×2 вместо ×1+×1)
            return 0.45 to false
        }
        return 0.30 to false
    }

    private fun scoreCandidateAgainstCohortWeight(
        marks: List<InferredMarkPart>,
        cohortSignal: CohortDaySignal?
    ): Pair<Double, Boolean> {
        val domW = cohortSignal?.dominantWeight ?: 0
        if (domW <= 0) return 0.0 to false
        return if (marks.size == 1 && marks.first().weight == domW) {
            -0.85 to true
        } else if (marks.any { it.weight == domW }) {
            -0.30 to true
        } else {
            0.35 to false
        }
    }

    private fun scoreCandidateAgainstDebtMakeUp(
        marks: List<InferredMarkPart>,
        debtMakeUp: PendingWorkDebt?
    ): Pair<Double, Boolean> {
        val w = debtMakeUp?.weight ?: return 0.0 to false
        if (w < 2) return 0.0 to false
        return when {
            marks.size == 1 && marks.first().weight == w -> -1.65 to true
            marks.any { it.weight == w } -> -0.80 to true
            else -> 0.55 to false
        }
    }

    private data class CandidatePoolResult(
        val candidates: List<InferredMarkCandidate>,
        val rankProbeEliminatedAny: Boolean = false,
        val anchorCascadeEliminatedAny: Boolean = false
    )

    /**
     * Генерирует пул правдоподобных кандидатов (1 оценка и при необходимости 2 оценки)
     * для перехода `beforeAvg -> afterAvg` в одной таблице с учётом:
     * - откалиброванного режима округления (`HALF_UP` / `HALF_EVEN`),
     * - зонда порядка позиций в рейтинге (`beforeProbe` / `afterProbe`),
     * - каскада ограничений `(N, S)` от ручных якорей (`allowedPriorStates` / `allowedAfterStates`).
     */
    private fun generateCandidatesForTableTransition(
        beforeAvg: Double,
        afterAvg: Double,
        period: RatingDeltaPeriod,
        anchorN: Int,
        includeTwoMarkCandidates: Boolean,
        minNOverride: Int? = null,
        maxNOverride: Int? = null,
        roundingMode: AverageRoundingMode = AverageRoundingMode.HALF_UP,
        beforeProbe: RankProbeInterval? = null,
        afterProbe: RankProbeInterval? = null,
        allowedPriorStates: Set<Pair<Int, Int>>? = null,
        allowedAfterStates: Set<Pair<Int, Int>>? = null
    ): CandidatePoolResult {
        val roundedBefore = round2(beforeAvg, roundingMode)
        val roundedAfter = round2(afterAvg, roundingMode)
        val rawDelta = roundedAfter - roundedBefore
        if (abs(rawDelta) < DELTA_EPS) return CandidatePoolResult(emptyList())

        val periodRange = weightRangeFor(period)
        val centerN = anchorN.takeIf { it > 0 } ?: defaultWeightCountFor(period)
        val minN = minNOverride ?: minOf(maxOf(1, (centerN * 0.40).toInt()), periodRange.first).coerceAtLeast(1)
        val maxN = maxNOverride ?: maxOf((centerN * 1.75).toInt(), periodRange.last).coerceAtMost(240)
        val isIncrease = rawDelta > 0.0

        val hasProbe = (beforeProbe?.tightenedByUser == true) || (afterProbe?.tightenedByUser == true)
        val hasCascade = !allowedPriorStates.isNullOrEmpty() && !allowedAfterStates.isNullOrEmpty()

        val priorSum = DoubleArray(maxN + 1)
        val priorIntS = IntArray(maxN + 1) { -1 }
        val isLatticePrior = BooleanArray(maxN + 1)
        for (n in minN..maxN) {
            val sMin = maxOf(2 * n, floor((roundedBefore - 0.006) * n).toInt())
            val sMax = minOf(5 * n, ceil((roundedBefore + 0.006) * n).toInt())
            var matchedS = -1
            var bestResid = Double.POSITIVE_INFINITY
            for (s in sMin..sMax) {
                if (abs(round2Fraction(s, n, roundingMode) - roundedBefore) < 1e-6) {
                    val r = abs(s.toDouble() / n.toDouble() - roundedBefore)
                    if (r < bestResid) {
                        bestResid = r
                        matchedS = s
                    }
                }
            }
            if (matchedS >= 0) {
                priorSum[n] = matchedS.toDouble()
                priorIntS[n] = matchedS
                isLatticePrior[n] = true
            } else {
                priorSum[n] = roundedBefore * n.toDouble()
                isLatticePrior[n] = false
            }
        }

        val unfilteredCandidates = ArrayList<InferredMarkCandidate>()
        val probeFilteredCandidates = ArrayList<InferredMarkCandidate>()
        val cascadeFilteredCandidates = ArrayList<InferredMarkCandidate>()
        var hasExactSingle = false
        var probeRejectedAnyExact = false
        var cascadeRejectedAnyExact = false

        fun passesProbe(nBefore: Int, sBefore: Double, nAfter: Int, sAfter: Double): Boolean {
            if (beforeProbe?.tightenedByUser == true) {
                if (!beforeProbe.contains(sBefore / nBefore.toDouble())) return false
            }
            if (afterProbe?.tightenedByUser == true) {
                if (!afterProbe.contains(sAfter / nAfter.toDouble())) return false
            }
            return true
        }

        fun passesCascade(nBefore: Int, sBeforeInt: Int, nAfter: Int, sAfterInt: Int): Boolean {
            if (!hasCascade) return true
            if (sBeforeInt < 0) return false
            return (nBefore to sBeforeInt) in allowedPriorStates!! &&
                (nAfter to sAfterInt) in allowedAfterStates!!
        }

        // 1-mark candidates (w = 1..3)
        for (mark in 5 downTo 2) {
            if (isIncrease && mark <= roundedBefore + 1e-6) continue
            if (!isIncrease && mark >= roundedBefore - 1e-6) continue
            for (weight in 1..3) {
                var bestExactUnfiltered: InferredMarkCandidate? = null
                var bestExactProbe: InferredMarkCandidate? = null
                var bestExactCascade: InferredMarkCandidate? = null
                var bestApprox: InferredMarkCandidate? = null
                for (n in minN..maxN) {
                    val rawPred = (priorSum[n] + mark * weight) / (n + weight).toDouble()
                    val predRound2 = if (isLatticePrior[n]) {
                        round2Fraction(priorIntS[n] + mark * weight, n + weight, roundingMode)
                    } else {
                        round2(rawPred, roundingMode)
                    }
                    val residual = abs(rawPred - roundedAfter)
                    val relNDist = abs(n - centerN).toDouble() / centerN.toDouble().coerceAtLeast(1.0)
                    val weightPenalty = (weight - 1) * 0.12
                    val latticeBonus = if (isLatticePrior[n]) -0.05 else 0.0
                    val score = relNDist + weightPenalty + latticeBonus + residual * 12.0
                    val part = InferredMarkPart(mark, weight)
                    val isExact = abs(predRound2 - roundedAfter) < 1e-6
                    val cand = InferredMarkCandidate(
                        marks = listOf(part),
                        label = part.formatted,
                        estimatedPriorWeight = n,
                        predictedAfterAvg = predRound2,
                        residual = residual,
                        isExactRound2Match = isExact,
                        score = score
                    )
                    if (isExact) {
                        if (bestExactUnfiltered == null || cand.score < bestExactUnfiltered.score) {
                            bestExactUnfiltered = cand
                        }
                        val okProbe = !hasProbe || passesProbe(n, priorSum[n], n + weight, priorSum[n] + mark * weight)
                        if (hasProbe && !okProbe) probeRejectedAnyExact = true
                        if (okProbe) {
                            if (bestExactProbe == null || cand.score < bestExactProbe.score) {
                                bestExactProbe = cand
                            }
                            val okCasc = passesCascade(n, priorIntS[n], n + weight, priorIntS[n] + mark * weight)
                            if (hasCascade && !okCasc) cascadeRejectedAnyExact = true
                            if (okCasc && (bestExactCascade == null || cand.score < bestExactCascade.score)) {
                                bestExactCascade = cand
                            }
                        }
                    } else {
                        val approx = cand.copy(score = score + residual * 70.0 + 1.5)
                        if (bestApprox == null || approx.score < bestApprox.score) bestApprox = approx
                    }
                }
                if (bestExactUnfiltered != null) {
                    hasExactSingle = true
                    unfilteredCandidates.add(bestExactUnfiltered)
                    if (bestExactProbe != null) probeFilteredCandidates.add(bestExactProbe)
                    if (bestExactCascade != null) cascadeFilteredCandidates.add(bestExactCascade)
                } else if (bestApprox != null && bestApprox.residual <= 0.025) {
                    unfilteredCandidates.add(bestApprox)
                }
            }
        }

        // 2-mark candidates
        if (!hasExactSingle || includeTwoMarkCandidates) {
            for (m1 in 5 downTo 2) {
                for (w1 in 1..3) {
                    for (m2 in m1 downTo 2) {
                        for (w2 in 1..3) {
                            if (m2 == m1 && w2 > w1) continue
                            val totalW = w1 + w2
                            val addedSum = m1 * w1 + m2 * w2
                            val addedAvg = addedSum.toDouble() / totalW.toDouble()
                            if (isIncrease && addedAvg <= roundedBefore + 1e-6) continue
                            if (!isIncrease && addedAvg >= roundedBefore - 1e-6) continue

                            var bestExactUnfiltered: InferredMarkCandidate? = null
                            var bestExactProbe: InferredMarkCandidate? = null
                            var bestExactCascade: InferredMarkCandidate? = null
                            for (n in minN..maxN) {
                                val rawPred = (priorSum[n] + addedSum) / (n + totalW).toDouble()
                                val predRound2 = if (isLatticePrior[n]) {
                                    round2Fraction(priorIntS[n] + addedSum, n + totalW, roundingMode)
                                } else {
                                    round2(rawPred, roundingMode)
                                }
                                if (abs(predRound2 - roundedAfter) >= 1e-6) continue
                                val residual = abs(rawPred - roundedAfter)
                                val relNDist = abs(n - centerN).toDouble() / centerN.toDouble().coerceAtLeast(1.0)
                                val weightPenalty = 0.28 + (totalW - 2) * 0.10
                                val latticeBonus = if (isLatticePrior[n]) -0.05 else 0.0
                                val coherencePenalty = when {
                                    isIncrease && (m1 < roundedBefore || m2 < roundedBefore) -> 0.22
                                    !isIncrease && (m1 > roundedBefore || m2 > roundedBefore) -> 0.22
                                    else -> 0.0
                                }
                                val score = relNDist + weightPenalty + latticeBonus + coherencePenalty + residual * 12.0
                                val p1 = InferredMarkPart(m1, w1)
                                val p2 = InferredMarkPart(m2, w2)
                                val cand = InferredMarkCandidate(
                                    marks = listOf(p1, p2),
                                    label = "${p1.formatted} + ${p2.formatted}",
                                    estimatedPriorWeight = n,
                                    predictedAfterAvg = predRound2,
                                    residual = residual,
                                    isExactRound2Match = true,
                                    score = score
                                )
                                if (bestExactUnfiltered == null || cand.score < bestExactUnfiltered.score) {
                                    bestExactUnfiltered = cand
                                }
                                val okProbe = !hasProbe || passesProbe(n, priorSum[n], n + totalW, priorSum[n] + addedSum)
                                if (hasProbe && !okProbe) probeRejectedAnyExact = true
                                if (okProbe) {
                                    if (bestExactProbe == null || cand.score < bestExactProbe.score) {
                                        bestExactProbe = cand
                                    }
                                    val okCasc = passesCascade(n, priorIntS[n], n + totalW, priorIntS[n] + addedSum)
                                    if (hasCascade && !okCasc) cascadeRejectedAnyExact = true
                                    if (okCasc && (bestExactCascade == null || cand.score < bestExactCascade.score)) {
                                        bestExactCascade = cand
                                    }
                                }
                            }
                            if (bestExactUnfiltered != null) {
                                unfilteredCandidates.add(bestExactUnfiltered)
                                if (bestExactProbe != null) probeFilteredCandidates.add(bestExactProbe)
                                if (bestExactCascade != null) cascadeFilteredCandidates.add(bestExactCascade)
                            }
                        }
                    }
                }
            }
        }

        val useCascade = hasCascade && cascadeFilteredCandidates.isNotEmpty()
        val useProbe = hasProbe && probeFilteredCandidates.isNotEmpty()
        val finalList = when {
            useCascade -> cascadeFilteredCandidates
            useProbe -> probeFilteredCandidates
            else -> unfilteredCandidates
        }
        val probeEliminated = useProbe && (
            probeFilteredCandidates.size < unfilteredCandidates.count { it.isExactRound2Match } ||
                probeRejectedAnyExact
            )
        val cascadeEliminated = useCascade && (
            cascadeFilteredCandidates.size < probeFilteredCandidates.size ||
                cascadeRejectedAnyExact
            )
        return CandidatePoolResult(
            candidates = finalList,
            rankProbeEliminatedAny = probeEliminated,
            anchorCascadeEliminatedAny = cascadeEliminated
        )
    }

    /**
     * Генерирует нейтральные 1-оценочные кандидаты, сохраняющие средний балл предмета плоским (`a -> a`),
     * для подтверждения через таблицы Overall (MONTH / SEMESTER / YEAR) или rank-swap.
     */
    private fun generateNeutralCandidatesForFlatSubject(
        flatAvg: Double,
        anchorN: Int,
        roundingMode: AverageRoundingMode = AverageRoundingMode.HALF_UP,
        swapDirection: Int = 0
    ): List<InferredMarkCandidate> {
        val rounded = round2(flatAvg, roundingMode)
        val centerN = anchorN.takeIf { it > 0 } ?: 12
        val minN = maxOf(2, (centerN * 0.45).toInt())
        val maxN = minOf(120, maxOf((centerN * 1.75).toInt(), 24))
        val out = ArrayList<InferredMarkCandidate>()

        for (mark in 5 downTo 2) {
            if (swapDirection > 0 && mark <= rounded + 1e-6) continue
            if (swapDirection < 0 && mark >= rounded - 1e-6) continue
            for (weight in 1..3) {
                var best: InferredMarkCandidate? = null
                for (n in minN..maxN) {
                    val sInt = round(rounded * n).toInt().coerceIn(2 * n, 5 * n)
                    if (abs(round2Fraction(sInt, n, roundingMode) - rounded) >= 1e-6) continue
                    val rawBefore = sInt.toDouble() / n.toDouble()
                    val rawAfter = (sInt + mark * weight).toDouble() / (n + weight).toDouble()
                    val pred = round2Fraction(sInt + mark * weight, n + weight, roundingMode)
                    if (abs(pred - rounded) >= 1e-6) continue
                    if (swapDirection > 0 && rawAfter <= rawBefore + 1e-9) continue
                    if (swapDirection < 0 && rawAfter >= rawBefore - 1e-9) continue
                    val relDist = abs(n - centerN).toDouble() / centerN.toDouble().coerceAtLeast(1.0)
                    val score = relDist + (weight - 1) * 0.14 + abs(rawAfter - rounded) * 10.0
                    val part = InferredMarkPart(mark, weight)
                    val cand = InferredMarkCandidate(
                        marks = listOf(part),
                        label = part.formatted,
                        estimatedPriorWeight = n,
                        predictedAfterAvg = pred,
                        residual = abs(rawAfter - rounded),
                        isExactRound2Match = true,
                        score = score
                    )
                    if (best == null || cand.score < best.score) best = cand
                }
                if (best != null) out.add(best)
            }
        }
        return out
    }

    /**
     * Главная функция многотабличной кросс-проверки для одного перехода `dateBefore -> dateAfter`
     * конкретного ученика в режиме Общего рейтинга (`SUBJECT_KEY_ALL`) или Предмета (`SUBJ_<id>`).
     */
    private fun crossCheckStudentTransition(
        index: MultiTableSnapshotIndex,
        viewPeriod: RatingDeltaPeriod,
        viewSubjectKey: String,
        dateBefore: String,
        dateAfter: String,
        beforeAvg: Double,
        afterAvg: Double,
        studentKey: String,
        profileId: Long,
        displayName: String,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        allowedPriorStates: Set<Pair<Int, Int>>? = null,
        allowedAfterStates: Set<Pair<Int, Int>>? = null
    ): InferredRatingDeltaResult {
        val normViewKey = normalizeSubjectKey(viewSubjectKey)
        val rMode = index.calibration.roundingMode
        val roundedBefore = if (beforeAvg.isFinite() && beforeAvg > 0.0) round2(beforeAvg, rMode) else 0.0
        val roundedAfter = if (afterAvg.isFinite() && afterAvg > 0.0) round2(afterAvg, rMode) else 0.0
        val gapDays = daysBetweenIso(dateBefore, dateAfter)

        if (gapDays > maxGapDays) {
            return InferredRatingDeltaResult(
                hasChange = false,
                beforeAvg = roundedBefore,
                afterAvg = roundedAfter,
                delta = 0.0,
                period = viewPeriod,
                candidates = emptyList(),
                includesUnwrittenWorkHint = false,
                unwrittenWorkNote = null,
                disclaimer = GENERAL_DISCLAIMER,
                evidenceTables = emptyList(),
                attributedSubjects = emptyList(),
                gapDays = gapDays,
                isCrossChecked = true
            )
        }

        val overallObsByPeriod = index.collectOverallObservationsOnTransition(
            dateBefore = dateBefore,
            dateAfter = dateAfter,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName
        )
        val subjectObsList = index.collectSubjectObservationsOnTransition(
            dateBefore = dateBefore,
            dateAfter = dateAfter,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName,
            preferredPeriod = viewPeriod
        )
        val changedSubjects = subjectObsList.filter { it.changed }
        val delta = round2(roundedAfter - roundedBefore)

        // Feature 5: Проверяем наличие прямого ручного якоря (ManualMarkAnchor) на dateAfter
        val anchorFallbacks = when {
            normViewKey == SUBJECT_KEY_ALL && changedSubjects.size == 1 -> listOf(changedSubjects.first().subjectKey)
            normViewKey != SUBJECT_KEY_ALL && changedSubjects.none { it.subjectKey != normViewKey } -> listOf(SUBJECT_KEY_ALL)
            else -> emptyList()
        }
        val directAnchor = index.manualAnchorFor(
            studentKey = studentKey,
            subjectKey = normViewKey,
            dateIso = dateAfter,
            fallbackSubjectKeys = anchorFallbacks
        )
        if (directAnchor != null) {
            val part = InferredMarkPart(directAnchor.markValue, directAnchor.weight)
            val attributedKey = when {
                normViewKey != SUBJECT_KEY_ALL -> normViewKey
                changedSubjects.size == 1 -> changedSubjects.first().subjectKey
                normalizeSubjectKey(directAnchor.subjectKey) != SUBJECT_KEY_ALL -> normalizeSubjectKey(directAnchor.subjectKey)
                else -> null
            }
            val attributedName = attributedKey?.let { index.subjectDisplayName(it) }
            val estPriorW = allowedPriorStates?.minByOrNull { abs(it.first - defaultSubjectWeightCountFor(viewPeriod)) }?.first
                ?: index.userCalendar.subjectWeightSum(attributedKey ?: normViewKey, viewPeriod)
                    .takeIf { it > 0 }
                ?: defaultSubjectWeightCountFor(viewPeriod)
            val evidence = buildList {
                add(EVIDENCE_MANUAL_ANCHOR)
                if (attributedKey != null) add(EVIDENCE_SUBJECT)
                overallObsByPeriod.values.filter { it.changed }.forEach {
                    add(evidenceNameForOverallPeriod(it.period))
                }
            }.distinct()
            val pinnedCandidate = InferredMarkCandidate(
                marks = listOf(part),
                label = part.formatted,
                estimatedPriorWeight = estPriorW,
                predictedAfterAvg = roundedAfter,
                residual = 0.0,
                isExactRound2Match = true,
                score = -10.0,
                evidenceTables = evidence,
                attributedSubjectKey = attributedKey,
                attributedSubjectName = attributedName,
                multiTableConfidence = 1.0
            )
            return InferredRatingDeltaResult(
                hasChange = true,
                beforeAvg = roundedBefore,
                afterAvg = roundedAfter,
                delta = delta,
                period = viewPeriod,
                candidates = listOf(pinnedCandidate),
                includesUnwrittenWorkHint = false,
                unwrittenWorkNote = null,
                disclaimer = GENERAL_DISCLAIMER,
                evidenceTables = evidence,
                attributedSubjects = attributedName?.let { listOf(it) }.orEmpty(),
                gapDays = gapDays,
                isCrossChecked = true,
                hasManualAnchor = true,
                manualAnchor = directAnchor
            )
        }

        // ================= РЕЖИМ 1: ОБЩИЙ РЕЙТИНГ (YEAR / SEMESTER / MONTH) =================
        if (normViewKey == SUBJECT_KEY_ALL) {
            if (abs(delta) < DELTA_EPS) {
                return InferredRatingDeltaResult(
                    hasChange = false,
                    beforeAvg = roundedBefore,
                    afterAvg = roundedAfter,
                    delta = 0.0,
                    period = viewPeriod,
                    candidates = emptyList(),
                    includesUnwrittenWorkHint = false,
                    unwrittenWorkNote = null,
                    disclaimer = GENERAL_DISCLAIMER,
                    gapDays = gapDays,
                    isCrossChecked = true
                )
            }

            // Случай 1А: Изменился ровно 1 сохранённый предмет -> атрибутируем ему и пересекаем с Overall Y/S/M!
            if (changedSubjects.size == 1) {
                val subjObs = changedSubjects.first()
                val subjName = index.subjectDisplayName(subjObs.subjectKey)
                val isSubjSplit = index.isSubjectSplit(subjObs.subjectKey)
                val userWeights = index.userWeightsForStudent(subjObs.subjectKey, studentKey, dateAfter, toleranceDays = 1)
                val subjAnchorN = index.userCalendar.subjectWeightSum(subjObs.subjectKey, RatingDeltaPeriod.YEAR)
                    .takeIf { it > 0 } ?: defaultSubjectWeightCountFor(RatingDeltaPeriod.YEAR)
                val cohortSig = index.cohortSignalForStudent(subjObs.subjectKey, studentKey, dateAfter)
                val debtMakeUp = index.makeUpDebtFor(subjObs.subjectKey, studentKey, dateAfter)
                val beforeProbe = index.rankProbeFor(RatingDeltaPeriod.YEAR, subjObs.subjectKey, dateBefore, studentKey, profileId, displayName)
                val afterProbe = index.rankProbeFor(RatingDeltaPeriod.YEAR, subjObs.subjectKey, dateAfter, studentKey, profileId, displayName)

                val poolRes = generateCandidatesForTableTransition(
                    beforeAvg = subjObs.beforeAvg,
                    afterAvg = subjObs.afterAvg,
                    period = RatingDeltaPeriod.YEAR,
                    anchorN = subjAnchorN,
                    includeTwoMarkCandidates = userWeights.size >= 2 || true,
                    minNOverride = maxOf(1, (subjAnchorN * 0.35).toInt()),
                    maxNOverride = minOf(120, maxOf((subjAnchorN * 1.9).toInt(), 36)),
                    roundingMode = rMode,
                    beforeProbe = beforeProbe,
                    afterProbe = afterProbe,
                    allowedPriorStates = allowedPriorStates,
                    allowedAfterStates = allowedAfterStates
                )
                val rescored = rescoreCandidatesAcrossTables(
                    pool = poolRes.candidates,
                    baseEvidence = EVIDENCE_SUBJECT,
                    attributedSubjectKey = subjObs.subjectKey,
                    attributedSubjectName = subjName,
                    overallObsByPeriod = overallObsByPeriod,
                    index = index,
                    subjectDelta = subjObs.delta,
                    isIsolatedChange = true,
                    userWeights = userWeights,
                    cohortSignal = cohortSig,
                    debtMakeUp = debtMakeUp,
                    subgroupSplitApplied = isSubjSplit,
                    rankProbeTightened = poolRes.rankProbeEliminatedAny,
                    anchorCascadeApplied = poolRes.anchorCascadeEliminatedAny
                )
                val top3 = rescored.take(3)
                val topEvidence = top3.firstOrNull()?.evidenceTables ?: listOf(EVIDENCE_SUBJECT)
                val userHadWork = userWeights.isNotEmpty()
                return InferredRatingDeltaResult(
                    hasChange = true,
                    beforeAvg = roundedBefore,
                    afterAvg = roundedAfter,
                    delta = delta,
                    period = viewPeriod,
                    candidates = top3,
                    includesUnwrittenWorkHint = false,
                    unwrittenWorkNote = null,
                    disclaimer = GENERAL_DISCLAIMER,
                    evidenceTables = topEvidence,
                    attributedSubjects = listOf(subjName),
                    gapDays = gapDays,
                    isCrossChecked = true,
                    subgroupMatched = EVIDENCE_SUBGROUP in topEvidence,
                    isDebtMakeUp = EVIDENCE_DEBT_MAKEUP in topEvidence,
                    rankProbeTightened = poolRes.rankProbeEliminatedAny
                ).let { res ->
                    if (!userHadWork && index.userCalendar.activeSubjectsCount > 0) {
                        res.copy(includesUnwrittenWorkHint = true, unwrittenWorkNote = UNWRITTEN_WORK_HINT)
                    } else {
                        res
                    }
                }
            }

            // Случай 1Б: Изменилось 2+ предметов в один день -> совместная проверка суммы по всем изменённым предметам!
            if (changedSubjects.size >= 2) {
                val perSubjectTop = changedSubjects.sortedByDescending { abs(it.delta) }.take(3).map { sObs ->
                    val sName = index.subjectDisplayName(sObs.subjectKey)
                    val isSubjSplit = index.isSubjectSplit(sObs.subjectKey)
                    val uWeights = index.userWeightsForStudent(sObs.subjectKey, studentKey, dateAfter, toleranceDays = 1)
                    val sAnchor = index.userCalendar.subjectWeightSum(sObs.subjectKey, RatingDeltaPeriod.YEAR)
                        .takeIf { it > 0 } ?: defaultSubjectWeightCountFor(RatingDeltaPeriod.YEAR)
                    val cSig = index.cohortSignalForStudent(sObs.subjectKey, studentKey, dateAfter)
                    val sDebt = index.makeUpDebtFor(sObs.subjectKey, studentKey, dateAfter)
                    val sPoolRes = generateCandidatesForTableTransition(
                        beforeAvg = sObs.beforeAvg,
                        afterAvg = sObs.afterAvg,
                        period = RatingDeltaPeriod.YEAR,
                        anchorN = sAnchor,
                        includeTwoMarkCandidates = uWeights.size >= 2,
                        minNOverride = maxOf(1, (sAnchor * 0.35).toInt()),
                        maxNOverride = minOf(120, maxOf((sAnchor * 1.9).toInt(), 36)),
                        roundingMode = rMode
                    )
                    val scored = sPoolRes.candidates.map { cand ->
                        val (uPen, uHit) = scoreCandidateAgainstUserWeights(cand.marks, uWeights)
                        val (cPen, cHit) = scoreCandidateAgainstCohortWeight(cand.marks, cSig)
                        val (dPen, dHit) = scoreCandidateAgainstDebtMakeUp(cand.marks, sDebt)
                        cand.copy(
                            score = cand.score + uPen + cPen + dPen,
                            attributedSubjectKey = sObs.subjectKey,
                            attributedSubjectName = sName,
                            evidenceTables = buildList {
                                add(EVIDENCE_SUBJECT)
                                if (uHit) add(EVIDENCE_USER_JOURNAL)
                                if (cHit) add(EVIDENCE_CLASS_COHORT)
                                if (isSubjSplit) add(EVIDENCE_SUBGROUP)
                                if (dHit) add(EVIDENCE_DEBT_MAKEUP)
                            }
                        )
                    }.sortedBy { it.score }.take(3)
                    Triple(sObs, sName, scored)
                }

                val attributedNames = perSubjectTop.map { it.second }
                val combinedCandidates = combineMultiSubjectCandidates(
                    perSubjectTop = perSubjectTop,
                    overallObsByPeriod = overallObsByPeriod,
                    index = index,
                    viewPeriod = viewPeriod,
                    overallAfterAvg = roundedAfter
                )
                val topEvidence = combinedCandidates.firstOrNull()?.evidenceTables
                    ?: buildList {
                        add(EVIDENCE_SUBJECT)
                        overallObsByPeriod.values.filter { it.changed }.forEach {
                            add(evidenceNameForOverallPeriod(it.period))
                        }
                    }
                return InferredRatingDeltaResult(
                    hasChange = true,
                    beforeAvg = roundedBefore,
                    afterAvg = roundedAfter,
                    delta = delta,
                    period = viewPeriod,
                    candidates = combinedCandidates.take(3),
                    includesUnwrittenWorkHint = false,
                    unwrittenWorkNote = null,
                    disclaimer = GENERAL_DISCLAIMER,
                    evidenceTables = topEvidence,
                    attributedSubjects = attributedNames,
                    gapDays = gapDays,
                    isCrossChecked = true,
                    subgroupMatched = EVIDENCE_SUBGROUP in topEvidence,
                    isDebtMakeUp = EVIDENCE_DEBT_MAKEUP in topEvidence
                )
            }

            // Случай 1В: Нет предметных снимков или ни один предмет не сдвинулся -> кросс-проверка Overall YEAR + SEMESTER + MONTH!
            val userAllWeights = index.userCalendar.weightsForAnySubjectNearDate(dateAfter, toleranceDays = 1)
            val candidatePoolByKey = LinkedHashMap<String, InferredMarkCandidate>()
            var anyProbeElim = false
            var anyCascadeElim = false
            val sourceTables = buildList {
                overallObsByPeriod[RatingDeltaPeriod.MONTH]?.takeIf { it.changed }?.let { add(it) }
                overallObsByPeriod[RatingDeltaPeriod.SEMESTER]?.takeIf { it.changed }?.let { add(it) }
                overallObsByPeriod[RatingDeltaPeriod.YEAR]?.takeIf { it.changed }?.let { add(it) }
                if (isEmpty()) {
                    add(
                        TablePairObservation(
                            period = viewPeriod,
                            subjectKey = SUBJECT_KEY_ALL,
                            beforeAvg = roundedBefore,
                            afterAvg = roundedAfter,
                            delta = delta,
                            changed = true
                        )
                    )
                }
            }
            for (src in sourceTables) {
                val anchor = index.userCalendar.overallWeightSum(src.period)
                    .takeIf { it > 0 } ?: defaultWeightCountFor(src.period)
                val bProbe = index.rankProbeFor(src.period, SUBJECT_KEY_ALL, dateBefore, studentKey, profileId, displayName)
                val aProbe = index.rankProbeFor(src.period, SUBJECT_KEY_ALL, dateAfter, studentKey, profileId, displayName)
                val gen = generateCandidatesForTableTransition(
                    beforeAvg = src.beforeAvg,
                    afterAvg = src.afterAvg,
                    period = src.period,
                    anchorN = anchor,
                    includeTwoMarkCandidates = userAllWeights.size >= 2,
                    roundingMode = rMode,
                    beforeProbe = bProbe,
                    afterProbe = aProbe,
                    allowedPriorStates = if (src.period == viewPeriod) allowedPriorStates else null,
                    allowedAfterStates = if (src.period == viewPeriod) allowedAfterStates else null
                )
                if (gen.rankProbeEliminatedAny) anyProbeElim = true
                if (gen.anchorCascadeEliminatedAny) anyCascadeElim = true
                for (c in gen.candidates) {
                    val key = c.marks.joinToString(",") { "${it.mark}x${it.weight}" }
                    val existing = candidatePoolByKey[key]
                    if (existing == null || c.score < existing.score) {
                        candidatePoolByKey[key] = c
                    }
                }
            }

            val rescored = rescoreCandidatesAcrossTables(
                pool = candidatePoolByKey.values.toList(),
                baseEvidence = null,
                attributedSubjectKey = null,
                attributedSubjectName = null,
                overallObsByPeriod = overallObsByPeriod.ifEmpty {
                    mapOf(
                        viewPeriod to TablePairObservation(
                            period = viewPeriod,
                            subjectKey = SUBJECT_KEY_ALL,
                            beforeAvg = roundedBefore,
                            afterAvg = roundedAfter,
                            delta = delta,
                            changed = true
                        )
                    )
                },
                index = index,
                subjectDelta = null,
                isIsolatedChange = true,
                userWeights = userAllWeights,
                cohortSignal = null,
                rankProbeTightened = anyProbeElim,
                anchorCascadeApplied = anyCascadeElim
            )
            val top3 = rescored.take(3)
            val topEvidence = top3.firstOrNull()?.evidenceTables.orEmpty()
                .ifEmpty { listOf(evidenceNameForOverallPeriod(viewPeriod)) }
            return InferredRatingDeltaResult(
                hasChange = true,
                beforeAvg = roundedBefore,
                afterAvg = roundedAfter,
                delta = delta,
                period = viewPeriod,
                candidates = top3,
                includesUnwrittenWorkHint = userAllWeights.isEmpty() && index.userCalendar.activeSubjectsCount > 0,
                unwrittenWorkNote = if (userAllWeights.isEmpty() && index.userCalendar.activeSubjectsCount > 0) UNWRITTEN_WORK_HINT else null,
                disclaimer = GENERAL_DISCLAIMER,
                evidenceTables = topEvidence,
                attributedSubjects = emptyList(),
                gapDays = gapDays,
                isCrossChecked = true,
                rankProbeTightened = anyProbeElim
            )
        }

        // ================= РЕЖИМ 2: КОНКРЕТНЫЙ ПРЕДМЕТ (SUBJ_k, YEAR) =================
        val subjName = index.subjectDisplayName(normViewKey)
        val otherChangedSubjects = changedSubjects.filter { it.subjectKey != normViewKey }
        val isIsolatedSubjectChange = otherChangedSubjects.isEmpty()
        val isSubjSplit = index.isSubjectSplit(normViewKey)
        val userWeights = index.userWeightsForStudent(normViewKey, studentKey, dateAfter, toleranceDays = 1)
        val subjAnchorN = index.userCalendar.subjectWeightSum(normViewKey, viewPeriod)
            .takeIf { it > 0 } ?: defaultSubjectWeightCountFor(viewPeriod)
        val cohortSig = index.cohortSignalForStudent(normViewKey, studentKey, dateAfter)
        val debtMakeUp = index.makeUpDebtFor(normViewKey, studentKey, dateAfter)
        val beforeProbe = index.rankProbeFor(viewPeriod, normViewKey, dateBefore, studentKey, profileId, displayName)
        val afterProbe = index.rankProbeFor(viewPeriod, normViewKey, dateAfter, studentKey, profileId, displayName)
        val (swapDir, swappedWithUser) = index.tiedRankSwapFor(
            period = viewPeriod,
            subjectKey = normViewKey,
            dateBefore = dateBefore,
            dateAfter = dateAfter,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName
        )

        // Случай 2А: Предмет остался плоским (например, 4.50 -> 4.50), но Overall (Мес/Полугодие/Год)
        // изменился ИЛИ зафиксирован rank-swap среди равных по баллу -> подтверждаем нейтральную оценку!
        if (abs(delta) < DELTA_EPS) {
            val anyOverallChanged = overallObsByPeriod.values.any { it.changed }
            val hasSubjectActivitySignal = userWeights.isNotEmpty() || (cohortSig != null && cohortSig.changedFraction >= 0.25)
            val canConfirmByOverall = isIsolatedSubjectChange &&
                anyOverallChanged &&
                roundedBefore >= 1.95 &&
                (index.subjectKeys.size >= 2 || hasSubjectActivitySignal)
            val canConfirmBySwap = swapDir != 0 && swappedWithUser && roundedBefore >= 1.95

            if (!canConfirmByOverall && !canConfirmBySwap) {
                return InferredRatingDeltaResult(
                    hasChange = false,
                    beforeAvg = roundedBefore,
                    afterAvg = roundedAfter,
                    delta = 0.0,
                    period = viewPeriod,
                    candidates = emptyList(),
                    includesUnwrittenWorkHint = false,
                    unwrittenWorkNote = null,
                    disclaimer = GENERAL_DISCLAIMER,
                    gapDays = gapDays,
                    isCrossChecked = true
                )
            }

            val neutralPool = generateNeutralCandidatesForFlatSubject(
                flatAvg = roundedBefore,
                anchorN = subjAnchorN,
                roundingMode = rMode,
                swapDirection = if (canConfirmBySwap) swapDir else 0
            )
            val rescoredNeutral = rescoreCandidatesAcrossTables(
                pool = neutralPool,
                baseEvidence = EVIDENCE_SUBJECT_NEUTRAL,
                attributedSubjectKey = normViewKey,
                attributedSubjectName = subjName,
                overallObsByPeriod = overallObsByPeriod,
                index = index,
                subjectDelta = 0.0,
                isIsolatedChange = true,
                userWeights = userWeights,
                cohortSignal = cohortSig,
                debtMakeUp = debtMakeUp,
                subgroupSplitApplied = isSubjSplit,
                rankProbeTightened = canConfirmBySwap
            ).filter { cand ->
                cand.evidenceTables.any { it.startsWith("Общий") || it == EVIDENCE_RANK_ORDER }
            }

            if (rescoredNeutral.isEmpty()) {
                return InferredRatingDeltaResult(
                    hasChange = false,
                    beforeAvg = roundedBefore,
                    afterAvg = roundedAfter,
                    delta = 0.0,
                    period = viewPeriod,
                    candidates = emptyList(),
                    includesUnwrittenWorkHint = false,
                    unwrittenWorkNote = null,
                    disclaimer = GENERAL_DISCLAIMER,
                    gapDays = gapDays,
                    isCrossChecked = true
                )
            }
            val top3 = rescoredNeutral.take(3)
            val topEv = top3.first().evidenceTables
            return InferredRatingDeltaResult(
                hasChange = true,
                beforeAvg = roundedBefore,
                afterAvg = roundedAfter,
                delta = 0.0,
                period = viewPeriod,
                candidates = top3,
                includesUnwrittenWorkHint = false,
                unwrittenWorkNote = null,
                disclaimer = GENERAL_DISCLAIMER,
                evidenceTables = topEv,
                attributedSubjects = listOf(subjName),
                gapDays = gapDays,
                isCrossChecked = true,
                subgroupMatched = EVIDENCE_SUBGROUP in topEv,
                isDebtMakeUp = EVIDENCE_DEBT_MAKEUP in topEv,
                rankProbeTightened = canConfirmBySwap
            )
        }

        // Случай 2Б: Средний балл предмета изменился -> кросс-проверяем каждый кандидат против Overall Y/S/M + User + Cohort + RankProbe + Subgroup + Debt + AnchorCascade!
        val poolRes = generateCandidatesForTableTransition(
            beforeAvg = roundedBefore,
            afterAvg = roundedAfter,
            period = viewPeriod,
            anchorN = subjAnchorN,
            includeTwoMarkCandidates = userWeights.size >= 2 || true,
            minNOverride = maxOf(1, (subjAnchorN * 0.35).toInt()),
            maxNOverride = minOf(120, maxOf((subjAnchorN * 1.9).toInt(), 36)),
            roundingMode = rMode,
            beforeProbe = beforeProbe,
            afterProbe = afterProbe,
            allowedPriorStates = allowedPriorStates,
            allowedAfterStates = allowedAfterStates
        )
        val rescored = rescoreCandidatesAcrossTables(
            pool = poolRes.candidates,
            baseEvidence = EVIDENCE_SUBJECT,
            attributedSubjectKey = normViewKey,
            attributedSubjectName = subjName,
            overallObsByPeriod = overallObsByPeriod,
            index = index,
            subjectDelta = delta,
            isIsolatedChange = isIsolatedSubjectChange,
            userWeights = userWeights,
            cohortSignal = cohortSig,
            debtMakeUp = debtMakeUp,
            subgroupSplitApplied = isSubjSplit,
            rankProbeTightened = poolRes.rankProbeEliminatedAny,
            anchorCascadeApplied = poolRes.anchorCascadeEliminatedAny
        )
        val top3 = rescored.take(3)
        val topEvidence = top3.firstOrNull()?.evidenceTables ?: listOf(EVIDENCE_SUBJECT)
        val userHadWork = userWeights.isNotEmpty()
        return InferredRatingDeltaResult(
            hasChange = true,
            beforeAvg = roundedBefore,
            afterAvg = roundedAfter,
            delta = delta,
            period = viewPeriod,
            candidates = top3,
            includesUnwrittenWorkHint = !userHadWork && index.userCalendar.activeSubjectsCount > 0,
            unwrittenWorkNote = if (!userHadWork && index.userCalendar.activeSubjectsCount > 0) UNWRITTEN_WORK_HINT else null,
            disclaimer = GENERAL_DISCLAIMER,
            evidenceTables = topEvidence,
            attributedSubjects = listOf(subjName),
            gapDays = gapDays,
            isCrossChecked = true,
            subgroupMatched = EVIDENCE_SUBGROUP in topEvidence,
            isDebtMakeUp = EVIDENCE_DEBT_MAKEUP in topEvidence,
            rankProbeTightened = poolRes.rankProbeEliminatedAny
        )
    }

    private fun rescoreCandidatesAcrossTables(
        pool: List<InferredMarkCandidate>,
        baseEvidence: String?,
        attributedSubjectKey: String?,
        attributedSubjectName: String?,
        overallObsByPeriod: Map<RatingDeltaPeriod, TablePairObservation>,
        index: MultiTableSnapshotIndex,
        subjectDelta: Double?,
        isIsolatedChange: Boolean,
        userWeights: List<Int>,
        cohortSignal: CohortDaySignal?,
        debtMakeUp: PendingWorkDebt? = null,
        subgroupSplitApplied: Boolean = false,
        rankProbeTightened: Boolean = false,
        anchorCascadeApplied: Boolean = false
    ): List<InferredMarkCandidate> {
        if (pool.isEmpty()) return emptyList()

        val evaluated = pool.map { cand ->
            var totalScore = cand.score
            val evidence = LinkedHashSet<String>()
            if (!baseEvidence.isNullOrBlank()) evidence.add(baseEvidence)

            var confirmations = if (!baseEvidence.isNullOrBlank()) 1 else 0
            var contradictions = 0

            for (p in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
                val ov = overallObsByPeriod[p] ?: continue
                val check = scoreCandidateAgainstOverallTable(
                    marks = cand.marks,
                    ovObs = ov,
                    index = index,
                    subjectDelta = subjectDelta,
                    isIsolatedChange = isIsolatedChange
                )
                totalScore += check.penalty
                if (check.confirmed) {
                    confirmations++
                    evidence.add(evidenceNameForOverallPeriod(p))
                }
                if (check.contradicted) {
                    contradictions++
                }
            }

            val (userPen, userMatched) = scoreCandidateAgainstUserWeights(cand.marks, userWeights)
            totalScore += userPen
            if (userMatched) {
                confirmations++
                evidence.add(EVIDENCE_USER_JOURNAL)
            }

            val (cohortPen, cohortMatched) = scoreCandidateAgainstCohortWeight(cand.marks, cohortSignal)
            totalScore += cohortPen
            if (cohortMatched) {
                confirmations++
                evidence.add(EVIDENCE_CLASS_COHORT)
            }

            val (debtPen, debtMatched) = scoreCandidateAgainstDebtMakeUp(cand.marks, debtMakeUp)
            totalScore += debtPen
            if (debtMatched) {
                confirmations++
                evidence.add(EVIDENCE_DEBT_MAKEUP)
            }

            if (subgroupSplitApplied) {
                evidence.add(EVIDENCE_SUBGROUP)
            }
            if (rankProbeTightened) {
                confirmations++
                evidence.add(EVIDENCE_RANK_ORDER)
            }
            if (anchorCascadeApplied) {
                confirmations++
                evidence.add(EVIDENCE_MANUAL_ANCHOR)
            }

            val confidence = when {
                contradictions > 0 -> 0.25
                confirmations >= 4 -> 0.98
                confirmations == 3 -> 0.92
                confirmations == 2 -> 0.84
                else -> 0.65
            }
            Triple(
                cand.copy(
                    score = totalScore,
                    evidenceTables = evidence.toList(),
                    attributedSubjectKey = attributedSubjectKey,
                    attributedSubjectName = attributedSubjectName,
                    multiTableConfidence = confidence
                ),
                contradictions,
                confirmations
            )
        }

        val nonContradicted = evaluated.filter { it.second == 0 }
        val activeList = if (nonContradicted.isNotEmpty()) nonContradicted else evaluated

        return activeList
            .sortedWith(
                compareBy<Triple<InferredMarkCandidate, Int, Int>> { it.second }
                    .thenBy { it.first.score }
                    .thenByDescending { it.third }
                    .thenBy { it.first.residual }
            )
            .map { it.first }
    }

    private fun combineMultiSubjectCandidates(
        perSubjectTop: List<Triple<TablePairObservation, String, List<InferredMarkCandidate>>>,
        overallObsByPeriod: Map<RatingDeltaPeriod, TablePairObservation>,
        index: MultiTableSnapshotIndex,
        viewPeriod: RatingDeltaPeriod,
        overallAfterAvg: Double
    ): List<InferredMarkCandidate> {
        val nonEmpty = perSubjectTop.filter { it.third.isNotEmpty() }
        if (nonEmpty.isEmpty()) return emptyList()

        // Декартово произведение топ-2 кандидатов по каждому изменённому предмету (до 2^3 = 8 комбинаций)
        var combos: List<List<Pair<String, InferredMarkCandidate>>> = listOf(emptyList())
        for ((_, sName, cands) in nonEmpty) {
            val next = ArrayList<List<Pair<String, InferredMarkCandidate>>>()
            for (prefix in combos) {
                for (c in cands.take(2)) {
                    next.add(prefix + (sName to c))
                }
            }
            combos = next
        }

        val totalSubjDelta = nonEmpty.sumOf { it.first.delta }
        val scoredCombos = combos.map { combo ->
            val allMarks = combo.flatMap { it.second.marks }
            var score = combo.sumOf { it.second.score }
            val evidence = LinkedHashSet<String>()
            evidence.add(EVIDENCE_SUBJECT)
            combo.forEach { (_, c) -> evidence.addAll(c.evidenceTables) }

            for (p in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
                val ov = overallObsByPeriod[p] ?: continue
                val check = scoreCandidateAgainstOverallTable(
                    marks = allMarks,
                    ovObs = ov,
                    index = index,
                    subjectDelta = totalSubjDelta,
                    isIsolatedChange = true
                )
                score += check.penalty
                if (check.confirmed) {
                    evidence.add(evidenceNameForOverallPeriod(p))
                }
            }

            val label = combo.joinToString(" + ") { (sName, c) -> "${c.label} ($sName)" }
            InferredMarkCandidate(
                marks = allMarks,
                label = label,
                estimatedPriorWeight = index.userCalendar.overallWeightSum(viewPeriod)
                    .takeIf { it > 0 } ?: defaultWeightCountFor(viewPeriod),
                predictedAfterAvg = overallAfterAvg,
                residual = 0.0,
                isExactRound2Match = true,
                score = score,
                evidenceTables = evidence.toList(),
                attributedSubjectName = nonEmpty.joinToString(", ") { it.second },
                multiTableConfidence = if (evidence.size >= 3) 0.90 else 0.78
            )
        }

        return scoredCombos.sortedBy { it.score }
    }

    /**
     * Многотабличный расчёт дельт класса за последний непрерывный переход (`gapDays <= maxGapDays`).
     * Кросс-проверяет ВСЕ доступные таблицы (Overall YEAR+SEMESTER+MONTH, все сохранённые SUBJ_*,
     * когорту класса и собственный журнал пользователя `subjectSummaries`).
     */
    fun computeMultiTableClassmateDeltas(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        subjectSummaries: List<SubjectSummary> = emptyList(),
        subjectNamesById: Map<String, String> = emptyMap(),
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double> = emptyMap(),
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        currentRankOrder: List<AcademicClassRankItem> = emptyList(),
        userExactAvgOverride: Double? = null,
        manualAnchors: List<ManualMarkAnchor>? = null
    ): List<ClassmateRatingDelta> {
        val allSnapshots = synchronized(lock) { loadAllLocked(context) }
        val resolvedAnchors = manualAnchors ?: getManualAnchors(context)
        return computeMultiTableClassmateDeltasFromSnapshots(
            allSnapshots = allSnapshots,
            period = period,
            subjectKey = subjectKey,
            subjectSummaries = subjectSummaries,
            subjectNamesById = subjectNamesById,
            userOverallAvgByPeriod = userOverallAvgByPeriod,
            maxGapDays = maxGapDays,
            currentRankOrder = currentRankOrder,
            userExactAvgOverride = userExactAvgOverride,
            manualAnchors = resolvedAnchors
        )
    }

    /**
     * Чистая JVM-перегрузка [computeMultiTableClassmateDeltas] для юнит-тестов и фоновой обработки.
     */
    fun computeMultiTableClassmateDeltasFromSnapshots(
        allSnapshots: List<ClassmateRatingSnapshot>,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        subjectSummaries: List<SubjectSummary> = emptyList(),
        subjectNamesById: Map<String, String> = emptyMap(),
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double> = emptyMap(),
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        currentRankOrder: List<AcademicClassRankItem> = emptyList(),
        userExactAvgOverride: Double? = null,
        manualAnchors: List<ManualMarkAnchor>? = null
    ): List<ClassmateRatingDelta> {
        val normKey = normalizeSubjectKey(subjectKey)
        val index = buildMultiTableIndex(
            allSnapshots = allSnapshots,
            subjectSummaries = subjectSummaries,
            subjectNamesById = subjectNamesById,
            userOverallAvgByPeriod = userOverallAvgByPeriod,
            maxGapDays = maxGapDays,
            currentRankOrder = currentRankOrder,
            userExactAvgOverride = userExactAvgOverride,
            manualAnchors = manualAnchors
        )
        val series = index.tableSeries(period, normKey)
        val pair = findLatestContinuousPair(series, maxGapDays) ?: return emptyList()
        val (previousSnapshot, currentSnapshot) = pair
        if (previousSnapshot.entries.isEmpty() || currentSnapshot.entries.isEmpty()) return emptyList()

        val gapDays = daysBetweenIso(previousSnapshot.dateIso, currentSnapshot.dateIso)
        val prevByKey = LinkedHashMap<String, ClassmateRatingSnapshotEntry>(previousSnapshot.entries.size * 2)
        previousSnapshot.entries.forEach { prevByKey[studentKey(it)] = it }

        val deltas = mutableListOf<ClassmateRatingDelta>()
        for (curr in currentSnapshot.entries) {
            val sKey = studentKey(curr)
            val prev = prevByKey[sKey]
                ?: findMatchingEntry(previousSnapshot.entries, sKey, curr.profileId, curr.displayName)
                ?: continue
            val profId = if (curr.profileId > 0L) curr.profileId else prev.profileId
            val dispName = curr.displayName.ifBlank { prev.displayName }

            // Feature 5: Если у ученика есть ручной якорь в последнем непрерывном сегменте — прогоняем Forward/Backward Cascade
            val studentAnchors = index.manualAnchorsForStudentInTable(sKey, normKey, allowAllFallback = normKey != SUBJECT_KEY_ALL)
            var allowedPrior: Set<Pair<Int, Int>>? = null
            var allowedAfter: Set<Pair<Int, Int>>? = null
            if (studentAnchors.isNotEmpty()) {
                val studentPts = series.takeLast(30).mapNotNull { snap ->
                    val e = findMatchingEntry(snap.entries, sKey, profId, dispName) ?: return@mapNotNull null
                    if (!e.averageMark.isFinite() || e.averageMark < 1.95) return@mapNotNull null
                    DatedRatingPoint(snap.dateIso, round2(e.averageMark, index.calibration.roundingMode), e.rankPlace.coerceAtLeast(0))
                }
                val lastSeg = splitContinuousSegments(studentPts, maxGapDays).lastOrNull()
                if (lastSeg != null && lastSeg.points.size >= 2) {
                    val userW = if (normKey == SUBJECT_KEY_ALL) index.userCalendar.overallWeightSum(period) else index.userCalendar.subjectWeightSum(normKey, period)
                    val maxN = if (userW > 45) (userW + 25).coerceAtMost(140) else 65
                    val cascade = computeAnchoredCascadeForSegment(
                        segmentPoints = lastSeg.points,
                        anchorsByDate = studentAnchors,
                        roundingMode = index.calibration.roundingMode,
                        maxN = maxN
                    )
                    allowedPrior = cascade[previousSnapshot.dateIso]
                    allowedAfter = cascade[currentSnapshot.dateIso]
                }
            }

            val inference = crossCheckStudentTransition(
                index = index,
                viewPeriod = period,
                viewSubjectKey = normKey,
                dateBefore = previousSnapshot.dateIso,
                dateAfter = currentSnapshot.dateIso,
                beforeAvg = prev.averageMark,
                afterAvg = curr.averageMark,
                studentKey = sKey,
                profileId = profId,
                displayName = dispName,
                maxGapDays = maxGapDays,
                allowedPriorStates = allowedPrior,
                allowedAfterStates = allowedAfter
            )
            if (!inference.hasChange) continue

            val rankDelta = if (prev.rankPlace > 0 && curr.rankPlace > 0) {
                prev.rankPlace - curr.rankPlace
            } else {
                0
            }

            deltas.add(
                ClassmateRatingDelta(
                    studentKey = sKey,
                    personId = curr.personId.ifBlank { prev.personId },
                    profileId = profId,
                    displayName = dispName,
                    isCurrentUser = curr.isCurrentUser || prev.isCurrentUser,
                    period = period,
                    subjectKey = normKey,
                    dateBefore = previousSnapshot.dateIso,
                    dateAfter = currentSnapshot.dateIso,
                    beforeAvg = prev.averageMark,
                    afterAvg = curr.averageMark,
                    delta = inference.delta,
                    rankBefore = prev.rankPlace,
                    rankAfter = curr.rankPlace,
                    rankDelta = rankDelta,
                    inference = inference,
                    evidenceTables = inference.evidenceTables,
                    attributedSubjects = inference.attributedSubjects,
                    gapDays = gapDays,
                    hasManualAnchor = inference.hasManualAnchor,
                    manualAnchor = inference.manualAnchor,
                    subgroupMatched = inference.subgroupMatched,
                    isDebtMakeUp = inference.isDebtMakeUp,
                    rankProbeTightened = inference.rankProbeTightened
                )
            )
        }

        return deltas.sortedWith(
            compareByDescending<ClassmateRatingDelta> { abs(it.delta) }
                .thenByDescending { it.evidenceTables.size }
                .thenBy { if (it.rankAfter > 0) it.rankAfter else Int.MAX_VALUE }
        )
    }

    /**
     * Многотабличная 30-дневная хронология изменений балла одноклассника с разбивкой по непрерывным
     * сегментам (`gapDays <= maxGapDays`), атрибуцией к конкретным предметам и списком подтвердивших таблиц.
     */
    fun getMultiTableStudentHistoryTimeline(
        context: Context?,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        subjectSummaries: List<SubjectSummary> = emptyList(),
        subjectNamesById: Map<String, String> = emptyMap(),
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double> = emptyMap(),
        maxDays: Int = 30,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        currentRankOrder: List<AcademicClassRankItem> = emptyList(),
        userExactAvgOverride: Double? = null,
        manualAnchors: List<ManualMarkAnchor>? = null
    ): List<StudentHistoryChangeEvent> {
        val allSnapshots = synchronized(lock) { loadAllLocked(context) }
        val resolvedAnchors = manualAnchors ?: getManualAnchors(context)
        return extractMultiTableStudentHistoryTimeline(
            allSnapshots = allSnapshots,
            period = period,
            subjectKey = subjectKey,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName,
            subjectSummaries = subjectSummaries,
            subjectNamesById = subjectNamesById,
            userOverallAvgByPeriod = userOverallAvgByPeriod,
            maxDays = maxDays,
            maxGapDays = maxGapDays,
            currentRankOrder = currentRankOrder,
            userExactAvgOverride = userExactAvgOverride,
            manualAnchors = resolvedAnchors
        )
    }

    fun extractMultiTableStudentHistoryTimeline(
        allSnapshots: List<ClassmateRatingSnapshot>,
        period: RatingDeltaPeriod,
        subjectKey: String = SUBJECT_KEY_ALL,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        subjectSummaries: List<SubjectSummary> = emptyList(),
        subjectNamesById: Map<String, String> = emptyMap(),
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double> = emptyMap(),
        maxDays: Int = 30,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        currentRankOrder: List<AcademicClassRankItem> = emptyList(),
        userExactAvgOverride: Double? = null,
        manualAnchors: List<ManualMarkAnchor>? = null
    ): List<StudentHistoryChangeEvent> {
        val normKey = normalizeSubjectKey(subjectKey)
        val index = buildMultiTableIndex(
            allSnapshots = allSnapshots,
            subjectSummaries = subjectSummaries,
            subjectNamesById = subjectNamesById,
            userOverallAvgByPeriod = userOverallAvgByPeriod,
            maxGapDays = maxGapDays,
            currentRankOrder = currentRankOrder,
            userExactAvgOverride = userExactAvgOverride,
            manualAnchors = manualAnchors
        )
        val series = index.tableSeries(period, normKey).takeLast(maxDays.coerceAtLeast(2))
        val points = series.mapNotNull { snap ->
            val entry = findMatchingEntry(snap.entries, studentKey, profileId, displayName) ?: return@mapNotNull null
            if (!entry.averageMark.isFinite() || entry.averageMark < 1.95) return@mapNotNull null
            DatedRatingPoint(snap.dateIso, round2(entry.averageMark, index.calibration.roundingMode), entry.rankPlace.coerceAtLeast(0))
        }
        if (points.size < 2) return emptyList()

        val studentAnchors = index.manualAnchorsForStudentInTable(
            studentKey = studentKey,
            subjectKey = normKey,
            allowAllFallback = normKey != SUBJECT_KEY_ALL
        )
        val userW = if (normKey == SUBJECT_KEY_ALL) index.userCalendar.overallWeightSum(period) else index.userCalendar.subjectWeightSum(normKey, period)
        val maxN = if (userW > 45) (userW + 25).coerceAtMost(140) else 65

        val segments = splitContinuousSegments(points, maxGapDays)
        val events = mutableListOf<StudentHistoryChangeEvent>()

        for (seg in segments) {
            if (seg.points.size < 2) continue
            val cascadeByDate = if (studentAnchors.isNotEmpty()) {
                computeAnchoredCascadeForSegment(
                    segmentPoints = seg.points,
                    anchorsByDate = studentAnchors,
                    roundingMode = index.calibration.roundingMode,
                    maxN = maxN
                )
            } else {
                emptyMap()
            }
            for (i in 1 until seg.points.size) {
                val prev = seg.points[i - 1]
                val curr = seg.points[i]
                val gap = daysBetweenIso(prev.dateIso, curr.dateIso)
                if (gap > maxGapDays) continue

                val inf = crossCheckStudentTransition(
                    index = index,
                    viewPeriod = period,
                    viewSubjectKey = normKey,
                    dateBefore = prev.dateIso,
                    dateAfter = curr.dateIso,
                    beforeAvg = prev.averageMark,
                    afterAvg = curr.averageMark,
                    studentKey = studentKey,
                    profileId = profileId,
                    displayName = displayName,
                    maxGapDays = maxGapDays,
                    allowedPriorStates = cascadeByDate[prev.dateIso],
                    allowedAfterStates = cascadeByDate[curr.dateIso]
                )
                if (!inf.hasChange) continue

                val isNeutral = abs(inf.delta) < DELTA_EPS
                val summary = inf.candidates
                    .take(2)
                    .joinToString(" / ") { it.label }
                    .ifBlank { if (inf.delta >= 0.0) "~5 (×1)" else "~3 (×1)" }

                events.add(
                    StudentHistoryChangeEvent(
                        dateBefore = prev.dateIso,
                        dateAfter = curr.dateIso,
                        beforeAvg = prev.averageMark,
                        afterAvg = curr.averageMark,
                        delta = inf.delta,
                        rankBefore = prev.rankPlace,
                        rankAfter = curr.rankPlace,
                        inferredMarksSummary = summary,
                        attributedSubjectName = inf.attributedSubjects.takeIf { it.isNotEmpty() }?.joinToString(", "),
                        evidenceTables = inf.evidenceTables,
                        gapDays = gap,
                        isNeutralConfirmed = isNeutral,
                        hasManualAnchor = inf.hasManualAnchor,
                        manualAnchor = inf.manualAnchor,
                        subgroupMatched = inf.subgroupMatched,
                        isDebtMakeUp = inf.isDebtMakeUp,
                        rankProbeTightened = inf.rankProbeTightened
                    )
                )
            }
        }
        return events.reversed()
    }

    /**
     * Многотабличное рассекречивание количества и состава оценок по предмету с учётом разрывов (`gapDays > 5`),
     * кросс-проверкой через Overall (YEAR/SEMESTER/MONTH), когорту класса и собственный журнал пользователя.
     */
    fun deAnonymizeSubjectMultiTable(
        context: Context?,
        subjectId: Long,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        subjectSummaries: List<SubjectSummary> = emptyList(),
        subjectNamesById: Map<String, String> = emptyMap(),
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double> = emptyMap(),
        fallbackCurrentAvg: Double = 0.0,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        currentRankOrder: List<AcademicClassRankItem> = emptyList(),
        userExactAvgOverride: Double? = null,
        manualAnchors: List<ManualMarkAnchor>? = null
    ): SubjectMarksDeanonResult {
        val allSnapshots = synchronized(lock) { loadAllLocked(context) }
        val resolvedAnchors = manualAnchors ?: getManualAnchors(context)
        return deAnonymizeSubjectMultiTableFromSnapshots(
            allSnapshots = allSnapshots,
            subjectId = subjectId,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName,
            period = period,
            subjectSummaries = subjectSummaries,
            subjectNamesById = subjectNamesById,
            userOverallAvgByPeriod = userOverallAvgByPeriod,
            fallbackCurrentAvg = fallbackCurrentAvg,
            maxGapDays = maxGapDays,
            currentRankOrder = currentRankOrder,
            userExactAvgOverride = userExactAvgOverride,
            manualAnchors = resolvedAnchors
        )
    }

    /**
     * Пакетный многотабличный расчёт рассекречивания по предмету сразу для всего класса
     * (строит индекс снимков и когортные сигналы один раз — идеально для `RatingScreen`!).
     */
    fun deAnonymizeSubjectMultiTableForClass(
        context: Context?,
        subjectId: Long,
        ranks: List<AcademicClassRankItem>,
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        subjectSummaries: List<SubjectSummary> = emptyList(),
        subjectNamesById: Map<String, String> = emptyMap(),
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double> = emptyMap(),
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        currentRankOrder: List<AcademicClassRankItem> = ranks,
        userExactAvgOverride: Double? = null,
        manualAnchors: List<ManualMarkAnchor>? = null
    ): Map<String, SubjectMarksDeanonResult> {
        if (subjectId <= 0L || ranks.isEmpty()) return emptyMap()
        val allSnapshots = synchronized(lock) { loadAllLocked(context) }
        val resolvedAnchors = manualAnchors ?: getManualAnchors(context)
        val index = buildMultiTableIndex(
            allSnapshots = allSnapshots,
            subjectSummaries = subjectSummaries,
            subjectNamesById = subjectNamesById,
            userOverallAvgByPeriod = userOverallAvgByPeriod,
            maxGapDays = maxGapDays,
            currentRankOrder = currentRankOrder,
            userExactAvgOverride = userExactAvgOverride,
            manualAnchors = resolvedAnchors
        )
        val out = LinkedHashMap<String, SubjectMarksDeanonResult>(ranks.size * 2)
        for (item in ranks) {
            if (!item.averageMark.isFinite() || item.averageMark < 1.95) continue
            val sKey = studentKey(item)
            val res = deAnonymizeSubjectMultiTableWithIndex(
                index = index,
                subjectId = subjectId,
                studentKey = sKey,
                profileId = item.profileId,
                displayName = item.displayName,
                period = period,
                fallbackCurrentAvg = item.averageMark,
                maxGapDays = maxGapDays
            )
            if (res.isValid) {
                out[sKey] = res
            }
        }
        return out
    }

    /**
     * Чистая JVM-перегрузка [deAnonymizeSubjectMultiTable] для юнит-тестов.
     */
    fun deAnonymizeSubjectMultiTableFromSnapshots(
        allSnapshots: List<ClassmateRatingSnapshot>,
        subjectId: Long,
        studentKey: String,
        profileId: Long = 0L,
        displayName: String = "",
        period: RatingDeltaPeriod = RatingDeltaPeriod.YEAR,
        subjectSummaries: List<SubjectSummary> = emptyList(),
        subjectNamesById: Map<String, String> = emptyMap(),
        userOverallAvgByPeriod: Map<RatingDeltaPeriod, Double> = emptyMap(),
        fallbackCurrentAvg: Double = 0.0,
        maxGapDays: Int = MAX_CONTINUOUS_GAP_DAYS,
        currentRankOrder: List<AcademicClassRankItem> = emptyList(),
        userExactAvgOverride: Double? = null,
        manualAnchors: List<ManualMarkAnchor>? = null
    ): SubjectMarksDeanonResult {
        val index = buildMultiTableIndex(
            allSnapshots = allSnapshots,
            subjectSummaries = subjectSummaries,
            subjectNamesById = subjectNamesById,
            userOverallAvgByPeriod = userOverallAvgByPeriod,
            maxGapDays = maxGapDays,
            currentRankOrder = currentRankOrder,
            userExactAvgOverride = userExactAvgOverride,
            manualAnchors = manualAnchors
        )
        return deAnonymizeSubjectMultiTableWithIndex(
            index = index,
            subjectId = subjectId,
            studentKey = studentKey,
            profileId = profileId,
            displayName = displayName,
            period = period,
            fallbackCurrentAvg = fallbackCurrentAvg,
            maxGapDays = maxGapDays
        )
    }

    private data class MultiTableLatticeState(
        val n: Int,
        val s: Int,
        val cost: Double,
        val steps: List<String>,
        val evidence: Set<String>
    )

    private fun deAnonymizeSubjectMultiTableWithIndex(
        index: MultiTableSnapshotIndex,
        subjectId: Long,
        studentKey: String,
        profileId: Long,
        displayName: String,
        period: RatingDeltaPeriod,
        fallbackCurrentAvg: Double,
        maxGapDays: Int
    ): SubjectMarksDeanonResult {
        val subjKey = subjectKeyFor(subjectId)
        val rMode = index.calibration.roundingMode
        val orderedSubjectSnaps = index.tableSeries(period, subjKey)
        val isSubjSplit = index.isSubjectSplit(subjKey)
        val sameSubgroupAsUser = index.isSameSubgroupAsUser(subjKey, studentKey)
        val userSubjW = if (sameSubgroupAsUser) index.userCalendar.subjectWeightSum(subjKey, period) else 0

        val rawPoints = ArrayList<DatedRatingPoint>()
        for (snap in orderedSubjectSnaps) {
            val entry = findMatchingEntry(snap.entries, studentKey, profileId, displayName) ?: continue
            if (entry.averageMark.isFinite() && entry.averageMark >= 1.95 && entry.averageMark <= 5.05) {
                rawPoints.add(DatedRatingPoint(snap.dateIso, round2(entry.averageMark, rMode), entry.rankPlace.coerceAtLeast(0)))
            }
        }
        if (fallbackCurrentAvg.isFinite() && fallbackCurrentAvg >= 1.95 && fallbackCurrentAvg <= 5.05) {
            val rf = round2(fallbackCurrentAvg, rMode)
            val last = rawPoints.lastOrNull()
            if (last == null || abs(last.averageMark - rf) >= DELTA_EPS) {
                rawPoints.add(DatedRatingPoint(todayIso(), rf, 0))
            }
        }
        if (rawPoints.isEmpty()) {
            return invalidDeanonResult()
        }

        val segments = splitContinuousSegments(rawPoints, maxGapDays)
        val skippedGaps = (segments.size - 1).coerceAtLeast(0)
        val activeSegment = segments.last()
        val windowPoints = activeSegment.points
        val windowStartDate = windowPoints.firstOrNull()?.dateIso?.takeIf { it.isNotBlank() }
        val latestAvg = windowPoints.last().averageMark

        val windowAnchors = index.manualAnchorsForStudentInTable(studentKey, subjKey, allowAllFallback = true)
        val hasAnyAnchorInWindow = windowPoints.any { windowAnchors.containsKey(it.dateIso) }
        val hasAnyProbeInWindow = windowPoints.any { pt ->
            index.rankProbeFor(period, subjKey, pt.dateIso, studentKey, profileId, displayName)?.tightenedByUser == true
        }
        val hasAnyDebtInWindow = windowPoints.any { pt ->
            index.makeUpDebtFor(subjKey, studentKey, pt.dateIso) != null
        }

        // Если ряд непрерывный и начинается от начала периода (с нуля), сохраняем силу кумулятивного солвера,
        // обогащая его доказательствами из многотабличной проверки (если нет next-gen переопределений в окне).
        val earliestOverallDate = index.tableSeries(period, SUBJECT_KEY_ALL).firstOrNull()?.dateIso
        if (skippedGaps == 0 &&
            windowPoints.size >= 2 &&
            !hasAnyAnchorInWindow &&
            !hasAnyProbeInWindow &&
            !hasAnyDebtInWindow &&
            rMode == AverageRoundingMode.HALF_UP
        ) {
            val extractedWithGaps = extractStudentDatedSeriesWithGaps(
                orderedSubjectSnaps = orderedSubjectSnaps,
                earliestOverallDate = earliestOverallDate,
                studentKey = studentKey,
                profileId = profileId,
                displayName = displayName
            )
            val startsAtPeriodStart = extractedWithGaps.firstOrNull()?.averageMark?.let { it < 1.95 } == true ||
                shouldTreatAsPeriodStart(windowPoints.first(), period)
            if (startsAtPeriodStart) {
                val overallByPeriod = LinkedHashMap<RatingDeltaPeriod, List<DatedRatingPoint>>()
                for (p in RatingDeltaPeriod.entries) {
                    val pts = index.tableSeries(p, SUBJECT_KEY_ALL).mapNotNull { snap ->
                        val e = findMatchingEntry(snap.entries, studentKey, profileId, displayName) ?: return@mapNotNull null
                        if (!e.averageMark.isFinite() || e.averageMark < 1.95) return@mapNotNull null
                        DatedRatingPoint(snap.dateIso, round2(e.averageMark), e.rankPlace.coerceAtLeast(0))
                    }
                    if (pts.isNotEmpty()) overallByPeriod[p] = pts
                }
                val auxByPeriod = LinkedHashMap<RatingDeltaPeriod, List<DatedRatingPoint>>()
                for (otherP in RatingDeltaPeriod.entries) {
                    if (otherP == period) continue
                    val auxPts = extractStudentDatedSeriesWithGaps(
                        orderedSubjectSnaps = index.tableSeries(otherP, subjKey),
                        earliestOverallDate = null,
                        studentKey = studentKey,
                        profileId = profileId,
                        displayName = displayName
                    )
                    if (auxPts.isNotEmpty()) auxByPeriod[otherP] = auxPts
                }
                val sgCohort = if (isSubjSplit) {
                    val sg = index.subgroupsBySubject[subjKey]?.get(studentKey)
                    sg?.let { index.cohortBySubjectAndSubgroup[subjKey]?.get(it) } ?: index.cohortBySubject[subjKey].orEmpty()
                } else {
                    index.cohortBySubject[subjKey].orEmpty()
                }
                val trajRes = deAnonymizeSubjectMarksFromDatedHistory(
                    datedHistory = extractedWithGaps.ifEmpty { windowPoints },
                    overallDatedHistory = overallByPeriod[period].orEmpty(),
                    period = period,
                    userSubjectWeightSum = userSubjW,
                    auxiliaryPeriodHistoriesByPeriod = auxByPeriod,
                    overallPeriodHistoriesByPeriod = overallByPeriod,
                    cohortSignalsByDate = sgCohort
                )
                if (trajRes.isValid && trajRes.isExactTrajectory) {
                    val evTables = LinkedHashSet<String>()
                    evTables.add(EVIDENCE_SUBJECT)
                    overallByPeriod.keys.forEach { evTables.add(evidenceNameForOverallPeriod(it)) }
                    if (userSubjW > 0) evTables.add(EVIDENCE_USER_JOURNAL)
                    if (sgCohort.values.any { it.dominantWeight > 0 }) {
                        evTables.add(EVIDENCE_CLASS_COHORT)
                    }
                    if (isSubjSplit) evTables.add(EVIDENCE_SUBGROUP)
                    return trajRes.copy(
                        evidenceTables = evTables.toList(),
                        continuousWindowStartDate = windowStartDate,
                        skippedLargeGapsCount = 0,
                        subgroupMatched = isSubjSplit
                    )
                }
            }
        }

        // Многотабличный DP по решётке рациональных дробей ТОЛЬКО внутри последнего непрерывного окна!
        val minN = 1
        val maxN = if (userSubjW > 45) (userSubjW + 25).coerceAtMost(140) else 65
        val rawInitialPairs = findRationalLatticePairs(windowPoints.first().averageMark, minN..maxN, rMode)
        if (rawInitialPairs.isEmpty()) {
            return invalidDeanonResult(latestAvg = latestAvg, snapshotsUsed = windowPoints.size)
        }

        var rankProbeEliminatedAny = false
        var debtMakeUpMatchedAny = false
        var manualAnchorAppliedAny = false

        val probe0 = index.rankProbeFor(period, subjKey, windowPoints.first().dateIso, studentKey, profileId, displayName)
        val initialPairs = if (probe0?.tightenedByUser == true) {
            val filtered = rawInitialPairs.filter { (n, s) -> probe0.contains(s.toDouble() / n.toDouble()) }
            if (filtered.isNotEmpty() && filtered.size < rawInitialPairs.size) {
                rankProbeEliminatedAny = true
                filtered
            } else {
                rawInitialPairs
            }
        } else {
            rawInitialPairs
        }

        val baseInitEvidence = buildSet {
            add(EVIDENCE_SUBJECT)
            if (isSubjSplit) add(EVIDENCE_SUBGROUP)
            if (rankProbeEliminatedAny) add(EVIDENCE_RANK_ORDER)
        }

        var currentStates = LinkedHashMap<Pair<Int, Int>, MultiTableLatticeState>(initialPairs.size * 2)
        for ((n, s) in initialPairs) {
            currentStates[n to s] = MultiTableLatticeState(
                n = n,
                s = s,
                cost = 0.0,
                steps = emptyList(),
                evidence = baseInitEvidence
            )
        }

        var transitionCount = 0
        var usedFallbackReset = false

        for (stepIdx in 1 until windowPoints.size) {
            val prevPt = windowPoints[stepIdx - 1]
            val currPt = windowPoints[stepIdx]
            val prevAvg = prevPt.averageMark
            val nextAvg = currPt.averageMark
            val stepDelta = round2(nextAvg - prevAvg)

            val overallObs = index.collectOverallObservationsOnTransition(
                dateBefore = prevPt.dateIso,
                dateAfter = currPt.dateIso,
                studentKey = studentKey,
                profileId = profileId,
                displayName = displayName
            )
            val otherSubjectsChanged = index.collectSubjectObservationsOnTransition(
                dateBefore = prevPt.dateIso,
                dateAfter = currPt.dateIso,
                studentKey = studentKey,
                profileId = profileId,
                displayName = displayName,
                preferredPeriod = period
            ).any { it.subjectKey != subjKey && it.changed }
            val isIsolated = !otherSubjectsChanged
            val userWeights = index.userWeightsForStudent(subjKey, studentKey, currPt.dateIso, toleranceDays = 1)
            val cohortSig = index.cohortSignalForStudent(subjKey, studentKey, currPt.dateIso)
            val debtMakeUp = index.makeUpDebtFor(subjKey, studentKey, currPt.dateIso)
            val probeCurr = index.rankProbeFor(period, subjKey, currPt.dateIso, studentKey, profileId, displayName)
            val stepAnchor = windowAnchors[currPt.dateIso]

            // Feature 5: Жёсткая фиксация шага по ручному якорю + каскад `(S, W)`
            if (stepAnchor != null) {
                transitionCount++
                manualAnchorAppliedAny = true
                val dW = stepAnchor.weight
                val dS = stepAnchor.markValue * stepAnchor.weight
                val anchoredStates = LinkedHashMap<Pair<Int, Int>, MultiTableLatticeState>()
                for (st in currentStates.values) {
                    val n2 = st.n + dW
                    if (n2 > maxN) continue
                    val s2 = st.s + dS
                    if (abs(round2Fraction(s2, n2, rMode) - nextAvg) >= 1e-6) continue
                    val stepDesc = if (abs(stepDelta) < DELTA_EPS) {
                        "${formatShortIso(currPt.dateIso)} ${fmt2(nextAvg)} (якорь): +${stepAnchor.markValue} (×${stepAnchor.weight})"
                    } else {
                        "${formatShortIso(currPt.dateIso)} ${fmt2(prevAvg)} → ${fmt2(nextAvg)} (якорь): +${stepAnchor.markValue} (×${stepAnchor.weight})"
                    }
                    val cand = MultiTableLatticeState(
                        n = n2,
                        s = s2,
                        cost = st.cost - 1.5,
                        steps = st.steps + stepDesc,
                        evidence = st.evidence + EVIDENCE_MANUAL_ANCHOR
                    )
                    val key = n2 to s2
                    val existing = anchoredStates[key]
                    if (existing == null || cand.cost < existing.cost) {
                        anchoredStates[key] = cand
                    }
                }
                if (anchoredStates.isNotEmpty()) {
                    currentStates = anchoredStates
                } else {
                    // Мягкое восстановление состояний, совместимых с якорем на этом шаге
                    val freshPairs = findRationalLatticePairs(nextAvg, (dW + 1)..maxN, rMode)
                    val freshMap = LinkedHashMap<Pair<Int, Int>, MultiTableLatticeState>()
                    for ((n2, s2) in freshPairs) {
                        val n1 = n2 - dW
                        val s1 = s2 - dS
                        if (n1 >= 1 && s1 in (2 * n1)..(5 * n1) &&
                            abs(round2Fraction(s1, n1, rMode) - prevAvg) < 1e-6
                        ) {
                            freshMap[n2 to s2] = MultiTableLatticeState(
                                n = n2,
                                s = s2,
                                cost = 0.0,
                                steps = listOf("${formatShortIso(currPt.dateIso)} ${fmt2(prevAvg)} → ${fmt2(nextAvg)} (якорь): +${stepAnchor.markValue} (×${stepAnchor.weight})"),
                                evidence = baseInitEvidence + EVIDENCE_MANUAL_ANCHOR
                            )
                        }
                    }
                    if (freshMap.isNotEmpty()) currentStates = freshMap
                }
                continue
            }

            // Плоский день по предмету: остаёмся в (N, S) ИЛИ подтверждаем нейтральную оценку по Overall
            if (abs(stepDelta) < DELTA_EPS) {
                val anyOverallChanged = overallObs.values.any { it.changed }
                val hasActivitySignal = userWeights.isNotEmpty() || (cohortSig != null && cohortSig.changedFraction >= 0.25)
                if (!isIsolated || !anyOverallChanged || (!hasActivitySignal && index.subjectKeys.size < 2)) {
                    continue
                }

                val nextStates = LinkedHashMap<Pair<Int, Int>, MultiTableLatticeState>(currentStates.size * 2)
                for ((k, st) in currentStates) {
                    nextStates[k] = st.copy(cost = st.cost + 0.55)
                }

                for (opt in singleMarkOptions) {
                    val marks = listOf(InferredMarkPart(opt.mark, opt.weight))
                    val meta = evaluateMultiTableStepForMarks(
                        marks = marks,
                        overallObs = overallObs,
                        index = index,
                        subjectDelta = 0.0,
                        isIsolated = true,
                        userWeights = userWeights,
                        cohortSignal = cohortSig,
                        debtMakeUp = debtMakeUp
                    )
                    if (meta.contradicted || !meta.confirmed) continue
                    for (st in currentStates.values) {
                        val n2 = st.n + opt.weight
                        if (n2 > maxN) continue
                        val s2 = st.s + opt.deltaSum
                        if (abs(round2Fraction(s2, n2, rMode) - nextAvg) >= 1e-6) continue
                        val stepCost = 0.25 + (opt.weight - 1) * 0.14 + meta.penalty
                        val cand = MultiTableLatticeState(
                            n = n2,
                            s = s2,
                            cost = st.cost + stepCost,
                            steps = st.steps + "${formatShortIso(currPt.dateIso)} ${fmt2(nextAvg)} (нейтр.): +${opt.mark} (×${opt.weight})",
                            evidence = st.evidence + EVIDENCE_SUBJECT_NEUTRAL + meta.evidence
                        )
                        val key = n2 to s2
                        val existing = nextStates[key]
                        if (existing == null || cand.cost < existing.cost) {
                            nextStates[key] = cand
                        }
                    }
                }
                currentStates = nextStates
                continue
            }

            transitionCount++
            val nextStatesAll = LinkedHashMap<Pair<Int, Int>, MultiTableLatticeState>()

            val singleMeta = singleMarkOptions.map { opt ->
                val marks = listOf(InferredMarkPart(opt.mark, opt.weight))
                opt to evaluateMultiTableStepForMarks(
                    marks = marks,
                    overallObs = overallObs,
                    index = index,
                    subjectDelta = stepDelta,
                    isIsolated = isIsolated,
                    userWeights = userWeights,
                    cohortSignal = cohortSig,
                    debtMakeUp = debtMakeUp
                )
            }

            var hasUncontradictedSingle = false
            for (st in currentStates.values) {
                for ((opt, meta) in singleMeta) {
                    val n2 = st.n + opt.weight
                    if (n2 > maxN) continue
                    val s2 = st.s + opt.deltaSum
                    if (abs(round2Fraction(s2, n2, rMode) - nextAvg) >= 1e-6) continue
                    val stepCost = (opt.weight - 1) * 0.16 + meta.penalty
                    if (!meta.contradicted) hasUncontradictedSingle = true
                    if (EVIDENCE_DEBT_MAKEUP in meta.evidence) debtMakeUpMatchedAny = true
                    val cand = MultiTableLatticeState(
                        n = n2,
                        s = s2,
                        cost = st.cost + stepCost,
                        steps = st.steps + "${formatShortIso(currPt.dateIso)} ${fmt2(prevAvg)} → ${fmt2(nextAvg)}: +${opt.mark} (×${opt.weight})",
                        evidence = st.evidence + meta.evidence
                    )
                    val key = n2 to s2
                    val existing = nextStatesAll[key]
                    if (existing == null || cand.cost < existing.cost) {
                        nextStatesAll[key] = cand
                    }
                }
            }

            val needTwoMarks = nextStatesAll.isEmpty() ||
                !hasUncontradictedSingle ||
                userWeights.size >= 2 ||
                (userSubjW > 0 && nextStatesAll.keys.none { (n2, _) -> abs(n2 - userSubjW) <= 6 })

            if (needTwoMarks) {
                for (opt in twoMarkOptions) {
                    val marks = listOf(InferredMarkPart(opt.m1, opt.w1), InferredMarkPart(opt.m2, opt.w2))
                    val meta = evaluateMultiTableStepForMarks(
                        marks = marks,
                        overallObs = overallObs,
                        index = index,
                        subjectDelta = stepDelta,
                        isIsolated = isIsolated,
                        userWeights = userWeights,
                        cohortSignal = cohortSig,
                        debtMakeUp = debtMakeUp
                    )
                    if (meta.contradicted && hasUncontradictedSingle) continue
                    for (st in currentStates.values) {
                        val n2 = st.n + opt.deltaWeight
                        if (n2 > maxN) continue
                        val s2 = st.s + opt.deltaSum
                        if (abs(round2Fraction(s2, n2, rMode) - nextAvg) >= 1e-6) continue
                        val stepCost = 0.85 + (opt.deltaWeight - 2) * 0.14 + meta.penalty
                        if (EVIDENCE_DEBT_MAKEUP in meta.evidence) debtMakeUpMatchedAny = true
                        val cand = MultiTableLatticeState(
                            n = n2,
                            s = s2,
                            cost = st.cost + stepCost,
                            steps = st.steps + "${formatShortIso(currPt.dateIso)} ${fmt2(prevAvg)} → ${fmt2(nextAvg)}: +${opt.m1} (×${opt.w1}), +${opt.m2} (×${opt.w2})",
                            evidence = st.evidence + meta.evidence
                        )
                        val key = n2 to s2
                        val existing = nextStatesAll[key]
                        if (existing == null || cand.cost < existing.cost) {
                            nextStatesAll[key] = cand
                        }
                    }
                }
            }

            // Feature 1: Сужаем выжившие состояния на currPt с помощью Rank-Order Probe
            val nextStates = if (probeCurr?.tightenedByUser == true && nextStatesAll.isNotEmpty()) {
                val filtered = LinkedHashMap<Pair<Int, Int>, MultiTableLatticeState>()
                for ((k, st) in nextStatesAll) {
                    if (probeCurr.contains(st.s.toDouble() / st.n.toDouble())) {
                        filtered[k] = st.copy(evidence = st.evidence + EVIDENCE_RANK_ORDER)
                    }
                }
                if (filtered.isNotEmpty() && filtered.size < nextStatesAll.size) {
                    rankProbeEliminatedAny = true
                    filtered
                } else {
                    nextStatesAll
                }
            } else {
                nextStatesAll
            }

            if (nextStates.isNotEmpty()) {
                currentStates = nextStates
            } else {
                usedFallbackReset = true
                val resetPairs = findRationalLatticePairs(nextAvg, minN..maxN, rMode)
                val resetMap = LinkedHashMap<Pair<Int, Int>, MultiTableLatticeState>(resetPairs.size * 2)
                for ((n, s) in resetPairs) {
                    resetMap[n to s] = MultiTableLatticeState(
                        n = n,
                        s = s,
                        cost = 2.0,
                        steps = emptyList(),
                        evidence = baseInitEvidence
                    )
                }
                currentStates = resetMap
            }
        }

        if (currentStates.isEmpty()) {
            return invalidDeanonResult(latestAvg = latestAvg, snapshotsUsed = windowPoints.size)
        }

        val bestByN = LinkedHashMap<Int, MultiTableLatticeState>()
        for (st in currentStates.values) {
            val prev = bestByN[st.n]
            if (prev == null || st.cost < prev.cost - 1e-9) {
                bestByN[st.n] = st
            }
        }

        val finalStates = bestByN.values.sortedBy { it.n }
        val allFeasibleN = finalStates.map { it.n }
        val anchorN = userSubjW.takeIf { it > 0 }

        val focusedStates = if (anchorN != null) {
            val win = (anchorN - 5).coerceAtLeast(minN)..(anchorN + 5).coerceAtMost(maxN)
            val inWin = finalStates.filter { it.n in win }
            if (inWin.isNotEmpty()) inWin else finalStates.sortedBy { abs(it.n - anchorN) + it.cost }.take(6).sortedBy { it.n }
        } else {
            finalStates
        }

        fun finalRankScore(st: MultiTableLatticeState): Double {
            val residual = abs(st.s.toDouble() / st.n.toDouble() - latestAvg)
            val anchorTerm = if (anchorN != null) {
                abs(st.n - anchorN).toDouble() * 0.42
            } else {
                abs(st.n - 10).toDouble() * 0.03
            }
            return st.cost + anchorTerm + residual * 14.0
        }

        val best = focusedStates.minWithOrNull(
            compareBy<MultiTableLatticeState> { finalRankScore(it) }
                .thenBy { it.cost }
                .thenBy { it.n }
        ) ?: finalStates.first()

        val bestRankScore = finalRankScore(best)
        val topFeasibleN = focusedStates
            .filter { finalRankScore(it) <= bestRankScore + 1.4 }
            .map { it.n }
            .ifEmpty { listOf(best.n) }

        val evidenceList = buildList {
            addAll(best.evidence)
            if (anchorN != null && EVIDENCE_USER_JOURNAL !in best.evidence) {
                add(EVIDENCE_USER_JOURNAL)
            }
            if (isSubjSplit && EVIDENCE_SUBGROUP !in best.evidence) {
                add(EVIDENCE_SUBGROUP)
            }
            if (rankProbeEliminatedAny && EVIDENCE_RANK_ORDER !in best.evidence) {
                add(EVIDENCE_RANK_ORDER)
            }
            if (manualAnchorAppliedAny && EVIDENCE_MANUAL_ANCHOR !in best.evidence) {
                add(EVIDENCE_MANUAL_ANCHOR)
            }
        }

        val confidence = when {
            usedFallbackReset -> CONFIDENCE_MEDIUM
            allFeasibleN.size == 1 -> CONFIDENCE_EXACT
            manualAnchorAppliedAny && topFeasibleN.size <= 2 -> CONFIDENCE_EXACT
            transitionCount >= 1 && topFeasibleN.size == 1 && evidenceList.size >= 2 -> CONFIDENCE_EXACT
            transitionCount >= 2 && topFeasibleN.size <= 2 -> CONFIDENCE_EXACT
            transitionCount >= 1 && topFeasibleN.size <= 3 -> CONFIDENCE_HIGH
            anchorN != null && topFeasibleN.size <= 2 -> CONFIDENCE_HIGH
            else -> CONFIDENCE_MEDIUM
        }

        val bounds = computeMarkBounds(best.n, best.s)
        val comp = estimateTypicalComposition(best.n, best.s)

        return SubjectMarksDeanonResult(
            isValid = true,
            latestAvg = latestAvg,
            estimatedWeightSum = best.n,
            estimatedWeightedSum = best.s,
            feasibleNList = topFeasibleN,
            allLatticeFeasibleN = allFeasibleN,
            feasibleNFormatted = formatFeasibleNList(topFeasibleN, best.n),
            confidence = confidence,
            typicalComposition = comp?.formatted ?: "—",
            composition = comp,
            minFives = bounds.minFives,
            maxFives = bounds.maxFives,
            minTwos = bounds.minTwos,
            maxTwos = bounds.maxTwos,
            bounds = bounds,
            inferredTransitionSteps = best.steps,
            snapshotsUsed = windowPoints.size,
            evidenceTables = evidenceList,
            continuousWindowStartDate = windowStartDate,
            skippedLargeGapsCount = skippedGaps,
            hasManualAnchor = manualAnchorAppliedAny,
            subgroupMatched = isSubjSplit,
            isDebtMakeUp = debtMakeUpMatchedAny || EVIDENCE_DEBT_MAKEUP in evidenceList,
            rankProbeTightened = rankProbeEliminatedAny
        )
    }

    private data class MultiTableStepMeta(
        val penalty: Double,
        val evidence: Set<String>,
        val confirmed: Boolean,
        val contradicted: Boolean
    )

    private fun evaluateMultiTableStepForMarks(
        marks: List<InferredMarkPart>,
        overallObs: Map<RatingDeltaPeriod, TablePairObservation>,
        index: MultiTableSnapshotIndex,
        subjectDelta: Double,
        isIsolated: Boolean,
        userWeights: List<Int>,
        cohortSignal: CohortDaySignal?,
        debtMakeUp: PendingWorkDebt? = null
    ): MultiTableStepMeta {
        var penalty = 0.0
        val evidence = LinkedHashSet<String>()
        var anyConfirmed = false
        var anyContradicted = false

        for (p in listOf(RatingDeltaPeriod.MONTH, RatingDeltaPeriod.SEMESTER, RatingDeltaPeriod.YEAR)) {
            val ov = overallObs[p] ?: continue
            val check = scoreCandidateAgainstOverallTable(
                marks = marks,
                ovObs = ov,
                index = index,
                subjectDelta = subjectDelta,
                isIsolatedChange = isIsolated
            )
            penalty += check.penalty
            if (check.confirmed) {
                anyConfirmed = true
                evidence.add(evidenceNameForOverallPeriod(p))
            }
            if (check.contradicted) {
                anyContradicted = true
            }
        }

        val (uPen, uHit) = scoreCandidateAgainstUserWeights(marks, userWeights)
        penalty += uPen
        if (uHit) {
            evidence.add(EVIDENCE_USER_JOURNAL)
        }

        val (cPen, cHit) = scoreCandidateAgainstCohortWeight(marks, cohortSignal)
        penalty += cPen
        if (cHit) {
            evidence.add(EVIDENCE_CLASS_COHORT)
        }

        val (dPen, dHit) = scoreCandidateAgainstDebtMakeUp(marks, debtMakeUp)
        penalty += dPen
        if (dHit) {
            evidence.add(EVIDENCE_DEBT_MAKEUP)
        }

        return MultiTableStepMeta(
            penalty = penalty,
            evidence = evidence,
            confirmed = anyConfirmed,
            contradicted = anyContradicted
        )
    }

    private fun formatShortIso(iso: String): String {
        val clean = cleanIsoDate(iso)
        return if (clean.length == 10) "${clean.substring(8, 10)}.${clean.substring(5, 7)}" else clean
    }

    private data class CompactStudentMeta(
        var personId: String,
        var displayName: String,
        var profileId: Long,
        var isCurrentUser: Boolean
    )

    private fun isPlaceholderDisplayName(name: String): Boolean {
        val t = name.trim()
        return t.isBlank() ||
            t.startsWith("Ученик ") ||
            t.startsWith("Ученик #") ||
            t == "Одноклассник"
    }

    private fun periodShortCode(period: RatingDeltaPeriod): String = when (period) {
        RatingDeltaPeriod.YEAR -> "Y"
        RatingDeltaPeriod.SEMESTER -> "S"
        RatingDeltaPeriod.MONTH -> "M"
    }

    private fun periodFromShortCode(raw: String?): RatingDeltaPeriod = when (raw?.trim()?.uppercase(Locale.US)) {
        "Y", "YEAR" -> RatingDeltaPeriod.YEAR
        "S", "SEMESTER" -> RatingDeltaPeriod.SEMESTER
        "M", "MONTH" -> RatingDeltaPeriod.MONTH
        else -> RatingDeltaPeriod.fromId(raw)
    }

    /**
     * Компактная v2-сериализация для хранения целого учебного года (~220 дней × все предметы):
     * - Таблица учеников `u` хранит `personId`, `displayName`, `profileId`, `isCurrentUser` один раз.
     * - Каждый снимок `s` хранит только `[studentIdx, avg, rank]` на ученика (~11 байт).
     */
    fun serializeSnapshots(snapshots: List<ClassmateRatingSnapshot>): String {
        val studentIdxByKey = LinkedHashMap<String, Int>()
        val studentMetas = ArrayList<CompactStudentMeta>()

        for (snap in snapshots) {
            for (e in snap.entries) {
                val key = studentKey(e)
                val existingIdx = studentIdxByKey[key]
                if (existingIdx == null) {
                    studentIdxByKey[key] = studentMetas.size
                    studentMetas.add(
                        CompactStudentMeta(
                            personId = e.personId.trim(),
                            displayName = e.displayName.trim(),
                            profileId = e.profileId,
                            isCurrentUser = e.isCurrentUser
                        )
                    )
                } else {
                    val meta = studentMetas[existingIdx]
                    if (meta.personId.isBlank() && e.personId.isNotBlank()) {
                        meta.personId = e.personId.trim()
                    }
                    if (isPlaceholderDisplayName(meta.displayName) && !isPlaceholderDisplayName(e.displayName)) {
                        meta.displayName = e.displayName.trim()
                    }
                    if (meta.profileId <= 0L && e.profileId > 0L) {
                        meta.profileId = e.profileId
                    }
                    if (!meta.isCurrentUser && e.isCurrentUser) {
                        meta.isCurrentUser = true
                    }
                }
            }
        }

        val root = JsonObject()
        root.addProperty("v", 2)

        val uArr = JsonArray()
        for (meta in studentMetas) {
            val row = JsonArray()
            row.add(meta.personId)
            row.add(meta.displayName)
            row.add(meta.profileId)
            row.add(if (meta.isCurrentUser) 1 else 0)
            uArr.add(row)
        }
        root.add("u", uArr)

        val sArr = JsonArray()
        for (snap in snapshots) {
            val sObj = JsonObject()
            sObj.addProperty("d", snap.dateIso)
            sObj.addProperty("p", periodShortCode(snap.period))
            sObj.addProperty("k", snap.subjectKey)
            if (snap.recordedAtMs > 0L) {
                sObj.addProperty("t", snap.recordedAtMs)
            }
            val eArr = JsonArray()
            for (e in snap.entries) {
                val idx = studentIdxByKey[studentKey(e)] ?: continue
                val tuple = JsonArray()
                tuple.add(idx)
                tuple.add(round2(e.averageMark))
                tuple.add(e.rankPlace.coerceAtLeast(0))
                eArr.add(tuple)
            }
            if (eArr.size() > 0) {
                sObj.add("e", eArr)
                sArr.add(sObj)
            }
        }
        root.add("s", sArr)

        return root.toString()
    }

    fun deserializeSnapshots(raw: String?): List<ClassmateRatingSnapshot> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val parsedEl = JsonParser.parseString(raw)
            if (parsedEl != null && parsedEl.isJsonObject) {
                val root = parsedEl.asJsonObject
                val version = root.get("v")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                if (version >= 2 && root.has("s")) {
                    return deserializeCompactV2(root)
                }
            }
            deserializeLegacyV1(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun deserializeCompactV2(root: JsonObject): List<ClassmateRatingSnapshot> {
        val metas = ArrayList<CompactStudentMeta>()
        val uArr = root.get("u")?.takeIf { it.isJsonArray }?.asJsonArray
        if (uArr != null) {
            for (el in uArr) {
                if (!el.isJsonArray) {
                    metas.add(CompactStudentMeta("", "", 0L, false))
                    continue
                }
                val row = el.asJsonArray
                val pid = if (row.size() > 0 && !row[0].isJsonNull) row[0].asString.orEmpty().trim() else ""
                val name = if (row.size() > 1 && !row[1].isJsonNull) row[1].asString.orEmpty().trim() else ""
                val profId = if (row.size() > 2 && !row[2].isJsonNull) runCatching { row[2].asLong }.getOrDefault(0L) else 0L
                val isMe = if (row.size() > 3 && !row[3].isJsonNull) {
                    runCatching { row[3].asInt != 0 }.getOrElse { runCatching { row[3].asBoolean }.getOrDefault(false) }
                } else false
                metas.add(CompactStudentMeta(pid, name, profId, isMe))
            }
        }

        val sArr = root.get("s")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val list = ArrayList<ClassmateRatingSnapshot>(sArr.size())
        for (snapEl in sArr) {
            if (!snapEl.isJsonObject) continue
            val sObj = snapEl.asJsonObject
            val dateIso = cleanIsoDate(sObj.get("d")?.takeIf { !it.isJsonNull }?.asString.orEmpty())
            if (dateIso.isBlank()) continue
            val period = periodFromShortCode(sObj.get("p")?.takeIf { !it.isJsonNull }?.asString)
            val subjectKey = normalizeSubjectKey(sObj.get("k")?.takeIf { !it.isJsonNull }?.asString)
            val recordedAtMs = sObj.get("t")?.takeIf { !it.isJsonNull }?.let { runCatching { it.asLong }.getOrDefault(0L) } ?: 0L
            val eArr = sObj.get("e")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue

            val entries = ArrayList<ClassmateRatingSnapshotEntry>(eArr.size())
            for (eEl in eArr) {
                if (eEl.isJsonArray) {
                    val tuple = eEl.asJsonArray
                    if (tuple.size() < 2) continue
                    val idx = runCatching { tuple[0].asInt }.getOrDefault(-1)
                    val avg = runCatching { tuple[1].asDouble }.getOrDefault(0.0)
                    if (!avg.isFinite() || avg <= 0.0) continue
                    val rank = if (tuple.size() > 2 && !tuple[2].isJsonNull) {
                        runCatching { tuple[2].asInt }.getOrDefault(0).coerceAtLeast(0)
                    } else 0
                    val meta = metas.getOrNull(idx) ?: continue
                    entries.add(
                        ClassmateRatingSnapshotEntry(
                            personId = meta.personId,
                            displayName = meta.displayName,
                            averageMark = round2(avg),
                            rankPlace = rank,
                            isCurrentUser = meta.isCurrentUser,
                            profileId = meta.profileId
                        )
                    )
                } else if (eEl.isJsonObject) {
                    val eo = eEl.asJsonObject
                    val avg = eo.get("a")?.takeIf { !it.isJsonNull }?.let { runCatching { it.asDouble }.getOrDefault(0.0) } ?: 0.0
                    if (!avg.isFinite() || avg <= 0.0) continue
                    val pid = eo.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty().trim()
                    val rank = eo.get("r")?.takeIf { !it.isJsonNull }?.let { runCatching { it.asInt }.getOrDefault(0) } ?: 0
                    entries.add(
                        ClassmateRatingSnapshotEntry(
                            personId = pid,
                            displayName = "",
                            averageMark = round2(avg),
                            rankPlace = rank.coerceAtLeast(0),
                            isCurrentUser = false,
                            profileId = 0L
                        )
                    )
                }
            }
            if (entries.isEmpty()) continue
            list.add(
                ClassmateRatingSnapshot(
                    dateIso = dateIso,
                    period = period,
                    subjectKey = subjectKey,
                    entries = entries,
                    recordedAtMs = recordedAtMs
                )
            )
        }
        return trimAllSeries(list)
    }

    private fun deserializeLegacyV1(raw: String): List<ClassmateRatingSnapshot> {
        val dto = gson.fromJson(raw, SnapshotEnvelopeDto::class.java) ?: return emptyList()
        val list = dto.snapshots.orEmpty().mapNotNull { snapDto ->
            if (snapDto == null) return@mapNotNull null
            val dateIso = cleanIsoDate(snapDto.dateIso.orEmpty())
            if (dateIso.isBlank()) return@mapNotNull null
            val period = RatingDeltaPeriod.fromId(snapDto.period)
            val subjectKey = normalizeSubjectKey(snapDto.subjectKey)
            val entries = snapDto.entries.orEmpty().mapNotNull { eDto ->
                if (eDto == null) return@mapNotNull null
                val avg = eDto.averageMark ?: return@mapNotNull null
                if (!avg.isFinite() || avg <= 0.0) return@mapNotNull null
                ClassmateRatingSnapshotEntry(
                    personId = eDto.personId.orEmpty().trim(),
                    displayName = eDto.displayName.orEmpty().trim(),
                    averageMark = round2(avg),
                    rankPlace = (eDto.rankPlace ?: 0).coerceAtLeast(0),
                    isCurrentUser = eDto.isCurrentUser ?: false,
                    profileId = eDto.profileId ?: 0L
                )
            }
            if (entries.isEmpty()) return@mapNotNull null
            ClassmateRatingSnapshot(
                dateIso = dateIso,
                period = period,
                subjectKey = subjectKey,
                entries = entries,
                recordedAtMs = snapDto.recordedAtMs ?: 0L
            )
        }
        return trimAllSeries(list)
    }

    fun clear(context: Context?) {
        synchronized(lock) {
            inMemorySnapshots = emptyList()
            inMemoryLoaded = false
            loadedFilesDirPath = null
            inMemoryManualAnchors = emptyList()
            manualAnchorsLoaded = false
            val appCtx = context?.applicationContext ?: context
            if (appCtx != null) {
                runCatching {
                    val file = File(appCtx.filesDir, HISTORY_FILE_NAME)
                    if (file.exists()) file.delete()
                    val tmp = File(appCtx.filesDir, "$HISTORY_FILE_NAME.tmp")
                    if (tmp.exists()) tmp.delete()
                }
                runCatching {
                    appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        ?.edit()
                        ?.remove(KEY_SNAPSHOTS_JSON)
                        ?.apply()
                }
                runCatching {
                    appCtx.getSharedPreferences(MANUAL_ANCHORS_PREFS_NAME, Context.MODE_PRIVATE)
                        ?.edit()
                        ?.remove(KEY_MANUAL_ANCHORS_JSON)
                        ?.apply()
                }
            }
        }
    }

    fun resetForTests() {
        synchronized(lock) {
            inMemorySnapshots = emptyList()
            inMemoryLoaded = false
            loadedFilesDirPath = null
            inMemoryManualAnchors = emptyList()
            manualAnchorsLoaded = false
        }
    }

    // ==================== Private helpers ====================

    private fun trajectoryStateKey(sum: Int, weight: Int): Long =
        (sum.toLong() shl 16) or (weight.toLong() and 0xFFFFL)

    private fun coupledStateKey(
        yS: Int,
        yW: Int,
        sS: Int,
        sW: Int,
        mS: Int,
        mW: Int
    ): Long =
        ((yS.toLong() and 0x7FFL) shl 49) or
            ((yW.toLong() and 0x1FFL) shl 40) or
            ((sS.toLong() and 0x7FFL) shl 29) or
            ((sW.toLong() and 0x1FFL) shl 20) or
            ((mS.toLong() and 0x7FFL) shl 9) or
            (mW.toLong() and 0x1FFL)

    private fun stateKeyOf(st: CoupledBeamState): Long = coupledStateKey(
        yS = st.sum,
        yW = st.weight,
        sS = if (st.semActive) st.semSum else 0,
        sW = if (st.semActive) st.semWeight else 0,
        mS = if (st.monthActive) st.monthSum else 0,
        mW = if (st.monthActive) st.monthWeight else 0
    )

    private fun markWeightSlot(mark: Int, weight: Int): Int =
        ((mark - 2).coerceIn(0, 3)) * 5 + ((weight - 1).coerceIn(0, 4))

    private fun slotMark(slot: Int): Int = (slot / 5) + 2

    private fun slotWeight(slot: Int): Int = (slot % 5) + 1

    private fun qIdx(q: Int, slot: Int): Int = q * SLOTS_PER_QUADRANT + slot

    private fun qInSem(q: Int): Boolean = q == Q_11 || q == Q_10

    private fun qInMonth(q: Int): Boolean = q == Q_11 || q == Q_01

    private fun migrateMonthToOld(counts: ShortArray): ShortArray {
        val next = counts.copyOf()
        for (s in 0 until SLOTS_PER_QUADRANT) {
            val c11 = next[Q_11 * SLOTS_PER_QUADRANT + s].toInt()
            if (c11 > 0) {
                next[Q_10 * SLOTS_PER_QUADRANT + s] = (next[Q_10 * SLOTS_PER_QUADRANT + s].toInt() + c11).toShort()
                next[Q_11 * SLOTS_PER_QUADRANT + s] = 0
            }
            val c01 = next[Q_01 * SLOTS_PER_QUADRANT + s].toInt()
            if (c01 > 0) {
                next[Q_00 * SLOTS_PER_QUADRANT + s] = (next[Q_00 * SLOTS_PER_QUADRANT + s].toInt() + c01).toShort()
                next[Q_01 * SLOTS_PER_QUADRANT + s] = 0
            }
        }
        return next
    }

    private fun migrateSemToOld(counts: ShortArray): ShortArray {
        val next = counts.copyOf()
        for (s in 0 until SLOTS_PER_QUADRANT) {
            val c11 = next[Q_11 * SLOTS_PER_QUADRANT + s].toInt()
            if (c11 > 0) {
                next[Q_01 * SLOTS_PER_QUADRANT + s] = (next[Q_01 * SLOTS_PER_QUADRANT + s].toInt() + c11).toShort()
                next[Q_11 * SLOTS_PER_QUADRANT + s] = 0
            }
            val c10 = next[Q_10 * SLOTS_PER_QUADRANT + s].toInt()
            if (c10 > 0) {
                next[Q_00 * SLOTS_PER_QUADRANT + s] = (next[Q_00 * SLOTS_PER_QUADRANT + s].toInt() + c10).toShort()
                next[Q_10 * SLOTS_PER_QUADRANT + s] = 0
            }
        }
        return next
    }

    private fun totalTrackedMarks(counts: ShortArray): Int {
        var total = 0
        for (i in counts.indices) total += counts[i].toInt()
        return total
    }

    private fun seedMidYearQuadrantCounts(
        priW: Int,
        priS: Int,
        semW: Int,
        monthW: Int
    ): ShortArray {
        val counts = ShortArray(QUADRANT_ARRAY_SIZE)
        val comp = estimateTypicalComposition(priW, priS) ?: return counts
        val effSemW = if (semW > 0) semW.coerceAtMost(priW) else priW
        val effMonthW = if (monthW > 0) monthW.coerceAtMost(effSemW) else effSemW
        val q11Target = effMonthW
        val q10Target = (effSemW - effMonthW).coerceAtLeast(0)

        var remQ11 = q11Target
        var remQ10 = q10Target
        val marksToPlace = intArrayOf(5, 4, 3, 2)
        val markCounts = intArrayOf(comp.count5, comp.count4, comp.count3, comp.count2)
        // Distribute marks proportionally across Q_11, Q_10, Q_00
        for (idx in marksToPlace.indices) {
            val m = marksToPlace[idx]
            var c = markCounts[idx]
            if (c <= 0) continue
            val slot = markWeightSlot(m, 1)
            val toQ11 = minOf(c, ((c.toDouble() * q11Target / priW.coerceAtLeast(1)).roundToInt()).coerceAtMost(remQ11))
            if (toQ11 > 0) {
                counts[qIdx(Q_11, slot)] = (counts[qIdx(Q_11, slot)].toInt() + toQ11).toShort()
                c -= toQ11
                remQ11 -= toQ11
            }
            val toQ10 = minOf(c, ((c.toDouble() * q10Target / priW.coerceAtLeast(1)).roundToInt()).coerceAtMost(remQ10))
            if (toQ10 > 0) {
                counts[qIdx(Q_10, slot)] = (counts[qIdx(Q_10, slot)].toInt() + toQ10).toShort()
                c -= toQ10
                remQ10 -= toQ10
            }
            if (c > 0) {
                val extra11 = minOf(c, remQ11)
                if (extra11 > 0) {
                    counts[qIdx(Q_11, slot)] = (counts[qIdx(Q_11, slot)].toInt() + extra11).toShort()
                    c -= extra11
                    remQ11 -= extra11
                }
                val extra10 = minOf(c, remQ10)
                if (extra10 > 0) {
                    counts[qIdx(Q_10, slot)] = (counts[qIdx(Q_10, slot)].toInt() + extra10).toShort()
                    c -= extra10
                    remQ10 -= extra10
                }
                if (c > 0) {
                    counts[qIdx(Q_00, slot)] = (counts[qIdx(Q_00, slot)].toInt() + c).toShort()
                }
            }
        }
        return counts
    }

    private fun unweightedScopeStats(counts: ShortArray, isSemScope: Boolean): Pair<Int, Int> {
        var unwSum = 0
        var unwCnt = 0
        val qA = Q_11
        val qB = if (isSemScope) Q_10 else Q_01
        val offA = qA * SLOTS_PER_QUADRANT
        val offB = qB * SLOTS_PER_QUADRANT
        for (s in 0 until SLOTS_PER_QUADRANT) {
            val c = counts[offA + s].toInt() + counts[offB + s].toInt()
            if (c > 0) {
                unwCnt += c
                unwSum += slotMark(s) * c
            }
        }
        return unwSum to unwCnt
    }

    private fun markValuePriorCost(mark: Int): Double = when (mark) {
        5 -> 0.00
        4 -> 0.00
        3 -> 0.06
        2 -> 0.14
        else -> 0.20
    }

    private fun markWeightPriorCost(weight: Int, isInitialDay: Boolean): Double {
        val base = when (weight) {
            1 -> 0.00
            2 -> 0.65
            3 -> 1.30
            4 -> 2.15
            5 -> 2.85
            else -> 3.20
        }
        return if (isInitialDay && weight > 1) base + 0.22 else base
    }

    private fun round3(value: Double): Double {
        if (!value.isFinite()) return 0.0
        val sign = if (value < 0.0) -1.0 else 1.0
        return sign * floor(abs(value) * 1000.0 + 0.5 + 1e-9) / 1000.0
    }

    private fun matchesRoundedAvg(sum: Int, weight: Int, roundedTarget: Double): Boolean {
        if (weight <= 0 || sum < 2 * weight || sum > 5 * weight) return false
        val exact = sum.toDouble() / weight.toDouble()
        val diff = abs(exact - roundedTarget)
        if (diff > TRAJECTORY_HARD_TOL) return false
        if (diff <= 0.0049) return true
        if (abs(round2(exact) - roundedTarget) < 1e-6) return true
        if (diff <= TRAJECTORY_MATCH_TOL) return true
        return abs(round2(round3(exact)) - roundedTarget) < 1e-6
    }

    private fun roundingBoundaryPenalty(sum: Int, weight: Int, roundedTarget: Double): Double {
        val exact = sum.toDouble() / weight.toDouble()
        val diff = abs(exact - roundedTarget)
        if (diff <= 0.0049 || abs(round2(exact) - roundedTarget) < 1e-6) return 0.0
        if (diff <= TRAJECTORY_MATCH_TOL) return 0.25
        return 0.65
    }

    private fun computeCohortSignalsByDate(
        orderedSubjectSnaps: List<ClassmateRatingSnapshot>
    ): Map<String, CohortDaySignal> =
        inferCohortSignalsForSubject(orderedSubjectSnaps, priorWeightEstimate = 0)

    private fun detectSemAliasedToYear(
        priByDate: Map<String, Double>,
        semByDate: Map<String, Double>
    ): Boolean {
        if (priByDate.isEmpty() || semByDate.isEmpty()) return false
        var hasAutumn = false
        var hasSpring = false
        for (d in semByDate.keys) {
            if (d.length < 7) continue
            val m = d.substring(5, 7).toIntOrNull() ?: continue
            if (m in 9..12) hasAutumn = true
            if (m in 1..5) hasSpring = true
        }
        if (!hasAutumn || !hasSpring) return false
        var springOverlapCount = 0
        var prevSpringPri = -1.0
        var springPriChanged = false
        for ((d, semVal) in semByDate) {
            if (d.length < 7 || semVal < 1.95) continue
            val m = d.substring(5, 7).toIntOrNull() ?: continue
            if (m !in 1..5) continue
            val priVal = priByDate[d] ?: continue
            if (priVal < 1.95) continue
            springOverlapCount++
            if (abs(semVal - priVal) >= 1e-6) return false
            if (prevSpringPri >= 1.95 && abs(priVal - prevSpringPri) >= DELTA_EPS) {
                springPriChanged = true
            }
            prevSpringPri = priVal
        }
        return springOverlapCount >= 2 && springPriChanged
    }

    private data class ActiveDatedMark(
        val dateIso: String,
        val epochDay: Long,
        val mark: Int,
        val weight: Int
    )

    private fun collectActiveDatedMarksFromTail(tail: TrajectoryNode?): List<ActiveDatedMark> {
        if (tail == null) return emptyList()
        val nodes = collectTrajectoryNodes(tail)
        val lastResetIdx = nodes.indexOfLast { it.event.kind == TrajectoryEventKind.PERIOD_RESET }
        val startIdx = if (lastResetIdx >= 0) lastResetIdx else 0
        val active = ArrayList<ActiveDatedMark>(nodes.size)
        for (i in startIdx until nodes.size) {
            val node = nodes[i]
            val ev = node.event
            when (ev.kind) {
                TrajectoryEventKind.ADDED,
                TrajectoryEventKind.NEUTRAL_INFERRED,
                TrajectoryEventKind.PERIOD_RESET -> {
                    for (part in ev.marks) {
                        active.add(ActiveDatedMark(ev.dateIso, node.epochDay, part.mark, part.weight))
                    }
                }
                TrajectoryEventKind.EDITED -> {
                    val prev = ev.previousMark
                    val replacement = ev.marks.firstOrNull()
                    if (prev != null && replacement != null) {
                        val idx = active.indexOfLast { it.mark == prev.mark && it.weight == prev.weight }
                        if (idx >= 0) {
                            active[idx] = active[idx].copy(mark = replacement.mark, weight = replacement.weight)
                        } else {
                            active.add(ActiveDatedMark(ev.dateIso, node.epochDay, replacement.mark, replacement.weight))
                        }
                    }
                }
                TrajectoryEventKind.DELETED -> {
                    val prev = ev.previousMark
                    if (prev != null) {
                        val idx = active.indexOfLast { it.mark == prev.mark && it.weight == prev.weight }
                        if (idx >= 0) active.removeAt(idx)
                    } else if (ev.cumulativeWeight == 0) {
                        active.clear()
                    }
                }
            }
        }
        return active
    }

    private fun findBestLatticeAnchorForAux(
        targetAvg: Double,
        preferredW: Int,
        maxW: Int,
        minW: Int = 1
    ): Pair<Int, Int>? {
        val hi = maxW.coerceAtLeast(minW)
        val pairs = findRationalLatticePairs(targetAvg, minW..hi)
        if (pairs.isEmpty()) return null
        return pairs.minWithOrNull(
            compareBy<Pair<Int, Int>> { (n, s) ->
                abs(n - preferredW) * 0.06 + roundingBoundaryPenalty(s, n, targetAvg)
            }.thenBy { it.first }
        )
    }

    private fun topLatticeAnchorsForAux(
        targetAvg: Double,
        preferredW: Int,
        maxW: Int,
        limit: Int = 4,
        minW: Int = 1
    ): List<Pair<Int, Int>> {
        val hi = maxW.coerceAtLeast(minW)
        val pairs = findRationalLatticePairs(targetAvg, minW..hi)
        if (pairs.isEmpty()) return emptyList()
        return pairs.sortedWith(
            compareBy<Pair<Int, Int>> { (n, s) ->
                abs(n - preferredW) * 0.06 + roundingBoundaryPenalty(s, n, targetAvg)
            }.thenBy { it.first }
        ).take(limit)
    }

    private fun evaluateSingleAux(
        auxPeriod: RatingDeltaPeriod,
        auxIsSubset: Boolean,
        isAliasedToPrimary: Boolean,
        wasActive: Boolean,
        curS: Int,
        curW: Int,
        obs: Double,
        prevObs: Double,
        prevDate: String,
        currDate: String,
        currEpoch: Long,
        firstStepEpoch: Long,
        startedFromZero: Boolean,
        parentPriS: Int,
        parentPriW: Int,
        newPriS: Int,
        newPriW: Int,
        dS: Int,
        dW: Int,
        addS: Int,
        addW: Int,
        unwDeltaSum: Int,
        unwDeltaCnt: Int,
        counts: ShortArray,
        parentTail: TrajectoryNode?,
        maxW: Int,
        excludeExitQ: Int = -1,
        excludeExitSlot: Int = -1
    ): SingleAuxEvalResult {
        val isSemScope = (auxPeriod == RatingDeltaPeriod.SEMESTER)

        // 1) Missing observation on this date: evolve latent accumulator deterministically
        if (obs < 0.0) {
            if (!wasActive) {
                val nS = if (auxIsSubset) (curS + dS).coerceAtLeast(0) else newPriS
                val nW = if (auxIsSubset) (curW + dW).coerceAtLeast(0) else newPriW
                return SingleAuxEvalResult(false, nS, nW, counts, 0.0, false, false)
            }
            val nW = (curW + dW).coerceAtLeast(0)
            val nS = if (nW == 0) 0 else (curS + dS).coerceAtLeast(0)
            return SingleAuxEvalResult(true, nS, nW, counts, 0.0, false, false)
        }

        // 2) Aliased SEMESTER == YEAR guard
        if (isAliasedToPrimary) {
            val ok = newPriW >= 1 && matchesRoundedAvg(newPriS, newPriW, obs)
            val pen = if (ok) roundingBoundaryPenalty(newPriS, newPriW, obs) else TRAJECTORY_AUX_DESYNC_COST
            return SingleAuxEvalResult(true, newPriS, newPriW, counts, pen, false, !ok)
        }

        // 3) Zero observation (OBS_ZERO)
        if (obs < 1.95) {
            val nW = (curW + dW).coerceAtLeast(0)
            if (nW == 0) {
                val confirmed = wasActive && curW > 0 && (curS != parentPriS || curW != parentPriW)
                return SingleAuxEvalResult(true, 0, 0, counts, 0.0, confirmed, false)
            }
            val isBoundary = prevDate.isNotBlank() && isPeriodBoundary(prevDate, currDate, auxPeriod)
            val canRollEmpty = auxPeriod == RatingDeltaPeriod.MONTH && addW == 0 && (
                !startedFromZero || (currEpoch != Long.MIN_VALUE && firstStepEpoch != Long.MIN_VALUE && currEpoch - firstStepEpoch >= 28L)
                )
            if (auxIsSubset && addW == 0 && (isBoundary || canRollEmpty || !wasActive)) {
                val migrated = if (isSemScope) migrateSemToOld(counts) else migrateMonthToOld(counts)
                return SingleAuxEvalResult(true, 0, 0, migrated, 0.05, false, false)
            }
            if (wasActive && nW >= 2 && newPriW > 0) {
                // Transient 1-day API 0.0 glitch on aux
                return SingleAuxEvalResult(true, (curS + dS).coerceAtLeast(0), nW, counts, TRAJECTORY_AUX_TRANSIENT_ZERO_COST, false, false)
            }
            val migrated = if (auxIsSubset) {
                if (isSemScope) migrateSemToOld(counts) else migrateMonthToOld(counts)
            } else {
                counts
            }
            return SingleAuxEvalResult(true, 0, 0, migrated, TRAJECTORY_AUX_DESYNC_COST, false, true)
        }

        // 4) Lazy mid-year activation (!wasActive && obs >= 1.95)
        if (!wasActive) {
            if (auxIsSubset && auxPeriod == RatingDeltaPeriod.MONTH) {
                val activeDated = collectActiveDatedMarksFromTail(parentTail)
                if (activeDated.isNotEmpty() && currEpoch != Long.MIN_VALUE) {
                    var rollS = 0
                    var rollW = 0
                    var calS = 0
                    var calW = 0
                    val monthPrefix = if (currDate.length >= 7) currDate.substring(0, 7) else ""
                    for (m in activeDated) {
                        if (m.epochDay != Long.MIN_VALUE && m.epochDay > currEpoch - 30L) {
                            rollS += m.mark * m.weight
                            rollW += m.weight
                        }
                        if (monthPrefix.isNotEmpty() && m.dateIso.startsWith(monthPrefix)) {
                            calS += m.mark * m.weight
                            calW += m.weight
                        }
                    }
                    // Candidate A: exact 30-day rolling lock
                    val rW = rollW + dW
                    val rS = rollS + dS
                    if (rW >= 1 && matchesRoundedAvg(rS, rW, obs)) {
                        val migrated = if (rollW == 0) migrateMonthToOld(counts) else counts
                        return SingleAuxEvalResult(true, rS, rW, migrated, roundingBoundaryPenalty(rS, rW, obs), false, false)
                    }
                    // Candidate B: exact calendar-month lock
                    val cW = calW + dW
                    val cS = calS + dS
                    if (cW >= 1 && matchesRoundedAvg(cS, cW, obs)) {
                        val migrated = if (calW == 0) migrateMonthToOld(counts) else counts
                        return SingleAuxEvalResult(true, cS, cW, migrated, 0.05 + roundingBoundaryPenalty(cS, cW, obs), false, false)
                    }
                }
                // Candidate C: fresh month reset on today's added mark
                if (addW > 0 && matchesRoundedAvg(addS, addW, obs)) {
                    val migrated = migrateMonthToOld(counts)
                    return SingleAuxEvalResult(true, addS, addW, migrated, 0.10 + roundingBoundaryPenalty(addS, addW, obs), false, false)
                }
                // Candidate D: direct sync with primary
                if (newPriW >= 1 && matchesRoundedAvg(newPriS, newPriW, obs)) {
                    return SingleAuxEvalResult(true, newPriS, newPriW, counts, 0.15 + roundingBoundaryPenalty(newPriS, newPriW, obs), false, false)
                }
                val anchor = findBestLatticeAnchorForAux(
                    targetAvg = obs,
                    preferredW = defaultSubjectWeightCountFor(RatingDeltaPeriod.MONTH),
                    maxW = minOf(45, maxOf(1, newPriW))
                )
                if (anchor != null) {
                    return SingleAuxEvalResult(true, anchor.second, anchor.first, counts, 0.35 + roundingBoundaryPenalty(anchor.second, anchor.first, obs), false, false)
                }
            } else if (auxIsSubset && auxPeriod == RatingDeltaPeriod.SEMESTER) {
                if (newPriW >= 1 && matchesRoundedAvg(newPriS, newPriW, obs)) {
                    return SingleAuxEvalResult(true, newPriS, newPriW, counts, roundingBoundaryPenalty(newPriS, newPriW, obs), false, false)
                }
                val activeDated = collectActiveDatedMarksFromTail(parentTail)
                val currM = if (currDate.length >= 7) currDate.substring(5, 7).toIntOrNull() else null
                if (activeDated.isNotEmpty() && currM != null) {
                    val isSpring = currM in 1..8
                    var termS = 0
                    var termW = 0
                    for (m in activeDated) {
                        val mm = if (m.dateIso.length >= 7) m.dateIso.substring(5, 7).toIntOrNull() else null
                        if (mm != null && ((isSpring && mm in 1..8) || (!isSpring && mm in 9..12))) {
                            termS += m.mark * m.weight
                            termW += m.weight
                        }
                    }
                    val tW = termW + dW
                    val tS = termS + dS
                    if (tW >= 1 && matchesRoundedAvg(tS, tW, obs)) {
                        val migrated = if (termW == 0) migrateSemToOld(counts) else counts
                        return SingleAuxEvalResult(true, tS, tW, migrated, 0.05 + roundingBoundaryPenalty(tS, tW, obs), false, false)
                    }
                }
                if (addW > 0 && matchesRoundedAvg(addS, addW, obs)) {
                    val migrated = migrateSemToOld(counts)
                    return SingleAuxEvalResult(true, addS, addW, migrated, 0.15 + roundingBoundaryPenalty(addS, addW, obs), false, false)
                }
                val anchor = findBestLatticeAnchorForAux(
                    targetAvg = obs,
                    preferredW = defaultSubjectWeightCountFor(RatingDeltaPeriod.SEMESTER),
                    maxW = minOf(45, maxOf(1, newPriW))
                )
                if (anchor != null) {
                    return SingleAuxEvalResult(true, anchor.second, anchor.first, counts, 0.35 + roundingBoundaryPenalty(anchor.second, anchor.first, obs), false, false)
                }
            } else {
                // Superset aux activation (e.g., YEAR aux when primary is SEMESTER/MONTH)
                if (newPriW >= 1 && matchesRoundedAvg(newPriS, newPriW, obs)) {
                    return SingleAuxEvalResult(true, newPriS, newPriW, counts, roundingBoundaryPenalty(newPriS, newPriW, obs), false, false)
                }
                val anchor = findBestLatticeAnchorForAux(
                    targetAvg = obs,
                    preferredW = defaultSubjectWeightCountFor(auxPeriod).coerceAtLeast(newPriW),
                    maxW = minOf(maxW, 60),
                    minW = newPriW.coerceAtLeast(1)
                )
                if (anchor != null) {
                    return SingleAuxEvalResult(true, anchor.second, anchor.first, counts, 0.35 + roundingBoundaryPenalty(anchor.second, anchor.first, obs), false, false)
                }
            }
        }

        // 5) Active positive auxiliary observation — evaluate Branches P1..P6
        val distinctAccum = (curS != parentPriS || curW != parentPriW)
        val auxObsChanged = prevObs >= 1.95 && abs(obs - prevObs) >= DELTA_EPS
        val auxShiftedOrUpdated = auxObsChanged || dW != 0 || dS != 0

        // Branch P1 — Direct Coupled Evolution (fast path)
        val directW = curW + dW
        val directS = curS + dS
        if (directW >= 1 && matchesRoundedAvg(directS, directW, obs)) {
            val pen = roundingBoundaryPenalty(directS, directW, obs)
            val confirmed = distinctAccum && auxShiftedOrUpdated
            return SingleAuxEvalResult(true, directS, directW, counts, pen, confirmed, false)
        }

        var bestResult: SingleAuxEvalResult? = null
        fun consider(cand: SingleAuxEvalResult) {
            if (bestResult == null || cand.costDelta < bestResult!!.costDelta - 1e-9) {
                bestResult = cand
            }
        }

        // Branch P2 — PERIOD_RESET on Auxiliary Series (SEMESTER term/module reset or MONTH calendar reset)
        if (auxIsSubset && addW > 0 && matchesRoundedAvg(addS, addW, obs)) {
            val isBoundary = prevDate.isNotBlank() && isPeriodBoundary(prevDate, currDate, auxPeriod)
            val pen = roundingBoundaryPenalty(addS, addW, obs)
            if (auxPeriod == RatingDeltaPeriod.MONTH && isBoundary) {
                consider(
                    SingleAuxEvalResult(
                        active = true,
                        sum = addS,
                        weight = addW,
                        counts = migrateMonthToOld(counts),
                        costDelta = 0.10 + pen,
                        confirmed = true,
                        usedDesync = false
                    )
                )
            } else if (auxPeriod == RatingDeltaPeriod.SEMESTER) {
                if (isBoundary) {
                    consider(
                        SingleAuxEvalResult(
                            active = true,
                            sum = addS,
                            weight = addW,
                            counts = migrateSemToOld(counts),
                            costDelta = 0.15 + pen,
                            confirmed = true,
                            usedDesync = false
                        )
                    )
                } else if (curW >= 4) {
                    // Mid-autumn/spring 5+1 modular trimester reset
                    consider(
                        SingleAuxEvalResult(
                            active = true,
                            sum = addS,
                            weight = addW,
                            counts = migrateSemToOld(counts),
                            costDelta = TRAJECTORY_AUX_MODULAR_SEM_RESET_COST + pen,
                            confirmed = false,
                            usedDesync = false
                        )
                    )
                }
            }
        }

        // Branch P3 — Rolling-30 Exit (for MONTH only!)
        if (auxIsSubset && auxPeriod == RatingDeltaPeriod.MONTH && curW >= 2) {
            val prevMonthEpoch = parseIsoEpochDay(prevDate)
            val horizonLow = if (prevMonthEpoch != null) prevMonthEpoch - 31L else currEpoch - 36L
            val horizonHigh = if (currEpoch != Long.MIN_VALUE) currEpoch - 28L else Long.MIN_VALUE
            val activeDated = if (currEpoch != Long.MIN_VALUE) collectActiveDatedMarksFromTail(parentTail) else emptyList()

            // Collect horizon marks (30-day Echo Confirmation!)
            val horizonSlots = ArrayList<Int>(4)
            if (currEpoch != Long.MIN_VALUE) {
                for (m in activeDated) {
                    if (m.epochDay != Long.MIN_VALUE && m.epochDay in (horizonLow + 1L)..horizonHigh) {
                        val sl = markWeightSlot(m.mark, m.weight)
                        horizonSlots.add(sl)
                    }
                }
            }

            // 3a) Single-mark rolling-30 exit from Q_11 or Q_01
            val allowEarlyExit = !startedFromZero ||
                (currEpoch != Long.MIN_VALUE && firstStepEpoch != Long.MIN_VALUE && currEpoch - firstStepEpoch >= 14L)
            val monthQuads = intArrayOf(Q_01, Q_11) // prefer exiting older-semester Q_01 before Q_11
            for (q in monthQuads) {
                val baseOff = q * SLOTS_PER_QUADRANT
                for (sl in 0 until SLOTS_PER_QUADRANT) {
                    val cnt = counts[baseOff + sl].toInt()
                    val available = if (q == excludeExitQ && sl == excludeExitSlot) cnt - 1 else cnt
                    if (available <= 0) continue
                    val isHorizon = sl in horizonSlots
                    if (!isHorizon && !allowEarlyExit) continue
                    val exitW = slotWeight(sl)
                    val exitS = slotMark(sl) * exitW
                    val nW = curW - exitW + dW
                    val nS = curS - exitS + dS
                    if (nW >= 1 && matchesRoundedAvg(nS, nW, obs)) {
                        val baseExitCost = when {
                            isHorizon -> TRAJECTORY_AUX_ROLLING30_EXIT_COST
                            slotMark(sl) == 2 -> TRAJECTORY_AUX_EARLY_EXIT_COST
                            else -> TRAJECTORY_AUX_EARLY_EXIT_COST + 0.85
                        }
                        val exitCost = baseExitCost +
                            roundingBoundaryPenalty(nS, nW, obs)
                        if (bestResult == null || exitCost < bestResult!!.costDelta - 1e-9) {
                            val migrated = counts.copyOf()
                            migrated[baseOff + sl] = (cnt - 1).toShort()
                            val targetQ = if (q == Q_11) Q_10 else Q_00
                            migrated[targetQ * SLOTS_PER_QUADRANT + sl] =
                                (migrated[targetQ * SLOTS_PER_QUADRANT + sl].toInt() + 1).toShort()
                            consider(
                                SingleAuxEvalResult(
                                    active = true,
                                    sum = nS,
                                    weight = nW,
                                    counts = migrated,
                                    costDelta = exitCost,
                                    confirmed = isHorizon && (dW != 0 || dS != 0),
                                    usedDesync = false
                                )
                            )
                        }
                    }
                }
            }

            // 3b) 2-mark same-horizon rolling-30 exit (when 2 marks from the same lesson day 30d ago exit together)
            if (horizonSlots.size >= 2 && (bestResult == null || bestResult!!.costDelta > 0.20)) {
                val cap = minOf(horizonSlots.size, 6)
                for (i in 0 until cap) {
                    val sl1 = horizonSlots[i]
                    for (j in i + 1 until cap) {
                        val sl2 = horizonSlots[j]
                        val w1 = slotWeight(sl1)
                        val w2 = slotWeight(sl2)
                        val s1 = slotMark(sl1) * w1
                        val s2 = slotMark(sl2) * w2
                        val nW = curW - w1 - w2 + dW
                        val nS = curS - s1 - s2 + dS
                        if (nW < 1 || !matchesRoundedAvg(nS, nW, obs)) continue
                        val q1 = when {
                            counts[qIdx(Q_01, sl1)] > 0 -> Q_01
                            counts[qIdx(Q_11, sl1)] > 0 -> Q_11
                            else -> -1
                        }
                        if (q1 < 0) continue
                        val q2 = when {
                            counts[qIdx(Q_01, sl2)] > (if (q1 == Q_01 && sl1 == sl2) 1 else 0) -> Q_01
                            counts[qIdx(Q_11, sl2)] > (if (q1 == Q_11 && sl1 == sl2) 1 else 0) -> Q_11
                            else -> -1
                        }
                        if (q2 < 0) continue
                        val exitCost = TRAJECTORY_AUX_ROLLING30_EXIT_COST * 2.0 + roundingBoundaryPenalty(nS, nW, obs)
                        if (bestResult == null || exitCost < bestResult!!.costDelta - 1e-9) {
                            val migrated = counts.copyOf()
                            migrated[qIdx(q1, sl1)] = (migrated[qIdx(q1, sl1)].toInt() - 1).toShort()
                            val t1 = if (q1 == Q_11) Q_10 else Q_00
                            migrated[qIdx(t1, sl1)] = (migrated[qIdx(t1, sl1)].toInt() + 1).toShort()
                            migrated[qIdx(q2, sl2)] = (migrated[qIdx(q2, sl2)].toInt() - 1).toShort()
                            val t2 = if (q2 == Q_11) Q_10 else Q_00
                            migrated[qIdx(t2, sl2)] = (migrated[qIdx(t2, sl2)].toInt() + 1).toShort()
                            consider(
                                SingleAuxEvalResult(
                                    active = true,
                                    sum = nS,
                                    weight = nW,
                                    counts = migrated,
                                    costDelta = exitCost,
                                    confirmed = (dW != 0 || dS != 0),
                                    usedDesync = false
                                )
                            )
                        }
                    }
                }
            }
        }

        // Branch P4 — 1-Day Auxiliary API Lag (obs_aux stale by 1 snapshot)
        if ((dS != 0 || dW != 0) &&
            prevObs >= 1.95 &&
            abs(obs - prevObs) < TRAJECTORY_FLAT_EPS &&
            curW >= 1 &&
            matchesRoundedAvg(curS, curW, obs)
        ) {
            consider(
                SingleAuxEvalResult(
                    active = true,
                    sum = (curS + dS).coerceAtLeast(0),
                    weight = (curW + dW).coerceAtLeast(0),
                    counts = counts,
                    costDelta = TRAJECTORY_AUX_LAG_COST,
                    confirmed = false,
                    usedDesync = false
                )
            )
        }

        // Branch P5 — Unweighted Auxiliary Formula Check (#308 weighted vs unweighted mismatch)
        if (auxIsSubset && (bestResult == null || bestResult!!.costDelta > TRAJECTORY_AUX_UNWEIGHTED_COST)) {
            val (baseUnwS, baseUnwC) = unweightedScopeStats(counts, isSemScope)
            val postUnwS = baseUnwS + unwDeltaSum
            val postUnwC = baseUnwC + unwDeltaCnt
            if (postUnwC >= 1 && matchesRoundedAvg(postUnwS, postUnwC, obs)) {
                consider(
                    SingleAuxEvalResult(
                        active = true,
                        sum = directS.coerceAtLeast(0),
                        weight = directW.coerceAtLeast(0),
                        counts = counts,
                        costDelta = TRAJECTORY_AUX_UNWEIGHTED_COST + roundingBoundaryPenalty(postUnwS, postUnwC, obs),
                        confirmed = false,
                        usedDesync = false
                    )
                )
            }
        }

        if (bestResult != null) {
            return bestResult!!
        }

        // Branch P6 — Soft-Slack Desync Escape Hatch (never crash the beam on a single-day glitch!)
        val anchorMaxW = if (auxIsSubset) minOf(45, maxOf(1, newPriW)) else minOf(maxW, maxOf(45, newPriW))
        val anchorMinW = if (auxIsSubset) 1 else maxOf(1, newPriW)
        val anchor = findBestLatticeAnchorForAux(
            targetAvg = obs,
            preferredW = directW.coerceIn(anchorMinW, anchorMaxW),
            maxW = anchorMaxW,
            minW = anchorMinW
        )
        val reS = anchor?.second ?: directS.coerceAtLeast(0)
        val reW = anchor?.first ?: directW.coerceAtLeast(1)
        return SingleAuxEvalResult(
            active = true,
            sum = reS,
            weight = reW,
            counts = counts,
            costDelta = TRAJECTORY_AUX_DESYNC_COST,
            confirmed = false,
            usedDesync = true
        )
    }

    private fun evaluateAuxTransition(
        parent: CoupledBeamState,
        step: AlignedTimelineStep,
        firstStepEpoch: Long,
        startedFromZero: Boolean,
        hasSemSeries: Boolean,
        hasMonthSeries: Boolean,
        aux1Period: RatingDeltaPeriod,
        aux1IsSubset: Boolean,
        aux2Period: RatingDeltaPeriod,
        aux2IsSubset: Boolean,
        isSemAliasedToYear: Boolean,
        newPriS: Int,
        newPriW: Int,
        dS_S: Int,
        dW_S: Int,
        dS_M: Int,
        dW_M: Int,
        addS_S: Int,
        addW_S: Int,
        addS_M: Int,
        addW_M: Int,
        unwDeltaSumS: Int,
        unwDeltaCntS: Int,
        unwDeltaSumM: Int,
        unwDeltaCntM: Int,
        maxW: Int,
        excludeExitQ: Int = -1,
        excludeExitSlot: Int = -1
    ): AuxEvalResult {
        if (!hasSemSeries && !hasMonthSeries) {
            return AuxEvalResult(
                semActive = false,
                semSum = 0,
                semWeight = 0,
                monthActive = false,
                monthSum = 0,
                monthWeight = 0,
                counts = parent.quadrantCounts,
                auxCostDelta = 0.0,
                auxConfirmed = false,
                usedAnyDesync = false
            )
        }

        val semRes = if (hasSemSeries) {
            evaluateSingleAux(
                auxPeriod = aux1Period,
                auxIsSubset = aux1IsSubset,
                isAliasedToPrimary = isSemAliasedToYear,
                wasActive = parent.semActive,
                curS = parent.semSum,
                curW = parent.semWeight,
                obs = step.semObs,
                prevObs = step.prevSemObs,
                prevDate = step.prevSemDate,
                currDate = step.dateIso,
                currEpoch = step.epochDay,
                firstStepEpoch = firstStepEpoch,
                startedFromZero = startedFromZero,
                parentPriS = parent.sum,
                parentPriW = parent.weight,
                newPriS = newPriS,
                newPriW = newPriW,
                dS = dS_S,
                dW = dW_S,
                addS = addS_S,
                addW = addW_S,
                unwDeltaSum = unwDeltaSumS,
                unwDeltaCnt = unwDeltaCntS,
                counts = parent.quadrantCounts,
                parentTail = parent.tail,
                maxW = maxW
            )
        } else {
            SingleAuxEvalResult(false, 0, 0, parent.quadrantCounts, 0.0, false, false)
        }

        val monthRes = if (hasMonthSeries) {
            evaluateSingleAux(
                auxPeriod = aux2Period,
                auxIsSubset = aux2IsSubset,
                isAliasedToPrimary = false,
                wasActive = parent.monthActive,
                curS = parent.monthSum,
                curW = parent.monthWeight,
                obs = step.monthObs,
                prevObs = step.prevMonthObs,
                prevDate = step.prevMonthDate,
                currDate = step.dateIso,
                currEpoch = step.epochDay,
                firstStepEpoch = firstStepEpoch,
                startedFromZero = startedFromZero,
                parentPriS = parent.sum,
                parentPriW = parent.weight,
                newPriS = newPriS,
                newPriW = newPriW,
                dS = dS_M,
                dW = dW_M,
                addS = addS_M,
                addW = addW_M,
                unwDeltaSum = unwDeltaSumM,
                unwDeltaCnt = unwDeltaCntM,
                counts = semRes.counts,
                parentTail = parent.tail,
                maxW = maxW,
                excludeExitQ = excludeExitQ,
                excludeExitSlot = excludeExitSlot
            )
        } else {
            SingleAuxEvalResult(false, 0, 0, semRes.counts, 0.0, false, false)
        }

        return AuxEvalResult(
            semActive = semRes.active,
            semSum = semRes.sum,
            semWeight = semRes.weight,
            monthActive = monthRes.active,
            monthSum = monthRes.sum,
            monthWeight = monthRes.weight,
            counts = monthRes.counts,
            auxCostDelta = semRes.costDelta + monthRes.costDelta,
            auxConfirmed = semRes.confirmed || monthRes.confirmed,
            usedAnyDesync = semRes.usedDesync || monthRes.usedDesync
        )
    }

    private fun copyCountsIfShared(counts: ShortArray, parentCounts: ShortArray): ShortArray =
        if (counts === parentCounts) counts.copyOf() else counts

    private fun extractStudentDatedSeriesWithGaps(
        orderedSubjectSnaps: List<ClassmateRatingSnapshot>,
        earliestOverallDate: String?,
        studentKey: String,
        profileId: Long,
        displayName: String
    ): List<DatedRatingPoint> {
        var seenPositive = false
        var firstPositiveDate: String? = null
        var earliestAbsentBeforeFirst: String? = null
        val points = ArrayList<DatedRatingPoint>(orderedSubjectSnaps.size + 1)

        for (snap in orderedSubjectSnaps) {
            val entry = findMatchingEntry(snap.entries, studentKey, profileId, displayName)
            val avg = entry?.averageMark
            if (entry != null && avg != null && avg.isFinite() && avg >= 1.95 && avg <= 5.05) {
                if (!seenPositive) {
                    seenPositive = true
                    firstPositiveDate = snap.dateIso
                }
                points.add(
                    DatedRatingPoint(
                        dateIso = snap.dateIso,
                        averageMark = round2(avg),
                        rankPlace = entry.rankPlace.coerceAtLeast(0)
                    )
                )
            } else if (snap.entries.isNotEmpty()) {
                if (!seenPositive) {
                    if (earliestAbsentBeforeFirst == null) {
                        earliestAbsentBeforeFirst = snap.dateIso
                    }
                } else {
                    // Ученик пропал из заполненного снимка после того, как оценки уже были ->
                    // среднее обнулилось (удалена единственная оценка или начался пустой период).
                    points.add(DatedRatingPoint(dateIso = snap.dateIso, averageMark = 0.0, rankPlace = 0))
                }
            }
        }
        if (!seenPositive || firstPositiveDate == null) return emptyList()

        val earliestZero = listOfNotNull(
            earliestAbsentBeforeFirst,
            earliestOverallDate?.takeIf { it < firstPositiveDate }
        ).minOrNull()
        return if (earliestZero != null && earliestZero < firstPositiveDate) {
            listOf(DatedRatingPoint(dateIso = earliestZero, averageMark = 0.0, rankPlace = 0)) + points
        } else {
            points
        }
    }

    private fun isExactIntegerMark(avg: Double): Boolean {
        val r = round2(avg)
        return abs(r - 2.0) < 1e-6 ||
            abs(r - 3.0) < 1e-6 ||
            abs(r - 4.0) < 1e-6 ||
            abs(r - 5.0) < 1e-6
    }

    private fun sanitizeDatedSeries(raw: List<DatedRatingPoint>): List<DatedRatingPoint> {
        val filtered = raw.filter { it.averageMark.isFinite() && it.averageMark >= 0.0 && it.averageMark <= 5.05 }
        if (filtered.isEmpty()) return emptyList()
        val hasAnyDates = filtered.any { cleanIsoDate(it.dateIso).isNotBlank() }
        if (!hasAnyDates) {
            return filtered.map {
                it.copy(
                    dateIso = "",
                    averageMark = if (it.averageMark > 0.0) round2(it.averageMark) else 0.0
                )
            }
        }
        val byDate = LinkedHashMap<String, DatedRatingPoint>()
        val undated = mutableListOf<DatedRatingPoint>()
        for (pt in filtered) {
            val clean = cleanIsoDate(pt.dateIso)
            val normalized = pt.copy(
                dateIso = clean,
                averageMark = if (pt.averageMark > 0.0) round2(pt.averageMark) else 0.0
            )
            if (clean.isNotBlank()) {
                byDate[clean] = normalized
            } else {
                undated.add(normalized)
            }
        }
        return byDate.values.sortedBy { it.dateIso } + undated
    }

    private fun extractChangedDates(series: List<DatedRatingPoint>): Set<String> {
        val cleaned = sanitizeDatedSeries(series)
        if (cleaned.isEmpty()) return emptySet()
        val changed = LinkedHashSet<String>()
        var prevAvg = 0.0
        for (pt in cleaned) {
            val currAvg = pt.averageMark
            if (pt.dateIso.isNotBlank() && currAvg >= 1.95) {
                if (prevAvg <= 0.0) {
                    // Если до первого положительного значения в серии был 0.0 — это явное событие
                    if (cleaned.first().averageMark < 1.95) {
                        changed.add(pt.dateIso)
                    }
                } else if (abs(currAvg - prevAvg) >= DELTA_EPS) {
                    changed.add(pt.dateIso)
                }
            }
            if (currAvg >= 1.95) {
                prevAvg = currAvg
            }
        }
        return changed
    }

    private fun shouldTreatAsPeriodStart(firstPoint: DatedRatingPoint, period: RatingDeltaPeriod): Boolean {
        val clean = cleanIsoDate(firstPoint.dateIso)
        val isSingleMark = isExactIntegerMark(firstPoint.averageMark)
        if (clean.isBlank()) return isSingleMark

        val month = clean.substring(5, 7).toIntOrNull() ?: return isSingleMark
        val day = clean.substring(8, 10).toIntOrNull() ?: return isSingleMark
        return when (period) {
            RatingDeltaPeriod.YEAR -> {
                val nearSept1 = (month == 9) || (month == 10 && day <= 15)
                nearSept1 && isSingleMark
            }
            RatingDeltaPeriod.SEMESTER -> {
                val nearTermStart = (month == 9 && day <= 25) ||
                    (month == 1 && day <= 31) ||
                    (month == 11 && day <= 15) ||
                    (month == 3 && day >= 20) ||
                    (month == 4 && day <= 15)
                nearTermStart && isSingleMark
            }
            RatingDeltaPeriod.MONTH -> day <= 10 && isSingleMark
        }
    }

    private fun parseIsoEpochDay(isoDate: String): Long? {
        val clean = cleanIsoDate(isoDate)
        if (clean.length != 10) return null
        val y = clean.substring(0, 4).toIntOrNull() ?: return null
        val m = clean.substring(5, 7).toIntOrNull() ?: return null
        val d = clean.substring(8, 10).toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        val a = (14 - m) / 12
        val yAdj = y + 4800 - a
        val mAdj = m + 12 * a - 3
        return d.toLong() + (153L * mAdj + 2L) / 5L + 365L * yAdj + yAdj / 4L - yAdj / 100L + yAdj / 400L - 32045L
    }

    private fun isPeriodBoundary(prevIso: String, currIso: String, period: RatingDeltaPeriod): Boolean {
        val p = cleanIsoDate(prevIso)
        val c = cleanIsoDate(currIso)
        if (p.length != 10 || c.length != 10) return false
        val pMonth = p.substring(5, 7).toIntOrNull() ?: return false
        val cMonth = c.substring(5, 7).toIntOrNull() ?: return false
        val pEpoch = parseIsoEpochDay(p)
        val cEpoch = parseIsoEpochDay(c)
        val gapDays = if (pEpoch != null && cEpoch != null) cEpoch - pEpoch else 0L

        return when (period) {
            RatingDeltaPeriod.MONTH -> p.substring(0, 7) != c.substring(0, 7)
            RatingDeltaPeriod.SEMESTER -> {
                (pMonth == 12 && cMonth == 1) ||
                    (pMonth < 9 && cMonth >= 9) ||
                    (gapDays >= 7L && pMonth != cMonth)
            }
            RatingDeltaPeriod.YEAR -> (pMonth < 9 && cMonth >= 9) || gapDays >= 45L
        }
    }

    private fun initCoupledBeamFromZero(
        beam: HashMap<Long, CoupledBeamState>,
        step: AlignedTimelineStep,
        stepKey: Int,
        maxW: Int,
        overallConfirmed: Boolean,
        baseCost: Double,
        prevTail: TrajectoryNode?,
        resetDates: List<String>,
        eventKind: TrajectoryEventKind,
        beforeAvg: Double = 0.0,
        carryUsedEditOrDelete: Boolean = false,
        carryUsedUnmodeledFallback: Boolean = false,
        hasSemSeries: Boolean = false,
        hasMonthSeries: Boolean = false,
        aux1Period: RatingDeltaPeriod = RatingDeltaPeriod.SEMESTER,
        aux1IsSubset: Boolean = true,
        aux2Period: RatingDeltaPeriod = RatingDeltaPeriod.MONTH,
        aux2IsSubset: Boolean = true,
        isSemAliasedToYear: Boolean = false,
        parentForAuxReset: CoupledBeamState? = null,
        firstStepEpoch: Long = Long.MIN_VALUE
    ) {
        val targetAvg = step.priObs
        var addedSingle = false

        fun offerInit(candidate: CoupledBeamState) {
            val key = stateKeyOf(candidate)
            val existing = beam[key]
            if (existing == null || candidate.cost < existing.cost - 1e-9) {
                beam[key] = candidate
            }
        }

        fun emitWithAux(
            s: Int,
            w: Int,
            cost: Double,
            marks: List<InferredMarkPart>,
            twoMarks: Int,
            baseConfidenceScore: Double
        ) {
            val ev = ReconstructedMarkEvent(
                dateIso = step.dateIso,
                beforeAvg = beforeAvg,
                afterAvg = targetAvg,
                kind = eventKind,
                marks = marks,
                previousMark = null,
                cumulativeSum = s,
                cumulativeWeight = w,
                confidence = TrajectoryStepConfidence.MEDIUM,
                confidenceScore = baseConfidenceScore,
                overallConfirmed = overallConfirmed
            )
            val node = TrajectoryNode(prevTail, stepKey, ev, step.epochDay)

            if (parentForAuxReset != null && (hasSemSeries || hasMonthSeries)) {
                // Reopening from (0,0) or primary PERIOD_RESET mid-stream
                val semResetS = if (aux1IsSubset) s else parentForAuxReset.semSum + s
                val semResetW = if (aux1IsSubset) w else parentForAuxReset.semWeight + w
                val monthResetS = if (aux2IsSubset) s else parentForAuxReset.monthSum + s
                val monthResetW = if (aux2IsSubset) w else parentForAuxReset.monthWeight + w

                val resetParent = CoupledBeamState(
                    sum = 0,
                    weight = 0,
                    semActive = if (aux1IsSubset) false else parentForAuxReset.semActive,
                    semSum = if (aux1IsSubset) 0 else parentForAuxReset.semSum,
                    semWeight = if (aux1IsSubset) 0 else parentForAuxReset.semWeight,
                    monthActive = if (aux2IsSubset) false else parentForAuxReset.monthActive,
                    monthSum = if (aux2IsSubset) 0 else parentForAuxReset.monthSum,
                    monthWeight = if (aux2IsSubset) 0 else parentForAuxReset.monthWeight,
                    cost = baseCost,
                    quadrantCounts = ShortArray(QUADRANT_ARRAY_SIZE),
                    tail = prevTail,
                    twoMarkSteps = 0,
                    usedEditOrDelete = carryUsedEditOrDelete,
                    usedUnmodeledFallback = carryUsedUnmodeledFallback,
                    resetDates = resetDates
                )
                val unwSum = marks.sumOf { it.mark }
                val unwCnt = marks.size
                val aux = evaluateAuxTransition(
                    parent = resetParent,
                    step = step,
                    firstStepEpoch = firstStepEpoch,
                    startedFromZero = true,
                    hasSemSeries = hasSemSeries,
                    hasMonthSeries = hasMonthSeries,
                    aux1Period = aux1Period,
                    aux1IsSubset = aux1IsSubset,
                    aux2Period = aux2Period,
                    aux2IsSubset = aux2IsSubset,
                    isSemAliasedToYear = isSemAliasedToYear,
                    newPriS = s,
                    newPriW = w,
                    dS_S = s,
                    dW_S = w,
                    dS_M = s,
                    dW_M = w,
                    addS_S = s,
                    addW_S = w,
                    addS_M = s,
                    addW_M = w,
                    unwDeltaSumS = unwSum,
                    unwDeltaCntS = unwCnt,
                    unwDeltaSumM = unwSum,
                    unwDeltaCntM = unwCnt,
                    maxW = maxW
                )
                val counts = ShortArray(QUADRANT_ARRAY_SIZE)
                for (p in marks) {
                    val idx = qIdx(Q_11, markWeightSlot(p.mark, p.weight))
                    counts[idx] = (counts[idx].toInt() + 1).toShort()
                }
                offerInit(
                    CoupledBeamState(
                        sum = s,
                        weight = w,
                        semActive = aux.semActive,
                        semSum = if (aux.semActive) aux.semSum else semResetS,
                        semWeight = if (aux.semActive) aux.semWeight else semResetW,
                        monthActive = aux.monthActive,
                        monthSum = if (aux.monthActive) aux.monthSum else monthResetS,
                        monthWeight = if (aux.monthActive) aux.monthWeight else monthResetW,
                        cost = cost + aux.auxCostDelta,
                        quadrantCounts = counts,
                        tail = node,
                        twoMarkSteps = twoMarks,
                        usedEditOrDelete = carryUsedEditOrDelete,
                        usedUnmodeledFallback = carryUsedUnmodeledFallback,
                        resetDates = resetDates
                    )
                )
                return
            }

            val counts = ShortArray(QUADRANT_ARRAY_SIZE)
            for (p in marks) {
                val idx = qIdx(Q_11, markWeightSlot(p.mark, p.weight))
                counts[idx] = (counts[idx].toInt() + 1).toShort()
            }
            offerInit(
                CoupledBeamState(
                    sum = s,
                    weight = w,
                    semActive = false,
                    semSum = s,
                    semWeight = w,
                    monthActive = false,
                    monthSum = s,
                    monthWeight = w,
                    cost = cost,
                    quadrantCounts = counts,
                    tail = node,
                    twoMarkSteps = twoMarks,
                    usedEditOrDelete = carryUsedEditOrDelete,
                    usedUnmodeledFallback = carryUsedUnmodeledFallback,
                    resetDates = resetDates
                )
            )
        }

        for (m in 5 downTo 2) {
            for (w in 1..3) {
                if (w > maxW) continue
                val s = m * w
                if (!matchesRoundedAvg(s, w, targetAvg)) continue
                addedSingle = true
                val cost = baseCost +
                    markValuePriorCost(m) +
                    markWeightPriorCost(w, isInitialDay = true) +
                    roundingBoundaryPenalty(s, w, targetAvg)
                emitWithAux(
                    s = s,
                    w = w,
                    cost = cost,
                    marks = listOf(InferredMarkPart(m, w)),
                    twoMarks = 0,
                    baseConfidenceScore = 0.75
                )
            }
        }

        if (!addedSingle) {
            for (opt in twoMarkOptions) {
                if (opt.deltaWeight > maxW) continue
                if (!matchesRoundedAvg(opt.deltaSum, opt.deltaWeight, targetAvg)) continue
                val cost = baseCost +
                    0.35 +
                    opt.priorCost +
                    roundingBoundaryPenalty(opt.deltaSum, opt.deltaWeight, targetAvg)
                emitWithAux(
                    s = opt.deltaSum,
                    w = opt.deltaWeight,
                    cost = cost,
                    marks = listOf(InferredMarkPart(opt.m1, opt.w1), InferredMarkPart(opt.m2, opt.w2)),
                    twoMarks = 1,
                    baseConfidenceScore = 0.70
                )
            }
        }
    }

    private fun initCoupledBeamFromLattice(
        beam: HashMap<Long, CoupledBeamState>,
        step: AlignedTimelineStep,
        maxW: Int,
        anchorWeightHint: Int = 0
    ) {
        val hiW = minOf(maxW, maxOf(60, if (anchorWeightHint > 0) anchorWeightHint + 25 else 60))
        val pairs = findRationalLatticePairs(step.priObs, 1..hiW)
        val centerW = if (anchorWeightHint > 0) anchorWeightHint else 10
        for ((n, s) in pairs) {
            val counts = seedMidYearQuadrantCounts(n, s, n, n)
            val st = CoupledBeamState(
                sum = s,
                weight = n,
                semActive = false,
                semSum = s,
                semWeight = n,
                monthActive = false,
                monthSum = s,
                monthWeight = n,
                cost = abs(n - centerW) * 0.02 + roundingBoundaryPenalty(s, n, step.priObs),
                quadrantCounts = counts,
                tail = null,
                twoMarkSteps = 0,
                usedEditOrDelete = false,
                usedUnmodeledFallback = false,
                resetDates = emptyList()
            )
            beam[stateKeyOf(st)] = st
        }
    }

    private fun activateInitialAuxOnBeam(
        beam: HashMap<Long, CoupledBeamState>,
        step: AlignedTimelineStep,
        startedFromZero: Boolean,
        hasSemSeries: Boolean,
        hasMonthSeries: Boolean,
        aux1Period: RatingDeltaPeriod,
        aux1IsSubset: Boolean,
        aux2Period: RatingDeltaPeriod,
        aux2IsSubset: Boolean,
        isSemAliasedToYear: Boolean,
        maxW: Int
    ): HashMap<Long, CoupledBeamState> {
        if ((!hasSemSeries || step.semObs < 0.0) && (!hasMonthSeries || step.monthObs < 0.0)) {
            return beam
        }
        var current = beam

        // Activate aux1 (SEMESTER when primary=YEAR) if observed on day 0
        if (hasSemSeries && step.semObs >= 0.0) {
            val next = HashMap<Long, CoupledBeamState>(current.size * 2)
            fun offer(c: CoupledBeamState) {
                val k = stateKeyOf(c)
                val ex = next[k]
                if (ex == null || c.cost < ex.cost - 1e-9) next[k] = c
            }
            for (st in current.values) {
                if (isSemAliasedToYear) {
                    val ok = matchesRoundedAvg(st.sum, st.weight, step.semObs)
                    offer(
                        CoupledBeamState(
                            sum = st.sum,
                            weight = st.weight,
                            semActive = true,
                            semSum = st.sum,
                            semWeight = st.weight,
                            monthActive = st.monthActive,
                            monthSum = st.monthSum,
                            monthWeight = st.monthWeight,
                            cost = st.cost + if (ok) 0.0 else TRAJECTORY_AUX_DESYNC_COST,
                            quadrantCounts = st.quadrantCounts,
                            tail = st.tail,
                            twoMarkSteps = st.twoMarkSteps,
                            usedEditOrDelete = st.usedEditOrDelete,
                            usedUnmodeledFallback = st.usedUnmodeledFallback,
                            resetDates = st.resetDates
                        )
                    )
                } else if (step.semObs < 1.95) {
                    val mig = if (aux1IsSubset) migrateSemToOld(st.quadrantCounts) else st.quadrantCounts
                    offer(
                        CoupledBeamState(
                            sum = st.sum,
                            weight = st.weight,
                            semActive = true,
                            semSum = 0,
                            semWeight = 0,
                            monthActive = st.monthActive,
                            monthSum = st.monthSum,
                            monthWeight = st.monthWeight,
                            cost = st.cost,
                            quadrantCounts = mig,
                            tail = st.tail,
                            twoMarkSteps = st.twoMarkSteps,
                            usedEditOrDelete = st.usedEditOrDelete,
                            usedUnmodeledFallback = st.usedUnmodeledFallback,
                            resetDates = st.resetDates
                        )
                    )
                } else {
                    val syncOk = matchesRoundedAvg(st.sum, st.weight, step.semObs)
                    if (syncOk) {
                        offer(
                            CoupledBeamState(
                                sum = st.sum,
                                weight = st.weight,
                                semActive = true,
                                semSum = st.sum,
                                semWeight = st.weight,
                                monthActive = st.monthActive,
                                monthSum = st.monthSum,
                                monthWeight = st.monthWeight,
                                cost = st.cost + roundingBoundaryPenalty(st.sum, st.weight, step.semObs),
                                quadrantCounts = st.quadrantCounts,
                                tail = st.tail,
                                twoMarkSteps = st.twoMarkSteps,
                                usedEditOrDelete = st.usedEditOrDelete,
                                usedUnmodeledFallback = st.usedUnmodeledFallback,
                                resetDates = st.resetDates
                            )
                        )
                    }
                    if (!syncOk || !startedFromZero) {
                        val capW = if (!startedFromZero && aux1IsSubset) minOf(45, st.weight) else minOf(45, maxW)
                        val anchors = topLatticeAnchorsForAux(
                            targetAvg = step.semObs,
                            preferredW = defaultSubjectWeightCountFor(aux1Period),
                            maxW = capW.coerceAtLeast(1),
                            limit = 4
                        )
                        for ((wS, sS) in anchors) {
                            if (syncOk && wS == st.weight && sS == st.sum) continue
                            val qCounts = if (!startedFromZero && aux1IsSubset) {
                                seedMidYearQuadrantCounts(st.weight, st.sum, wS, wS)
                            } else {
                                st.quadrantCounts
                            }
                            offer(
                                CoupledBeamState(
                                    sum = st.sum,
                                    weight = st.weight,
                                    semActive = true,
                                    semSum = sS,
                                    semWeight = wS,
                                    monthActive = st.monthActive,
                                    monthSum = st.monthSum,
                                    monthWeight = st.monthWeight,
                                    cost = st.cost + 0.05 + roundingBoundaryPenalty(sS, wS, step.semObs) +
                                        abs(wS - defaultSubjectWeightCountFor(aux1Period)) * 0.02,
                                    quadrantCounts = qCounts,
                                    tail = st.tail,
                                    twoMarkSteps = st.twoMarkSteps,
                                    usedEditOrDelete = st.usedEditOrDelete,
                                    usedUnmodeledFallback = st.usedUnmodeledFallback,
                                    resetDates = st.resetDates
                                )
                            )
                        }
                    }
                }
            }
            if (next.isNotEmpty()) current = next
        }

        // Activate aux2 (MONTH when primary=YEAR) if observed on day 0
        if (hasMonthSeries && step.monthObs >= 0.0) {
            val next = HashMap<Long, CoupledBeamState>(current.size * 2)
            fun offer(c: CoupledBeamState) {
                val k = stateKeyOf(c)
                val ex = next[k]
                if (ex == null || c.cost < ex.cost - 1e-9) next[k] = c
            }
            for (st in current.values) {
                if (step.monthObs < 1.95) {
                    val mig = if (aux2IsSubset) migrateMonthToOld(st.quadrantCounts) else st.quadrantCounts
                    offer(
                        CoupledBeamState(
                            sum = st.sum,
                            weight = st.weight,
                            semActive = st.semActive,
                            semSum = st.semSum,
                            semWeight = st.semWeight,
                            monthActive = true,
                            monthSum = 0,
                            monthWeight = 0,
                            cost = st.cost,
                            quadrantCounts = mig,
                            tail = st.tail,
                            twoMarkSteps = st.twoMarkSteps,
                            usedEditOrDelete = st.usedEditOrDelete,
                            usedUnmodeledFallback = st.usedUnmodeledFallback,
                            resetDates = st.resetDates
                        )
                    )
                } else {
                    val syncOk = matchesRoundedAvg(st.sum, st.weight, step.monthObs)
                    val semSyncOk = st.semActive && st.semWeight > 0 && matchesRoundedAvg(st.semSum, st.semWeight, step.monthObs)
                    if (syncOk) {
                        offer(
                            CoupledBeamState(
                                sum = st.sum,
                                weight = st.weight,
                                semActive = st.semActive,
                                semSum = st.semSum,
                                semWeight = st.semWeight,
                                monthActive = true,
                                monthSum = st.sum,
                                monthWeight = st.weight,
                                cost = st.cost + roundingBoundaryPenalty(st.sum, st.weight, step.monthObs),
                                quadrantCounts = st.quadrantCounts,
                                tail = st.tail,
                                twoMarkSteps = st.twoMarkSteps,
                                usedEditOrDelete = st.usedEditOrDelete,
                                usedUnmodeledFallback = st.usedUnmodeledFallback,
                                resetDates = st.resetDates
                            )
                        )
                    } else if (semSyncOk) {
                        offer(
                            CoupledBeamState(
                                sum = st.sum,
                                weight = st.weight,
                                semActive = st.semActive,
                                semSum = st.semSum,
                                semWeight = st.semWeight,
                                monthActive = true,
                                monthSum = st.semSum,
                                monthWeight = st.semWeight,
                                cost = st.cost + roundingBoundaryPenalty(st.semSum, st.semWeight, step.monthObs),
                                quadrantCounts = st.quadrantCounts,
                                tail = st.tail,
                                twoMarkSteps = st.twoMarkSteps,
                                usedEditOrDelete = st.usedEditOrDelete,
                                usedUnmodeledFallback = st.usedUnmodeledFallback,
                                resetDates = st.resetDates
                            )
                        )
                    }
                    if ((!syncOk && !semSyncOk) || !startedFromZero) {
                        val capW = if (!startedFromZero && aux2IsSubset) {
                            minOf(45, if (st.semActive && st.semWeight > 0) st.semWeight else st.weight)
                        } else {
                            minOf(45, maxW)
                        }
                        val anchors = topLatticeAnchorsForAux(
                            targetAvg = step.monthObs,
                            preferredW = defaultSubjectWeightCountFor(aux2Period),
                            maxW = capW.coerceAtLeast(1),
                            limit = 4
                        )
                        for ((wM, sM) in anchors) {
                            if (syncOk && wM == st.weight && sM == st.sum) continue
                            if (semSyncOk && wM == st.semWeight && sM == st.semSum) continue
                            val qCounts = if (!startedFromZero && aux2IsSubset) {
                                seedMidYearQuadrantCounts(
                                    priW = st.weight,
                                    priS = st.sum,
                                    semW = if (st.semActive) st.semWeight else st.weight,
                                    monthW = wM
                                )
                            } else {
                                st.quadrantCounts
                            }
                            offer(
                                CoupledBeamState(
                                    sum = st.sum,
                                    weight = st.weight,
                                    semActive = st.semActive,
                                    semSum = st.semSum,
                                    semWeight = st.semWeight,
                                    monthActive = true,
                                    monthSum = sM,
                                    monthWeight = wM,
                                    cost = st.cost + 0.05 + roundingBoundaryPenalty(sM, wM, step.monthObs) +
                                        abs(wM - defaultSubjectWeightCountFor(aux2Period)) * 0.02,
                                    quadrantCounts = qCounts,
                                    tail = st.tail,
                                    twoMarkSteps = st.twoMarkSteps,
                                    usedEditOrDelete = st.usedEditOrDelete,
                                    usedUnmodeledFallback = st.usedUnmodeledFallback,
                                    resetDates = st.resetDates
                                )
                            )
                        }
                    }
                }
            }
            if (next.isNotEmpty()) current = next
        }

        return current
    }

    private fun pruneCoupledBeam(
        beam: HashMap<Long, CoupledBeamState>,
        maxSize: Int,
        maxAuxVariantsPerPrimary: Int = 4
    ): HashMap<Long, CoupledBeamState> {
        if (beam.size <= maxSize) return beam
        val sorted = beam.values.sortedWith(
            compareBy<CoupledBeamState> { it.cost }.thenBy { it.weight }.thenBy { it.sum }
        )
        val pruned = HashMap<Long, CoupledBeamState>(maxSize * 2)
        val priCountMap = HashMap<Long, Int>(maxSize * 2)
        val deferred = ArrayList<CoupledBeamState>()

        for (st in sorted) {
            if (pruned.size >= maxSize) break
            val priKey = trajectoryStateKey(st.sum, st.weight)
            val cnt = priCountMap[priKey] ?: 0
            if (cnt < maxAuxVariantsPerPrimary) {
                pruned[stateKeyOf(st)] = st
                priCountMap[priKey] = cnt + 1
            } else {
                deferred.add(st)
            }
        }
        if (pruned.size < maxSize && deferred.isNotEmpty()) {
            for (st in deferred) {
                if (pruned.size >= maxSize) break
                pruned[stateKeyOf(st)] = st
            }
        }
        return pruned
    }

    private fun collectTrajectoryNodes(tail: TrajectoryNode?): List<TrajectoryNode> {
        val reversed = ArrayList<TrajectoryNode>()
        var cur = tail
        while (cur != null) {
            reversed.add(cur)
            cur = cur.prev
        }
        reversed.reverse()
        return reversed
    }

    private fun collectTrajectoryEventMap(tail: TrajectoryNode?): Map<Int, ReconstructedMarkEvent> {
        val map = HashMap<Int, ReconstructedMarkEvent>()
        var cur = tail
        while (cur != null) {
            map[cur.stepIndex] = cur.event
            cur = cur.prev
        }
        return map
    }

    private fun buildActiveDiaryMarks(events: List<ReconstructedMarkEvent>): List<ReconstructedDiaryMark> {
        val lastResetIdx = events.indexOfLast { it.kind == TrajectoryEventKind.PERIOD_RESET }
        val startIdx = if (lastResetIdx >= 0) lastResetIdx else 0
        val active = mutableListOf<ReconstructedDiaryMark>()

        for (i in startIdx until events.size) {
            val ev = events[i]
            when (ev.kind) {
                TrajectoryEventKind.ADDED,
                TrajectoryEventKind.NEUTRAL_INFERRED,
                TrajectoryEventKind.PERIOD_RESET -> {
                    for (part in ev.marks) {
                        active.add(
                            ReconstructedDiaryMark(
                                dateIso = ev.dateIso,
                                mark = part.mark,
                                weight = part.weight,
                                kind = ev.kind,
                                confidence = ev.confidence,
                                confidenceScore = ev.confidenceScore,
                                previousMark = null,
                                overallConfirmed = ev.overallConfirmed
                            )
                        )
                    }
                }
                TrajectoryEventKind.EDITED -> {
                    val prev = ev.previousMark
                    val replacement = ev.marks.firstOrNull()
                    if (prev != null && replacement != null) {
                        val idx = active.indexOfLast { it.mark == prev.mark && it.weight == prev.weight }
                        val updatedMark = ReconstructedDiaryMark(
                            dateIso = if (idx >= 0) active[idx].dateIso else ev.dateIso,
                            mark = replacement.mark,
                            weight = replacement.weight,
                            kind = TrajectoryEventKind.EDITED,
                            confidence = ev.confidence,
                            confidenceScore = ev.confidenceScore,
                            previousMark = prev,
                            overallConfirmed = ev.overallConfirmed
                        )
                        if (idx >= 0) {
                            active[idx] = updatedMark
                        } else {
                            active.add(updatedMark)
                        }
                    }
                }
                TrajectoryEventKind.DELETED -> {
                    val prev = ev.previousMark
                    if (prev != null) {
                        val idx = active.indexOfLast { it.mark == prev.mark && it.weight == prev.weight }
                        if (idx >= 0) {
                            active.removeAt(idx)
                        }
                    } else if (ev.cumulativeWeight == 0) {
                        active.clear()
                    }
                }
            }
        }
        return active
    }

    private fun invalidTrajectoryResult(
        latestAvg: Double = 0.0,
        snapshotsUsed: Int = 0
    ): CumulativeTrajectoryResult = CumulativeTrajectoryResult(
        isValid = false,
        startedFromZero = false,
        totalSum = 0,
        totalWeight = 0,
        latestAvg = latestAvg,
        events = emptyList(),
        activeMarks = emptyList(),
        exactComposition = null,
        overallConfidenceScore = 0.0,
        confidence = CONFIDENCE_MEDIUM,
        survivingBeamSize = 0,
        feasibleNList = emptyList(),
        allFeasibleN = emptyList(),
        hasExactUniqueTerminalState = false,
        periodResetDates = emptyList(),
        usedEditOrDelete = false,
        usedUnmodeledFallback = false,
        twoMarkSteps = 0,
        snapshotsUsed = snapshotsUsed
    )

    private fun invalidDeanonResult(
        latestAvg: Double = 0.0,
        snapshotsUsed: Int = 0
    ): SubjectMarksDeanonResult = SubjectMarksDeanonResult(
        isValid = false,
        latestAvg = latestAvg,
        estimatedWeightSum = 0,
        estimatedWeightedSum = 0,
        feasibleNList = emptyList(),
        allLatticeFeasibleN = emptyList(),
        feasibleNFormatted = "—",
        confidence = CONFIDENCE_MEDIUM,
        typicalComposition = "—",
        composition = null,
        minFives = 0,
        maxFives = 0,
        minTwos = 0,
        maxTwos = 0,
        bounds = MarkCompositionBounds(0, 0, 0, 0, 0, 0, 0, 0),
        inferredTransitionSteps = emptyList(),
        snapshotsUsed = snapshotsUsed
    )

    private fun formatFeasibleNList(feasibleNList: List<Int>, bestN: Int): String {
        if (feasibleNList.isEmpty()) return "—"
        if (feasibleNList.size <= 4) return feasibleNList.joinToString(" / ")
        val idx = feasibleNList.indexOf(bestN).coerceAtLeast(0)
        val start = (idx - 1).coerceIn(0, (feasibleNList.size - 4).coerceAtLeast(0))
        val slice = feasibleNList.subList(start, (start + 4).coerceAtMost(feasibleNList.size))
        return "${slice.joinToString(" / ")}…"
    }

    private fun canonicalSubjectToken(raw: String): String {
        val trimmed = raw.trim()
        val stripped = if (trimmed.startsWith("SUBJ_", ignoreCase = true)) {
            trimmed.substring(5)
        } else {
            trimmed
        }
        return stripped.lowercase(Locale.getDefault())
    }

    private fun findMatchingEntry(
        entries: List<ClassmateRatingSnapshotEntry>,
        studentKey: String,
        profileId: Long,
        displayName: String
    ): ClassmateRatingSnapshotEntry? {
        return entries.firstOrNull { studentKey(it) == studentKey }
            ?: entries.firstOrNull { studentKey(it).equals(studentKey, ignoreCase = true) }
            ?: if (profileId > 0L) entries.firstOrNull { it.profileId == profileId } else null
            ?: if (displayName.isNotBlank()) {
                entries.firstOrNull { it.displayName.equals(displayName.trim(), ignoreCase = true) }
            } else null
    }

    private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)

    private fun orderedDateBounds(cleanBefore: String, cleanAfter: String): Pair<String, String> {
        val low = when {
            cleanBefore.isBlank() -> cleanAfter
            cleanAfter.isBlank() -> cleanBefore
            cleanBefore <= cleanAfter -> cleanBefore
            else -> cleanAfter
        }
        val high = when {
            cleanBefore.isBlank() -> cleanAfter
            cleanAfter.isBlank() -> cleanBefore
            cleanBefore <= cleanAfter -> cleanAfter
            else -> cleanBefore
        }
        return low to high
    }

    private fun buildResult(
        beforeAvg: Double,
        afterAvg: Double,
        delta: Double,
        period: RatingDeltaPeriod,
        candidates: List<InferredMarkCandidate>,
        userHadWorkOnDate: Boolean
    ): InferredRatingDeltaResult {
        val showUnwritten = !userHadWorkOnDate
        return InferredRatingDeltaResult(
            hasChange = true,
            beforeAvg = beforeAvg,
            afterAvg = afterAvg,
            delta = delta,
            period = period,
            candidates = candidates,
            includesUnwrittenWorkHint = showUnwritten,
            unwrittenWorkNote = if (showUnwritten) UNWRITTEN_WORK_HINT else null,
            disclaimer = GENERAL_DISCLAIMER
        )
    }

    private fun loadAllLocked(context: Context?): List<ClassmateRatingSnapshot> {
        val appCtx = context?.applicationContext ?: context ?: return inMemorySnapshots
        val filesDir = runCatching { appCtx.filesDir }.getOrNull()
        val dirPath = filesDir?.absolutePath
        if (inMemoryLoaded && loadedFilesDirPath == dirPath) {
            return inMemorySnapshots
        }

        val fromFile = if (filesDir != null) {
            runCatching {
                val file = File(filesDir, HISTORY_FILE_NAME)
                if (file.exists() && file.length() > 0L) {
                    deserializeSnapshots(file.readText(Charsets.UTF_8))
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val legacyRaw = runCatching {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.getString(KEY_SNAPSHOTS_JSON, null)
        }.getOrNull()
        val fromLegacy = if (!legacyRaw.isNullOrBlank()) deserializeSnapshots(legacyRaw) else emptyList()

        val merged = when {
            fromLegacy.isEmpty() -> fromFile
            fromFile.isEmpty() -> fromLegacy
            else -> upsertAndTrimSnapshots(fromLegacy, fromFile)
        }

        inMemorySnapshots = merged
        inMemoryLoaded = true
        loadedFilesDirPath = dirPath

        // Однократная миграция из SharedPreferences в компактный файл filesDir/classmate_rating_history_v1.json
        if (!legacyRaw.isNullOrBlank() && filesDir != null) {
            val wroteFile = writeHistoryFileLocked(filesDir, merged)
            if (wroteFile) {
                runCatching {
                    appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        ?.edit()
                        ?.remove(KEY_SNAPSHOTS_JSON)
                        ?.apply()
                }
            }
        }
        return merged
    }

    private fun saveAllLocked(context: Context?, snapshots: List<ClassmateRatingSnapshot>) {
        inMemorySnapshots = snapshots
        val appCtx = context?.applicationContext ?: context ?: return
        val filesDir = runCatching { appCtx.filesDir }.getOrNull()
        if (filesDir != null) {
            inMemoryLoaded = true
            loadedFilesDirPath = filesDir.absolutePath
            writeHistoryFileLocked(filesDir, snapshots)
        } else {
            runCatching {
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    ?.edit()
                    ?.putString(KEY_SNAPSHOTS_JSON, serializeSnapshots(snapshots))
                    ?.apply()
            }
        }
    }

    private fun writeHistoryFileLocked(filesDir: File, snapshots: List<ClassmateRatingSnapshot>): Boolean {
        return runCatching {
            if (!filesDir.exists()) filesDir.mkdirs()
            val payload = serializeSnapshots(snapshots)
            val target = File(filesDir, HISTORY_FILE_NAME)
            val tmp = File(filesDir, "$HISTORY_FILE_NAME.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(payload, Charsets.UTF_8)
                runCatching { tmp.delete() }
            }
            true
        }.getOrDefault(false)
    }

    private fun upsertAndTrimSnapshots(
        existing: List<ClassmateRatingSnapshot>,
        incoming: List<ClassmateRatingSnapshot>,
        maxDaysPerSeries: Int? = null
    ): List<ClassmateRatingSnapshot> {
        if (incoming.isEmpty()) return trimAllSeries(existing, maxDaysPerSeries)
        val incomingKeys = HashSet<Triple<RatingDeltaPeriod, String, String>>(incoming.size * 2)
        for (snap in incoming) {
            incomingKeys.add(Triple(snap.period, snap.subjectKey, snap.dateIso))
        }
        val filtered = existing.filterNot {
            Triple(it.period, it.subjectKey, it.dateIso) in incomingKeys
        }
        return trimAllSeries(filtered + incoming, maxDaysPerSeries)
    }

    private fun trimAllSeries(
        snapshots: List<ClassmateRatingSnapshot>,
        maxDaysPerSeries: Int? = null
    ): List<ClassmateRatingSnapshot> {
        if (maxDaysPerSeries != null && maxDaysPerSeries <= 0) return emptyList()
        return snapshots
            .groupBy { it.period to it.subjectKey }
            .entries
            .flatMap { (key, series) ->
                val limit = (maxDaysPerSeries ?: maxDaysForPeriod(key.first)).coerceAtLeast(1)
                series
                    .associateBy { it.dateIso }
                    .values
                    .sortedBy { it.dateIso }
                    .takeLast(limit)
            }
            .sortedWith(
                compareBy<ClassmateRatingSnapshot> { it.period.id }
                    .thenBy { it.subjectKey }
                    .thenBy { it.dateIso }
            )
    }

    private fun cleanIsoDate(raw: String): String {
        val trimmed = raw.substringBefore("T").trim()
        return if (trimmed.length >= 10 && trimmed[4] == '-' && trimmed[7] == '-') {
            trimmed.substring(0, 10)
        } else {
            ""
        }
    }

    private fun shiftIsoDate(isoDate: String, deltaDays: Int): String? {
        val clean = cleanIsoDate(isoDate)
        if (clean.isBlank()) return null
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val parsed = sdf.parse(clean) ?: return null
            val cal = Calendar.getInstance().apply {
                time = parsed
                add(Calendar.DAY_OF_YEAR, deltaDays)
            }
            sdf.format(cal.time)
        } catch (_: Exception) {
            null
        }
    }
}
