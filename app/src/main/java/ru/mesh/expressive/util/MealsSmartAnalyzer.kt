package ru.mesh.expressive.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.MealMenuItem
import ru.mesh.expressive.receiver.MealsNotificationReceiver
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class MealCycleDetectionResult(
    val cycleDays: Int,
    val confidencePercent: Int,
    val matchedPairs: Int,
    val sampleDays: Int,
    val isManualOverride: Boolean = false,
)

data class GroupedMealMenu(
    val mainCourses: List<String>,
    val baseItems: List<String>,
)

data class CachedDayMenu(
    @SerializedName("breakfast")
    val breakfast: List<String> = emptyList(),
    @SerializedName("lunch")
    val lunch: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = breakfast.isEmpty() && lunch.isEmpty()
}

data class PredictedDayMenu(
    val targetDateIso: String,
    val sourceDateIso: String,
    val cycleDays: Int,
    val breakfast: List<String>,
    val lunch: List<String>,
    val confidence: Double = 0.0,
) {
    val isEmpty: Boolean
        get() = breakfast.isEmpty() && lunch.isEmpty()
}

data class MealsNotificationConfig(
    @SerializedName("enabled")
    val enabled: Boolean = false,
    @SerializedName("breakfastHour")
    val breakfastHour: Int = 10,
    @SerializedName("breakfastMinute")
    val breakfastMinute: Int = 0,
    @SerializedName("lunchHour")
    val lunchHour: Int = 13,
    @SerializedName("lunchMinute")
    val lunchMinute: Int = 0,
    @SerializedName("useSmartPatterns")
    val useSmartPatterns: Boolean = true,
    @SerializedName("weekdaysOnly")
    val weekdaysOnly: Boolean = true,
) {
    companion object {
        fun load(context: Context?): MealsNotificationConfig =
            MealsSmartAnalyzer.loadNotificationConfig(context)

        fun save(context: Context?, config: MealsNotificationConfig) =
            MealsSmartAnalyzer.saveNotificationConfig(context, config)

        fun schedule(context: Context, config: MealsNotificationConfig) =
            MealsSmartAnalyzer.schedule(context, config)
    }
}

/**
 * Хранилище истории меню «Завтрак и обед» (до 60 дней) и детектор цикличности.
 * Полностью null-safe для pure JVM unit-тестов.
 */
object MealsCycleStore {
    private const val PREFS_NAME = "meals_cycle_history"
    private const val KEY_HISTORY_JSON = "history_json_v1"
    private const val MAX_HISTORY_DAYS = 60
    const val DEFAULT_CYCLE_DAYS = 21

    private val CANDIDATE_CYCLES = listOf(21, 14, 15, 12, 28)
    private val gson = Gson()

    fun loadHistory(context: Context?): Map<String, CachedDayMenu> {
        if (context == null) return emptyMap()
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_HISTORY_JSON, null)
        }.getOrNull() ?: return emptyMap()
        return parseHistoryJson(raw)
    }

    fun saveDayMenu(
        context: Context?,
        dateIso: String,
        menu: CachedDayMenu,
    ) {
        if (context == null || dateIso.isBlank() || menu.isEmpty) return
        val cleanDate = dateIso.trim().take(10)
        val current = loadHistory(context).toMutableMap()
        val existing = current[cleanDate]
        val merged = CachedDayMenu(
            breakfast = menu.breakfast.ifEmpty { existing?.breakfast.orEmpty() },
            lunch = menu.lunch.ifEmpty { existing?.lunch.orEmpty() },
        )
        if (merged.isEmpty) return
        current[cleanDate] = merged
        saveHistoryMap(context, current)
    }

    fun saveHistoryMap(
        context: Context?,
        history: Map<String, CachedDayMenu>,
    ) {
        if (context == null) return
        val trimmed = trimHistory(history, MAX_HISTORY_DAYS)
        val json = serializeHistoryJson(trimmed)
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_HISTORY_JSON, json)
                .apply()
        }
    }

    fun exportHistoryJson(context: Context?): String =
        serializeHistoryJson(loadHistory(context))

    fun importHistoryJson(context: Context?, json: String): Int {
        val parsed = parseHistoryJson(json)
        if (parsed.isEmpty()) return 0
        if (context != null) {
            val merged = loadHistory(context).toMutableMap()
            merged.putAll(parsed)
            saveHistoryMap(context, merged)
        }
        return parsed.size
    }

    fun serializeHistoryJson(history: Map<String, CachedDayMenu>): String =
        gson.toJson(trimHistory(history, MAX_HISTORY_DAYS))

    fun parseHistoryJson(raw: String?): Map<String, CachedDayMenu> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val type = object : TypeToken<Map<String, CachedDayMenu>>() {}.type
            val parsed: Map<String, CachedDayMenu>? = gson.fromJson(raw, type)
            parsed.orEmpty()
                .filterKeys { it.isNotBlank() }
                .mapValues { (_, v) ->
                    CachedDayMenu(
                        breakfast = v.breakfast.orEmpty().map { it.trim() }.filter { it.isNotBlank() },
                        lunch = v.lunch.orEmpty().map { it.trim() }.filter { it.isNotBlank() },
                    )
                }
                .filterValues { !it.isEmpty }
        }.getOrDefault(emptyMap())
    }

    internal fun trimHistory(
        history: Map<String, CachedDayMenu>,
        maxDays: Int = MAX_HISTORY_DAYS,
    ): Map<String, CachedDayMenu> {
        if (history.size <= maxDays) return history.toSortedMap()
        val sortedKeys = history.keys.sortedDescending().take(maxDays).sorted()
        return linkedMapOf<String, CachedDayMenu>().apply {
            sortedKeys.forEach { k -> history[k]?.let { put(k, it) } }
        }
    }

    /**
     * Pure JVM-testable детектор периода повторения школьного меню.
     * Делегирует на [MealsSmartAnalyzer.detectMealCycleLengthFromHistory] (диапазон 7..28 дн., фоллбек 21 дн.).
     */
    fun detectCyclePeriodDays(history: Map<String, CachedDayMenu>): Int =
        MealsSmartAnalyzer.detectMealCycleLengthFromHistory(
            history = history,
            candidateRange = 7..28,
            fallbackDays = DEFAULT_CYCLE_DAYS,
        ).cycleDays

    /**
     * Контекстно-зависимый расчёт длины цикла с учётом [VibeAdvancedSettingsStore] (Авто / вручную).
     */
    fun detectCyclePeriodDays(context: Context?, history: Map<String, CachedDayMenu>): Int =
        MealsSmartAnalyzer.resolveMealCycle(context, history).cycleDays

    /**
     * Pure JVM-testable прогноз меню на [targetDateIso] на основе истории и цикла [cycleDays].
     */
    fun predictMenuForDate(
        history: Map<String, CachedDayMenu>,
        targetDateIso: String,
        cycleDays: Int = DEFAULT_CYCLE_DAYS,
    ): PredictedDayMenu? {
        if (history.isEmpty() || cycleDays <= 0) return null
        val targetDate = runCatching { LocalDate.parse(targetDateIso.trim().take(10)) }.getOrNull()
            ?: return null

        // Сначала ищем ближайший прошлый цикл (target - k * cycleDays)
        for (k in 1..6) {
            val candidateIso = targetDate.minusDays(k.toLong() * cycleDays).toString()
            val found = history[candidateIso]
            if (found != null && !found.isEmpty) {
                return PredictedDayMenu(
                    targetDateIso = targetDate.toString(),
                    sourceDateIso = candidateIso,
                    cycleDays = cycleDays,
                    breakfast = found.breakfast,
                    lunch = found.lunch,
                    confidence = (0.92 - (k - 1) * 0.06).coerceAtLeast(0.60),
                )
            }
        }

        // Если прошлых данных нет, но есть будущие в том же цикле (например, просмотр прошлой даты)
        for (k in 1..4) {
            val candidateIso = targetDate.plusDays(k.toLong() * cycleDays).toString()
            val found = history[candidateIso]
            if (found != null && !found.isEmpty) {
                return PredictedDayMenu(
                    targetDateIso = targetDate.toString(),
                    sourceDateIso = candidateIso,
                    cycleDays = cycleDays,
                    breakfast = found.breakfast,
                    lunch = found.lunch,
                    confidence = 0.72,
                )
            }
        }

        return null
    }

    private fun dayMenuSimilarity(a: CachedDayMenu, b: CachedDayMenu): Double {
        val tokensA = (a.breakfast + a.lunch).map { normalizeDishForMatch(it) }.filter { it.isNotBlank() }.toSet()
        val tokensB = (b.breakfast + b.lunch).map { normalizeDishForMatch(it) }.filter { it.isNotBlank() }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val inter = tokensA.intersect(tokensB).size.toDouble()
        val union = tokensA.union(tokensB).size.toDouble()
        return if (union == 0.0) 0.0 else inter / union
    }

    private fun normalizeDishForMatch(dish: String): String =
        dish.lowercase(Locale("ru"))
            .replace('ё', 'е')
            .replace(Regex("[^а-яa-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}

/**
 * Умный анализатор меню «Завтрак и обед»:
 * - Группировка блюд (основное + гарнир, суп + дополнение, отделение повторяющейся базы).
 * - Классификация сырых `MealMenuItem` на завтрак и обед.
 * - Точное планирование уведомлений через AlarmManager (~0% батареи).
 */
object MealsSmartAnalyzer {

    private const val TAG = "MealsSmartAnalyzer"
    private const val PREFS_CONFIG = "meals_notify_config"
    private const val KEY_CONFIG_JSON = "config_json_v1"

    const val ACTION_BREAKFAST_ALERT = "ru.mesh.expressive.action.MEALS_BREAKFAST_ALERT"
    const val ACTION_LUNCH_ALERT = "ru.mesh.expressive.action.MEALS_LUNCH_ALERT"
    const val EXTRA_MEAL_TYPE = "extra_meal_type"
    const val MEAL_TYPE_BREAKFAST = "BREAKFAST"
    const val MEAL_TYPE_LUNCH = "LUNCH"

    private const val REQ_CODE_BREAKFAST = 48201
    private const val REQ_CODE_LUNCH = 48202

    private val gson = Gson()
    private val PREFERRED_SCHOOL_CYCLES = listOf(14, 21, 10, 20, 28)
    private const val MIN_CYCLE_SIMILARITY = 0.35

    private data class CycleCandidateScore(
        val period: Int,
        val avgSimilarity: Double,
        val matchedPairs: Int,
        val directPairs: Int,
        val preferredRank: Int,
    )

    /**
     * Pure JVM-testable автоопределение длины цикла школьного меню.
     *
     * Конвертирует ключи `yyyy-MM-dd` в epoch days; для каждого периода `p in candidateRange`
     * сравнивает все пары дат `(d1, d2)`, у которых `abs(d2 - d1)` равно `p` или кратно `k * p`,
     * считает средний коэффициент Жаккара нормализованных наборов блюд без универсальной базы
     * (хлеб/чай/вода и т.д.), требует минимум 1 совпавшую пару, предпочитает максимальное сходство
     * (тай-брейк: больше пар -> прямые пары -> популярные школьные циклы `14, 21, 10, 20, 28`).
     * При недостатке истории возвращает [fallbackDays] с `confidencePercent = 0`.
     */
    fun detectMealCycleLength(
        datedDishSets: Map<String, Set<String>>,
        candidateRange: IntRange = 7..28,
        fallbackDays: Int = MealsCycleStore.DEFAULT_CYCLE_DAYS,
    ): MealCycleDetectionResult {
        val mergedByEpoch = linkedMapOf<Long, MutableSet<String>>()
        for ((rawDate, rawDishes) in datedDishSets) {
            val epochDay = parseIsoEpochDay(rawDate) ?: continue
            val filtered = rawDishes
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !isBaseItem(it) }
                .map { normalizeDishForCycle(it) }
                .filter { it.isNotBlank() }
                .toList()
            if (filtered.isEmpty()) continue
            mergedByEpoch.getOrPut(epochDay) { linkedSetOf() }.addAll(filtered)
        }

        val parsedDays = mergedByEpoch.entries
            .sortedBy { it.key }
            .map { it.key to it.value.toSet() }

        val sampleDays = parsedDays.size
        if (sampleDays < 2) {
            return MealCycleDetectionResult(
                cycleDays = fallbackDays,
                confidencePercent = 0,
                matchedPairs = 0,
                sampleDays = sampleDays,
                isManualOverride = false,
            )
        }

        var best: CycleCandidateScore? = null

        for (period in candidateRange) {
            if (period <= 0) continue
            var pairs = 0
            var directPairs = 0
            var simSum = 0.0

            for (i in 0 until sampleDays) {
                val (d1, dishes1) = parsedDays[i]
                for (j in (i + 1) until sampleDays) {
                    val (d2, dishes2) = parsedDays[j]
                    val diff = abs(d2 - d1)
                    if (diff >= period && diff % period == 0L) {
                        simSum += jaccardSimilarity(dishes1, dishes2)
                        pairs++
                        if (diff == period.toLong()) {
                            directPairs++
                        }
                    }
                }
            }

            if (pairs < 1) continue
            val avgSim = simSum / pairs.toDouble()
            if (avgSim < MIN_CYCLE_SIMILARITY) continue

            val prefIdx = PREFERRED_SCHOOL_CYCLES.indexOf(period).let { if (it >= 0) it else Int.MAX_VALUE }
            val candidate = CycleCandidateScore(
                period = period,
                avgSimilarity = avgSim,
                matchedPairs = pairs,
                directPairs = directPairs,
                preferredRank = prefIdx,
            )

            if (best == null || isBetterCycleCandidate(candidate, best)) {
                best = candidate
            }
        }

        val winner = best ?: return MealCycleDetectionResult(
            cycleDays = fallbackDays,
            confidencePercent = 0,
            matchedPairs = 0,
            sampleDays = sampleDays,
            isManualOverride = false,
        )

        return MealCycleDetectionResult(
            cycleDays = winner.period,
            confidencePercent = (winner.avgSimilarity * 100.0).roundToInt().coerceIn(1, 100),
            matchedPairs = winner.matchedPairs,
            sampleDays = sampleDays,
            isManualOverride = false,
        )
    }

    /**
     * Обёртка над [detectMealCycleLength] для кэшированной истории [CachedDayMenu].
     */
    fun detectMealCycleLengthFromHistory(
        history: Map<String, CachedDayMenu>,
        candidateRange: IntRange = 7..28,
        fallbackDays: Int = MealsCycleStore.DEFAULT_CYCLE_DAYS,
    ): MealCycleDetectionResult {
        val dishSets = history.mapValues { (_, menu) ->
            (menu.breakfast + menu.lunch).toSet()
        }
        return detectMealCycleLength(
            datedDishSets = dishSets,
            candidateRange = candidateRange,
            fallbackDays = fallbackDays,
        )
    }

    /**
     * Учитывает настройки пользователя в [VibeAdvancedSettingsStore]:
     * если автоопределение выключено — возвращает ручной период `mealCycleManualDays`,
     * иначе запускает [detectMealCycleLengthFromHistory].
     */
    fun resolveMealCycle(
        context: Context?,
        history: Map<String, CachedDayMenu>,
        candidateRange: IntRange = 7..28,
    ): MealCycleDetectionResult {
        val settings = VibeAdvancedSettingsStore.current(context)
        if (!settings.mealCycleAutoDetect) {
            return MealCycleDetectionResult(
                cycleDays = settings.mealCycleManualDays.coerceIn(candidateRange.first, candidateRange.last),
                confidencePercent = 100,
                matchedPairs = 0,
                sampleDays = history.size,
                isManualOverride = true,
            )
        }
        return detectMealCycleLengthFromHistory(
            history = history,
            candidateRange = candidateRange,
            fallbackDays = MealsCycleStore.DEFAULT_CYCLE_DAYS,
        )
    }

    private fun isBetterCycleCandidate(a: CycleCandidateScore, b: CycleCandidateScore): Boolean {
        val simDiff = a.avgSimilarity - b.avgSimilarity
        if (abs(simDiff) > 1e-4) return simDiff > 0.0
        if (a.matchedPairs != b.matchedPairs) return a.matchedPairs > b.matchedPairs
        val aHasDirect = a.directPairs > 0
        val bHasDirect = b.directPairs > 0
        if (aHasDirect != bHasDirect) return aHasDirect
        if (a.directPairs != b.directPairs) return a.directPairs > b.directPairs
        if (a.preferredRank != b.preferredRank) return a.preferredRank < b.preferredRank
        return a.period < b.period
    }

    private fun parseIsoEpochDay(rawDate: String): Long? {
        val clean = rawDate.trim().substringBefore("T").substringBefore(" ")
        if (clean.length < 10) return null
        return runCatching { LocalDate.parse(clean.take(10)).toEpochDay() }.getOrNull()
    }

    private fun normalizeDishForCycle(dish: String): String =
        dish.lowercase(Locale("ru"))
            .replace('ё', 'е')
            .replace(Regex("[^а-яa-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return if (union <= 0.0) 0.0 else inter / union
    }

    private val BASE_ITEM_KEYWORDS = listOf(
        "хлеб",
        "батон",
        "чай",
        "какао",
        "компот",
        "сахар",
        "напиток",
        "вода",
        "лимон",
        "масло",
        "сыр",
        "сок",
        "кисель",
    )

    private val MAIN_DISH_KEYWORDS = listOf(
        "котлет",
        "тефтел",
        "биточк",
        "рыб",
        "куриц",
        "гуляш",
        "шницел",
        "сосиск",
        "фрикадел",
        "филе",
        "поджарк",
        "жарко",
        "бефстроганов",
        "азу",
        "печен",
        "мяс",
        "индейк",
        "говядин",
        "цыплен",
    )

    private val SIDE_DISH_KEYWORDS = listOf(
        "пюре",
        "гречк",
        "гречнев",
        "рис",
        "макарон",
        "картофел",
        "капуст",
        "овощ",
        "спагетти",
        "вермишел",
        "рожк",
        "перлов",
        "булгур",
    )

    private val SOUP_KEYWORDS = listOf(
        "суп",
        "борщ",
        "щи",
        "рассольник",
        "солянк",
        "уха",
        "бульон",
        "свекольник",
    )

    private val SOUP_EXTRA_KEYWORDS = listOf(
        "гренк",
        "сметан",
        "сухарик",
    )

    /**
     * Pure JVM-testable группировка сырых блюд школьного меню.
     * - Отделяет базовые повторяющиеся позиции (хлеб, чай, сахар, масло, сыр, сок и т.д.) в [GroupedMealMenu.baseItems].
     * - Объединяет основное блюдо + гарнир (`"$main с $side"`).
     * - Объединяет суп + дополнение (`"$soup с $extra"`).
     */
    fun groupMealDishes(rawDishes: List<String>): GroupedMealMenu {
        val cleaned = rawDishes
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale("ru")) }

        if (cleaned.isEmpty()) return GroupedMealMenu(emptyList(), emptyList())

        val baseItems = mutableListOf<String>()
        val remaining = mutableListOf<String>()

        for (dish in cleaned) {
            if (isBaseItem(dish)) {
                baseItems.add(dish)
            } else {
                remaining.add(dish)
            }
        }

        val used = BooleanArray(remaining.size)
        val mergedCourses = mutableListOf<String>()

        // 1. Суп + дополнение (гренки / сметана / сухарики)
        for (i in remaining.indices) {
            if (used[i]) continue
            if (!isSoup(remaining[i])) continue
            val extraIdx = remaining.indices.firstOrNull { j ->
                j != i && !used[j] && isSoupExtra(remaining[j])
            }
            if (extraIdx != null) {
                used[i] = true
                used[extraIdx] = true
                mergedCourses.add(mergeWithPreposition(remaining[i], remaining[extraIdx]))
            }
        }

        // 2. Основное блюдо + гарнир
        for (i in remaining.indices) {
            if (used[i]) continue
            if (!isMainDish(remaining[i])) continue
            val sideIdx = remaining.indices.firstOrNull { j ->
                j != i && !used[j] && isSideDish(remaining[j]) && !isMainDish(remaining[j])
            }
            if (sideIdx != null) {
                used[i] = true
                used[sideIdx] = true
                mergedCourses.add(mergeWithPreposition(remaining[i], remaining[sideIdx]))
            }
        }

        // 3. Остальные блюда в исходном порядке
        for (i in remaining.indices) {
            if (!used[i]) {
                mergedCourses.add(remaining[i])
            }
        }

        return GroupedMealMenu(
            mainCourses = mergedCourses,
            baseItems = baseItems,
        )
    }

    /**
     * Форматирует сгруппированное меню в компактную строку для уведомлений и превью.
     */
    fun formatGroupedSummary(
        grouped: GroupedMealMenu,
        includeBase: Boolean = true,
    ): String {
        val parts = mutableListOf<String>()
        if (grouped.mainCourses.isNotEmpty()) {
            parts.add(grouped.mainCourses.joinToString(" • "))
        }
        if (includeBase && grouped.baseItems.isNotEmpty()) {
            parts.add("База: ${grouped.baseItems.joinToString(", ")}")
        }
        return parts.joinToString("\n")
    }

    /**
     * Извлекает списки блюд для завтрака и обеда из списка [MealMenuItem] за указанную дату.
     * Игнорирует позиции буфета, если есть столовые комплексы.
     */
    fun extractBreakfastAndLunch(
        menuItems: List<MealMenuItem>,
        dateIso: String,
    ): CachedDayMenu {
        val forDate = menuItems.filter { item ->
            item.date.isBlank() || item.date.take(10) == dateIso.take(10)
        }
        if (forDate.isEmpty()) return CachedDayMenu()

        val breakfast = mutableListOf<String>()
        val lunch = mutableListOf<String>()

        for (item in forDate) {
            val catLow = item.category.lowercase(Locale("ru"))
            val titleLow = item.title.lowercase(Locale("ru"))
            if (catLow.contains("буфет") || titleLow.contains("буфет")) continue

            val dishes = item.dishes
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .ifEmpty {
                    val t = item.title.trim()
                    if (t.isNotBlank() && !t.equals(item.category, ignoreCase = true)) listOf(t) else emptyList()
                }
            if (dishes.isEmpty()) continue

            when {
                catLow.contains("завтрак") || titleLow.contains("завтрак") -> {
                    breakfast.addAll(dishes)
                }
                catLow.contains("обед") || titleLow.contains("обед") ||
                    catLow.contains("комплекс") || titleLow.contains("комплекс") -> {
                    lunch.addAll(dishes)
                }
                else -> {
                    // Если категория не указана явно — определяем по характерным блюдам
                    val joined = dishes.joinToString(" ").lowercase(Locale("ru"))
                    if (joined.contains("каша") || joined.contains("омлет") || joined.contains("сырник") || joined.contains("запеканк")) {
                        breakfast.addAll(dishes)
                    } else {
                        lunch.addAll(dishes)
                    }
                }
            }
        }

        return CachedDayMenu(
            breakfast = breakfast.distinctBy { it.lowercase(Locale("ru")) },
            lunch = lunch.distinctBy { it.lowercase(Locale("ru")) },
        )
    }

    /**
     * Pure JVM-testable расчёт ближайшего времени срабатывания будильника в миллисекундах.
     */
    fun computeNextTriggerMs(
        hour: Int,
        minute: Int,
        weekdaysOnly: Boolean,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        var targetDate = nowZdt.toLocalDate()
        var candidate = LocalDateTime.of(targetDate, LocalTime.of(safeHour, safeMinute))
            .atZone(zoneId)

        if (!candidate.toInstant().toEpochMilli().let { it > nowMs + 1_000L }) {
            targetDate = targetDate.plusDays(1)
            candidate = LocalDateTime.of(targetDate, LocalTime.of(safeHour, safeMinute)).atZone(zoneId)
        }

        if (weekdaysOnly) {
            while (candidate.dayOfWeek == DayOfWeek.SATURDAY || candidate.dayOfWeek == DayOfWeek.SUNDAY) {
                targetDate = targetDate.plusDays(1)
                candidate = LocalDateTime.of(targetDate, LocalTime.of(safeHour, safeMinute)).atZone(zoneId)
            }
        }

        return candidate.toInstant().toEpochMilli()
    }

    fun loadNotificationConfig(context: Context?): MealsNotificationConfig {
        if (context == null) return MealsNotificationConfig()
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_CONFIG, Context.MODE_PRIVATE)
                .getString(KEY_CONFIG_JSON, null)
        }.getOrNull() ?: return MealsNotificationConfig()
        return runCatching {
            gson.fromJson(raw, MealsNotificationConfig::class.java) ?: MealsNotificationConfig()
        }.getOrDefault(MealsNotificationConfig())
    }

    fun saveNotificationConfig(context: Context?, config: MealsNotificationConfig) {
        if (context == null) return
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_CONFIG, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CONFIG_JSON, gson.toJson(config))
                .apply()
        }
    }

    /**
     * Планирует (или отменяет) точные AlarmManager-уведомления на завтрак и обед (~0% батареи).
     */
    fun schedule(
        context: Context,
        config: MealsNotificationConfig,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        saveNotificationConfig(appCtx, config)
        cancel(appCtx)
        if (!config.enabled) return

        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return

        val breakfastTrigger = computeNextTriggerMs(
            hour = config.breakfastHour,
            minute = config.breakfastMinute,
            weekdaysOnly = config.weekdaysOnly,
            nowMs = nowMs,
        )
        val lunchTrigger = computeNextTriggerMs(
            hour = config.lunchHour,
            minute = config.lunchMinute,
            weekdaysOnly = config.weekdaysOnly,
            nowMs = nowMs,
        )

        scheduleSingle(
            appCtx = appCtx,
            alarmManager = alarmManager,
            action = ACTION_BREAKFAST_ALERT,
            mealType = MEAL_TYPE_BREAKFAST,
            requestCode = REQ_CODE_BREAKFAST,
            triggerAtMs = breakfastTrigger,
        )
        scheduleSingle(
            appCtx = appCtx,
            alarmManager = alarmManager,
            action = ACTION_LUNCH_ALERT,
            mealType = MEAL_TYPE_LUNCH,
            requestCode = REQ_CODE_LUNCH,
            triggerAtMs = lunchTrigger,
        )
    }

    fun cancel(context: Context) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        listOf(
            Triple(ACTION_BREAKFAST_ALERT, MEAL_TYPE_BREAKFAST, REQ_CODE_BREAKFAST),
            Triple(ACTION_LUNCH_ALERT, MEAL_TYPE_LUNCH, REQ_CODE_LUNCH),
        ).forEach { (act, mealType, reqCode) ->
            val intent = Intent(appCtx, MealsNotificationReceiver::class.java).apply {
                action = act
                putExtra(EXTRA_MEAL_TYPE, mealType)
            }
            val pi = PendingIntent.getBroadcast(
                appCtx,
                reqCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun scheduleSingle(
        appCtx: Context,
        alarmManager: AlarmManager,
        action: String,
        mealType: String,
        requestCode: Int,
        triggerAtMs: Long,
    ) {
        val intent = Intent(appCtx, MealsNotificationReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_MEAL_TYPE, mealType)
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to schedule meals alert ($mealType): ${e.message}")
        }
    }

    private fun isBaseItem(dish: String): Boolean {
        val low = dish.lowercase(Locale("ru")).replace('ё', 'е')
        // Сырники / сырный суп — не базовый «сыр»
        if (low.contains("сырник") || low.contains("сырн")) return false
        // Масляный крем / с маслом в основном блюде — проверяем, чтобы не зацепить кашу с маслом
        if ((low.contains("каш") || low.contains("пюре") || low.contains("макарон") || low.contains("омлет")) &&
            low.contains("масл")
        ) {
            return false
        }
        return BASE_ITEM_KEYWORDS.any { kw ->
            if (kw == "сыр") {
                Regex("(^|\\s)сыр(\\s|,|\\.|\\(|$)").containsMatchIn(low)
            } else {
                low.contains(kw)
            }
        }
    }

    private fun isMainDish(dish: String): Boolean {
        val low = dish.lowercase(Locale("ru")).replace('ё', 'е')
        if (isSoup(dish)) return false
        return MAIN_DISH_KEYWORDS.any { low.contains(it) }
    }

    private fun isSideDish(dish: String): Boolean {
        val low = dish.lowercase(Locale("ru")).replace('ё', 'е')
        if (isSoup(dish)) return false
        return SIDE_DISH_KEYWORDS.any { low.contains(it) }
    }

    private fun isSoup(dish: String): Boolean {
        val low = dish.lowercase(Locale("ru")).replace('ё', 'е')
        return SOUP_KEYWORDS.any { kw ->
            if (kw == "щи" || kw == "уха") {
                Regex("(^|\\s)$kw(\\s|,|\\.|\\(|$)").containsMatchIn(low)
            } else {
                low.contains(kw)
            }
        }
    }

    private fun isSoupExtra(dish: String): Boolean {
        val low = dish.lowercase(Locale("ru")).replace('ё', 'е')
        return SOUP_EXTRA_KEYWORDS.any { low.contains(it) }
    }

    private fun mergeWithPreposition(primary: String, secondary: String): String {
        val cleanPrimary = primary.trim()
        val cleanSecondary = secondary.trim().replaceFirstChar { it.lowercase(Locale("ru")) }
        return "$cleanPrimary с $cleanSecondary"
    }
}
