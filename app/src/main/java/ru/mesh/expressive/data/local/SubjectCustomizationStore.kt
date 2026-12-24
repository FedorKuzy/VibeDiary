package ru.mesh.expressive.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.mesh.expressive.data.model.MealTransaction
import ru.mesh.expressive.data.model.MealTransactionItem
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.model.VacationPeriodInfo
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

enum class SubjectIconCategory(
    val titleRu: String,
    val toneIndex: Int
) {
    MATH("Математика", 0),
    PHYSICS("Физика и астрономия", 1),
    CHEMISTRY("Химия", 2),
    BIOLOGY("Биология и экология", 0),
    INFORMATICS("Информатика и ИКТ", 1),
    LITERATURE("Русский и литература", 2),
    FOREIGN_LANG("Иностранные языки", 1),
    HISTORY_SOCIAL("История и общество", 2),
    GEOGRAPHY("География", 0),
    SPORT_SAFETY("Физкультура и ОБЗР", 2),
    ARTS_TECH("Творчество и труд", 1),
    DEFAULT("Общие предметы", 0)
}

data class SubjectIconOption(
    val id: String,
    val labelRu: String,
    val category: SubjectIconCategory,
    val isMinimalist: Boolean = false
)

/**
 * Каталог векторных иконок Material 3 Expressive:
 * по 5 подобранных иконок (минималистичные контурные + выразительные тематические) на каждую категорию предметов.
 */
object SubjectIconCatalog {

    val iconsByCategory: Map<SubjectIconCategory, List<SubjectIconOption>> = linkedMapOf(
        SubjectIconCategory.MATH to listOf(
            SubjectIconOption("math_calculate", "Калькулятор", SubjectIconCategory.MATH, isMinimalist = false),
            SubjectIconOption("math_functions", "Функция", SubjectIconCategory.MATH, isMinimalist = true),
            SubjectIconOption("math_architecture", "Циркуль", SubjectIconCategory.MATH, isMinimalist = false),
            SubjectIconOption("math_timeline", "График", SubjectIconCategory.MATH, isMinimalist = true),
            SubjectIconOption("math_category", "Фигуры", SubjectIconCategory.MATH, isMinimalist = true)
        ),
        SubjectIconCategory.PHYSICS to listOf(
            SubjectIconOption("phys_bolt", "Энергия", SubjectIconCategory.PHYSICS, isMinimalist = false),
            SubjectIconOption("phys_science", "Опыт", SubjectIconCategory.PHYSICS, isMinimalist = true),
            SubjectIconOption("phys_hub", "Атом", SubjectIconCategory.PHYSICS, isMinimalist = true),
            SubjectIconOption("phys_satellite", "Космос", SubjectIconCategory.PHYSICS, isMinimalist = false),
            SubjectIconOption("phys_speed", "Динамика", SubjectIconCategory.PHYSICS, isMinimalist = true)
        ),
        SubjectIconCategory.CHEMISTRY to listOf(
            SubjectIconOption("chem_science", "Колба", SubjectIconCategory.CHEMISTRY, isMinimalist = false),
            SubjectIconOption("chem_biotech", "Лаборатория", SubjectIconCategory.CHEMISTRY, isMinimalist = false),
            SubjectIconOption("chem_bubbles", "Молекулы", SubjectIconCategory.CHEMISTRY, isMinimalist = true),
            SubjectIconOption("chem_opacity", "Раствор", SubjectIconCategory.CHEMISTRY, isMinimalist = true),
            SubjectIconOption("chem_fire", "Реакция", SubjectIconCategory.CHEMISTRY, isMinimalist = false)
        ),
        SubjectIconCategory.BIOLOGY to listOf(
            SubjectIconOption("bio_eco", "Лист", SubjectIconCategory.BIOLOGY, isMinimalist = false),
            SubjectIconOption("bio_spa", "Природа", SubjectIconCategory.BIOLOGY, isMinimalist = true),
            SubjectIconOption("bio_biotech", "Микроскоп", SubjectIconCategory.BIOLOGY, isMinimalist = false),
            SubjectIconOption("bio_forest", "Экосистема", SubjectIconCategory.BIOLOGY, isMinimalist = true),
            SubjectIconOption("bio_favorite", "Анатомия", SubjectIconCategory.BIOLOGY, isMinimalist = false)
        ),
        SubjectIconCategory.INFORMATICS to listOf(
            SubjectIconOption("info_code", "Код", SubjectIconCategory.INFORMATICS, isMinimalist = true),
            SubjectIconOption("info_terminal", "Терминал", SubjectIconCategory.INFORMATICS, isMinimalist = false),
            SubjectIconOption("info_memory", "Процессор", SubjectIconCategory.INFORMATICS, isMinimalist = true),
            SubjectIconOption("info_laptop", "Ноутбук", SubjectIconCategory.INFORMATICS, isMinimalist = false),
            SubjectIconOption("info_data", "Структуры", SubjectIconCategory.INFORMATICS, isMinimalist = true)
        ),
        SubjectIconCategory.LITERATURE to listOf(
            SubjectIconOption("lit_menubook", "Книга", SubjectIconCategory.LITERATURE, isMinimalist = false),
            SubjectIconOption("lit_stories", "Том", SubjectIconCategory.LITERATURE, isMinimalist = true),
            SubjectIconOption("lit_editnote", "Конспект", SubjectIconCategory.LITERATURE, isMinimalist = true),
            SubjectIconOption("lit_quill", "Перо", SubjectIconCategory.LITERATURE, isMinimalist = false),
            SubjectIconOption("lit_translate", "Слово", SubjectIconCategory.LITERATURE, isMinimalist = true)
        ),
        SubjectIconCategory.FOREIGN_LANG to listOf(
            SubjectIconOption("lang_translate", "Перевод", SubjectIconCategory.FOREIGN_LANG, isMinimalist = false),
            SubjectIconOption("lang_language", "Глобус", SubjectIconCategory.FOREIGN_LANG, isMinimalist = true),
            SubjectIconOption("lang_forum", "Диалог", SubjectIconCategory.FOREIGN_LANG, isMinimalist = false),
            SubjectIconOption("lang_public", "Мир", SubjectIconCategory.FOREIGN_LANG, isMinimalist = true),
            SubjectIconOption("lang_voice", "Речь", SubjectIconCategory.FOREIGN_LANG, isMinimalist = false)
        ),
        SubjectIconCategory.HISTORY_SOCIAL to listOf(
            SubjectIconOption("hist_balance", "Античность", SubjectIconCategory.HISTORY_SOCIAL, isMinimalist = false),
            SubjectIconOption("hist_gavel", "Право", SubjectIconCategory.HISTORY_SOCIAL, isMinimalist = false),
            SubjectIconOption("hist_public", "Эпоха", SubjectIconCategory.HISTORY_SOCIAL, isMinimalist = true),
            SubjectIconOption("hist_groups", "Общество", SubjectIconCategory.HISTORY_SOCIAL, isMinimalist = true),
            SubjectIconOption("hist_trending", "Экономика", SubjectIconCategory.HISTORY_SOCIAL, isMinimalist = true)
        ),
        SubjectIconCategory.GEOGRAPHY to listOf(
            SubjectIconOption("geo_public", "Земля", SubjectIconCategory.GEOGRAPHY, isMinimalist = false),
            SubjectIconOption("geo_explore", "Компас", SubjectIconCategory.GEOGRAPHY, isMinimalist = true),
            SubjectIconOption("geo_terrain", "Рельеф", SubjectIconCategory.GEOGRAPHY, isMinimalist = false),
            SubjectIconOption("geo_map", "Карта", SubjectIconCategory.GEOGRAPHY, isMinimalist = true),
            SubjectIconOption("geo_travel", "Атлас", SubjectIconCategory.GEOGRAPHY, isMinimalist = false)
        ),
        SubjectIconCategory.SPORT_SAFETY to listOf(
            SubjectIconOption("sport_fitness", "Сила", SubjectIconCategory.SPORT_SAFETY, isMinimalist = false),
            SubjectIconOption("sport_basketball", "Мяч", SubjectIconCategory.SPORT_SAFETY, isMinimalist = false),
            SubjectIconOption("sport_run", "Бег", SubjectIconCategory.SPORT_SAFETY, isMinimalist = true),
            SubjectIconOption("sport_shield", "Защита", SubjectIconCategory.SPORT_SAFETY, isMinimalist = true),
            SubjectIconOption("sport_safety", "ОБЗР", SubjectIconCategory.SPORT_SAFETY, isMinimalist = false)
        ),
        SubjectIconCategory.ARTS_TECH to listOf(
            SubjectIconOption("art_palette", "Палитра", SubjectIconCategory.ARTS_TECH, isMinimalist = false),
            SubjectIconOption("art_brush", "Кисть", SubjectIconCategory.ARTS_TECH, isMinimalist = true),
            SubjectIconOption("art_music", "Музыка", SubjectIconCategory.ARTS_TECH, isMinimalist = false),
            SubjectIconOption("art_design", "Дизайн", SubjectIconCategory.ARTS_TECH, isMinimalist = true),
            SubjectIconOption("art_construction", "Труд", SubjectIconCategory.ARTS_TECH, isMinimalist = false)
        ),
        SubjectIconCategory.DEFAULT to listOf(
            SubjectIconOption("def_school", "Учёба", SubjectIconCategory.DEFAULT, isMinimalist = false),
            SubjectIconOption("def_awesome", "Искра", SubjectIconCategory.DEFAULT, isMinimalist = true),
            SubjectIconOption("def_bookmark", "Закладка", SubjectIconCategory.DEFAULT, isMinimalist = true),
            SubjectIconOption("def_star", "Звезда", SubjectIconCategory.DEFAULT, isMinimalist = false),
            SubjectIconOption("def_lightbulb", "Идея", SubjectIconCategory.DEFAULT, isMinimalist = true)
        )
    )

    val allIcons: List<SubjectIconOption> = iconsByCategory.values.flatten()

    private val byIdMap: Map<String, SubjectIconOption> = allIcons.associateBy { it.id }

    fun detectCategory(subjectName: String?): SubjectIconCategory {
        val norm = subjectName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (norm.isEmpty()) return SubjectIconCategory.DEFAULT
        return when {
            norm.contains("матем") || norm.contains("алгебр") || norm.contains("геометр") ||
                norm.contains("вероятност") || norm.contains("статистик") || norm.contains("math") ->
                SubjectIconCategory.MATH

            norm.contains("информат") || norm.contains("программ") || norm.contains("икт") ||
                norm.contains("робот") || norm.contains("алгоритм") || norm.contains("компьют") ->
                SubjectIconCategory.INFORMATICS

            norm.contains("физик") && !norm.contains("физкульт") && !norm.contains("физическ") ||
                norm.contains("астроном") ->
                SubjectIconCategory.PHYSICS

            norm.contains("хими") ->
                SubjectIconCategory.CHEMISTRY

            norm.contains("биолог") || norm.contains("эколог") || norm.contains("окружающ") ||
                norm.contains("природовед") ->
                SubjectIconCategory.BIOLOGY

            norm.contains("англ") || norm.contains("немец") || norm.contains("француз") ||
                norm.contains("испан") || norm.contains("китай") || norm.contains("иностран") ||
                norm.contains("english") || norm.contains("deutsch") || norm.contains("япон") ->
                SubjectIconCategory.FOREIGN_LANG

            norm.contains("русск") || norm.contains("литератур") || norm.contains("родн") ||
                norm.contains("чтени") || norm.contains("реч") || norm.contains("письм") ->
                SubjectIconCategory.LITERATURE

            norm.contains("географ") || norm.contains("краевед") ->
                SubjectIconCategory.GEOGRAPHY

            norm.contains("физкульт") || norm.contains("физ-р") || norm.contains("физическ") ||
                norm.contains("спорт") || norm.contains("обж") || norm.contains("обзр") ||
                norm.contains("безопасн") ->
                SubjectIconCategory.SPORT_SAFETY

            norm.contains("истор") || norm.contains("обществ") || norm.contains("прав") ||
                norm.contains("эконом") || norm.contains("россиевед") || norm.contains("разговор") ||
                norm.contains("орксэ") || norm.contains("однкнр") ->
                SubjectIconCategory.HISTORY_SOCIAL

            norm.contains("изо") || norm.contains("рисован") || norm.contains("музык") ||
                norm.contains("мхк") || norm.contains("искусств") || norm.contains("технолог") ||
                norm.contains("труд") || norm.contains("черчен") || norm.contains("дизайн") ->
                SubjectIconCategory.ARTS_TECH

            else -> SubjectIconCategory.DEFAULT
        }
    }

    fun curatedIconsForSubject(subjectName: String?): List<SubjectIconOption> {
        val category = detectCategory(subjectName)
        return iconsByCategory[category] ?: iconsByCategory.getValue(SubjectIconCategory.DEFAULT)
    }

    fun defaultIconForSubject(subjectName: String?): SubjectIconOption =
        curatedIconsForSubject(subjectName).first()

    fun findById(iconId: String?): SubjectIconOption? {
        val clean = iconId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (clean.isEmpty()) null else byIdMap[clean]
    }

    fun resolveIconForSubject(
        subjectName: String,
        state: SubjectCustomizationState
    ): SubjectIconOption {
        val key = SubjectCustomizationStore.normalizeKey(subjectName)
        val savedId = state.customIconIds[key]
        return findById(savedId) ?: defaultIconForSubject(subjectName)
    }
}

data class SubjectCustomizationState(
    @SerializedName("customNames")
    val customNames: Map<String, String> = emptyMap(),
    @SerializedName("customEmojis")
    val customEmojis: Map<String, String> = emptyMap(),
    @SerializedName("customIconIds")
    val customIconIds: Map<String, String> = emptyMap(),
    @SerializedName("hiddenSubjects")
    val hiddenSubjects: Set<String> = emptySet()
) {
    fun normalized(): SubjectCustomizationState {
        val cleanNames = (customNames ?: emptyMap())
            .entries
            .mapNotNull { (k, v) ->
                val nk = SubjectCustomizationStore.normalizeKey(k)
                val nv = v.trim().take(48)
                if (nk.isEmpty() || nv.isEmpty()) null else nk to nv
            }
            .toMap()
        val cleanEmojis = (customEmojis ?: emptyMap())
            .entries
            .mapNotNull { (k, v) ->
                val nk = SubjectCustomizationStore.normalizeKey(k)
                val nv = v.trim().take(8)
                if (nk.isEmpty() || nv.isEmpty()) null else nk to nv
            }
            .toMap()
        val cleanIconIds = (customIconIds ?: emptyMap())
            .entries
            .mapNotNull { (k, v) ->
                val nk = SubjectCustomizationStore.normalizeKey(k)
                val nv = v.trim().lowercase(Locale.ROOT).take(40)
                if (nk.isEmpty() || nv.isEmpty() || SubjectIconCatalog.findById(nv) == null) null else nk to nv
            }
            .toMap()
        val cleanHidden = (hiddenSubjects ?: emptySet())
            .mapNotNull { raw ->
                val nk = SubjectCustomizationStore.normalizeKey(raw)
                nk.ifEmpty { null }
            }
            .toSet()
        return SubjectCustomizationState(
            customNames = cleanNames,
            customEmojis = cleanEmojis,
            customIconIds = cleanIconIds,
            hiddenSubjects = cleanHidden
        )
    }
}

data class PeriodComparisonEntry(
    val title: String,
    val weightedAverage: Double,
    val subjectsCount: Int,
    val marksCount: Int
)

/**
 * Локальное хранилище кастомизации предметов VibeДневник v5.1.0:
 * переименование, векторные иконки (по 5 на предмет), эмодзи и локальное скрытие/удаление.
 */
object SubjectCustomizationStore {
    const val PREFS_NAME = "vibe_subject_customization_v1"
    private const val KEY_JSON = "customization_json"
    private val gson = Gson()

    val QUICK_EMOJIS: List<String> = listOf(
        "📐", "⚡", "🧪", "🧬", "🌍", "💻", "📚", "🇬🇧", "📜", "⚽", "🎨", "🎵"
    )

    private val _state = MutableStateFlow(SubjectCustomizationState())
    val state: StateFlow<SubjectCustomizationState> = _state.asStateFlow()

    @Volatile
    private var loadedFromPrefs = false

    fun normalizeKey(subjectName: String?): String =
        subjectName?.trim()?.lowercase(Locale.ROOT).orEmpty()

    fun serialize(state: SubjectCustomizationState): String =
        gson.toJson(state.normalized())

    fun parse(rawJson: String?): SubjectCustomizationState {
        if (rawJson.isNullOrBlank()) return SubjectCustomizationState()
        return runCatching {
            val parsed = gson.fromJson(rawJson, SubjectCustomizationState::class.java)
            (parsed ?: SubjectCustomizationState()).normalized()
        }.getOrDefault(SubjectCustomizationState())
    }

    fun load(context: Context?): SubjectCustomizationState {
        if (context == null) return _state.value
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_JSON, null)
        }.getOrNull()
        val parsed = parse(raw)
        loadedFromPrefs = true
        _state.value = parsed
        return parsed
    }

    fun ensureLoaded(context: Context?): SubjectCustomizationState =
        if (!loadedFromPrefs && context != null) load(context) else _state.value

    fun current(context: Context? = null): SubjectCustomizationState =
        if (!loadedFromPrefs && context != null) load(context) else _state.value

    fun save(context: Context?, state: SubjectCustomizationState): SubjectCustomizationState {
        val clean = state.normalized()
        loadedFromPrefs = true
        _state.value = clean
        if (context != null) {
            val json = serialize(clean)
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_JSON, json)
                    .apply()
            }
        }
        return clean
    }

    fun update(
        context: Context?,
        transform: (SubjectCustomizationState) -> SubjectCustomizationState
    ): SubjectCustomizationState {
        val base = current(context)
        return save(context, transform(base))
    }

    fun setCustomName(
        context: Context?,
        originalName: String,
        customName: String
    ): SubjectCustomizationState {
        val key = normalizeKey(originalName)
        if (key.isEmpty()) return current(context)
        val trimmed = customName.trim().take(48)
        return update(context) { cur ->
            val next = cur.customNames.toMutableMap()
            if (trimmed.isEmpty() || trimmed == originalName.trim()) {
                next.remove(key)
            } else {
                next[key] = trimmed
            }
            cur.copy(customNames = next)
        }
    }

    fun setCustomEmoji(
        context: Context?,
        originalName: String,
        emoji: String
    ): SubjectCustomizationState {
        val key = normalizeKey(originalName)
        if (key.isEmpty()) return current(context)
        val trimmed = emoji.trim().take(8)
        return update(context) { cur ->
            val nextEmojis = cur.customEmojis.toMutableMap()
            val nextIcons = cur.customIconIds.toMutableMap()
            if (trimmed.isEmpty()) {
                nextEmojis.remove(key)
            } else {
                nextEmojis[key] = trimmed
                nextIcons.remove(key)
            }
            cur.copy(customEmojis = nextEmojis, customIconIds = nextIcons)
        }
    }

    fun setCustomIconId(
        context: Context?,
        originalName: String,
        iconId: String
    ): SubjectCustomizationState {
        val key = normalizeKey(originalName)
        if (key.isEmpty()) return current(context)
        val trimmed = iconId.trim().lowercase(Locale.ROOT)
        return update(context) { cur ->
            val nextIcons = cur.customIconIds.toMutableMap()
            val nextEmojis = cur.customEmojis.toMutableMap()
            if (trimmed.isEmpty() || SubjectIconCatalog.findById(trimmed) == null) {
                nextIcons.remove(key)
            } else {
                nextIcons[key] = trimmed
                nextEmojis.remove(key)
            }
            cur.copy(customIconIds = nextIcons, customEmojis = nextEmojis)
        }
    }

    fun setHidden(
        context: Context?,
        originalName: String,
        hidden: Boolean
    ): SubjectCustomizationState {
        val key = normalizeKey(originalName)
        if (key.isEmpty()) return current(context)
        return update(context) { cur ->
            val next = cur.hiddenSubjects.toMutableSet()
            if (hidden) next.add(key) else next.remove(key)
            cur.copy(hiddenSubjects = next)
        }
    }

    fun toggleHidden(
        context: Context?,
        originalName: String
    ): SubjectCustomizationState {
        val key = normalizeKey(originalName)
        if (key.isEmpty()) return current(context)
        return update(context) { cur ->
            val next = cur.hiddenSubjects.toMutableSet()
            if (key in next) next.remove(key) else next.add(key)
            cur.copy(hiddenSubjects = next)
        }
    }

    fun restoreAllHidden(context: Context?): SubjectCustomizationState =
        update(context) { cur -> cur.copy(hiddenSubjects = emptySet()) }

    fun resetSubject(context: Context?, originalName: String): SubjectCustomizationState {
        val key = normalizeKey(originalName)
        if (key.isEmpty()) return current(context)
        return update(context) { cur ->
            cur.copy(
                customNames = cur.customNames - key,
                customEmojis = cur.customEmojis - key,
                customIconIds = cur.customIconIds - key,
                hiddenSubjects = cur.hiddenSubjects - key
            )
        }
    }

    fun resetAll(context: Context?): SubjectCustomizationState =
        save(context, SubjectCustomizationState())

    /**
     * Форматирует отображаемое имя предмета:
     * "$emoji $customName", "$emoji $originalName", "$customName" или "$originalName".
     */
    fun formatDisplayName(originalName: String, state: SubjectCustomizationState): String {
        val trimmedOriginal = originalName.trim()
        if (trimmedOriginal.isEmpty()) return originalName
        val key = normalizeKey(trimmedOriginal)
        val customName = state.customNames[key]?.trim().orEmpty()
        val emoji = state.customEmojis[key]?.trim().orEmpty()
        val baseName = customName.ifBlank { trimmedOriginal }
        return if (emoji.isNotEmpty()) "$emoji $baseName" else baseName
    }

    /**
     * Возвращает имя предмета (кастомное или оригинальное) без префикса-эмодзи —
     * удобно рядом с [SubjectExpressiveIconBadge].
     */
    fun formatNameWithoutEmoji(originalName: String, state: SubjectCustomizationState): String {
        val trimmedOriginal = originalName.trim()
        if (trimmedOriginal.isEmpty()) return originalName
        val key = normalizeKey(trimmedOriginal)
        val customName = state.customNames[key]?.trim().orEmpty()
        return customName.ifBlank { trimmedOriginal }
    }

    /**
     * Проверяет, скрыт ли предмет локально пользователем.
     */
    fun isHidden(originalName: String, state: SubjectCustomizationState): Boolean {
        val key = normalizeKey(originalName)
        if (key.isEmpty()) return false
        return key in state.hiddenSubjects
    }

    /**
     * Считает количество учебных дней (Пн–Пт) строго между [fromDate] и [targetDate],
     * исключая субботы, воскресенья и (при передаче) периоды каникул.
     */
    fun countSchoolDaysUntil(
        fromDate: LocalDate,
        targetDate: LocalDate,
        vacations: List<VacationPeriodInfo> = emptyList()
    ): Int {
        if (!targetDate.isAfter(fromDate)) return 0
        val vacationRanges = vacations.mapNotNull { vac ->
            val start = parseIsoDate(vac.startDate) ?: return@mapNotNull null
            val end = parseIsoDate(vac.endDate) ?: return@mapNotNull null
            if (end.isBefore(start)) null else start to end
        }
        var schoolDays = 0
        var cursor = fromDate.plusDays(1)
        while (cursor.isBefore(targetDate)) {
            val dow = cursor.dayOfWeek
            if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) {
                val inVacation = vacationRanges.any { (start, end) ->
                    !cursor.isBefore(start) && !cursor.isAfter(end)
                }
                if (!inVacation) {
                    schoolDays++
                }
            }
            cursor = cursor.plusDays(1)
        }
        return schoolDays
    }

    /**
     * Вычисляет общую сумму трат и Топ-3 самых частых позиций буфета.
     */
    fun computeTopCafeteriaItems(
        transactions: List<MealTransactionItem>
    ): Pair<Double, List<Pair<String, Int>>> {
        if (transactions.isEmpty()) return 0.0 to emptyList()
        var totalSpend = 0.0
        val countsByKey = linkedMapOf<String, Int>()
        val displayByKey = linkedMapOf<String, String>()

        for (item in transactions) {
            val qty = item.amount.coerceAtLeast(1)
            val price = (item.priceRub ?: 0.0).coerceAtLeast(0.0)
            totalSpend += price * qty

            val cleanName = item.name.trim()
            if (cleanName.isNotEmpty()) {
                val key = cleanName.lowercase(Locale.ROOT)
                displayByKey.putIfAbsent(key, cleanName)
                countsByKey[key] = (countsByKey[key] ?: 0) + qty
            }
        }

        val top3 = countsByKey.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { displayByKey[it.key] ?: it.key }
            )
            .take(3)
            .map { (key, count) -> (displayByKey[key] ?: key) to count }

        return totalSpend to top3
    }

    /**
     * Обёртка над [computeTopCafeteriaItems] для списка транзакций Москвёнка [MealTransaction].
     */
    fun computeTopCafeteriaStats(
        transactions: List<MealTransaction>
    ): Pair<Double, List<Pair<String, Int>>> {
        val debitTxs = transactions.filter { tx ->
            !tx.isPreferential &&
                ((tx.isDebit && tx.amountRub > 0.0) || tx.amountRub < 0.0) &&
                !tx.title.contains("пополнен", ignoreCase = true)
        }
        if (debitTxs.isEmpty()) return 0.0 to emptyList()

        val flattened = mutableListOf<MealTransactionItem>()
        for (tx in debitTxs) {
            if (tx.items.isNotEmpty()) {
                flattened.addAll(tx.items)
            } else {
                val cleanTitle = tx.title.trim()
                if (cleanTitle.isNotEmpty()) {
                    flattened.add(
                        MealTransactionItem(
                            name = cleanTitle,
                            amount = 1,
                            priceRub = abs(tx.amountRub)
                        )
                    )
                }
            }
        }

        val (itemsTotal, top3) = computeTopCafeteriaItems(flattened)
        val txTotal = debitTxs.sumOf { abs(it.amountRub) }
        val totalSpend = if (txTotal > 0.0 && itemsTotal <= 0.0) txTotal else maxOf(itemsTotal, txTotal)
        return totalSpend to top3
    }

    /**
     * Считает средневзвешенные баллы по учебным периодам для карточки «Сравнение периодов»,
     * исключая локально скрытые предметы.
     */
    fun computePeriodComparison(
        subjectSummaries: List<SubjectSummary>,
        state: SubjectCustomizationState = SubjectCustomizationState(),
        showWeighted: Boolean = true
    ): List<PeriodComparisonEntry> {
        val visible = subjectSummaries.filterNot { isHidden(it.subject, state) }
        if (visible.isEmpty()) return emptyList()

        data class Acc(
            val title: String,
            var avgSum: Double = 0.0,
            var subjectsCount: Int = 0,
            var marksCount: Int = 0
        )

        val buckets = linkedMapOf<String, Acc>()
        for (summary in visible) {
            for (period in summary.periods) {
                val cleanTitle = period.title.trim()
                if (cleanTitle.isEmpty()) continue
                val periodAvg = SubjectSummary.computeMarksAverage(
                    marksList = period.marks,
                    showWeighted = showWeighted,
                    fallback = period.average
                )
                if (periodAvg <= 0.0) continue
                val key = cleanTitle.lowercase(Locale.ROOT)
                val acc = buckets.getOrPut(key) { Acc(title = cleanTitle) }
                acc.avgSum += periodAvg
                acc.subjectsCount += 1
                acc.marksCount += if (period.marks.isNotEmpty()) period.marks.size else period.count.coerceAtLeast(0)
            }
        }

        return buckets.values
            .filter { it.subjectsCount > 0 }
            .map { acc ->
                PeriodComparisonEntry(
                    title = acc.title,
                    weightedAverage = acc.avgSum / acc.subjectsCount,
                    subjectsCount = acc.subjectsCount,
                    marksCount = acc.marksCount
                )
            }
    }

    private fun parseIsoDate(raw: String?): LocalDate? {
        val clean = raw?.substringBefore("T")?.trim().orEmpty()
        if (clean.length != 10) return null
        return runCatching { LocalDate.parse(clean) }.getOrNull()
    }
}
