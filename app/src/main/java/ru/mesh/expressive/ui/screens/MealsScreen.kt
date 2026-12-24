package ru.mesh.expressive.ui.screens

import android.app.TimePickerDialog
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FreeBreakfast
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.RestaurantMenu
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.local.SubjectCustomizationStore
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.CachedDayMenu
import ru.mesh.expressive.util.MealCycleDetectionResult
import ru.mesh.expressive.util.MealsCycleStore
import ru.mesh.expressive.util.MealsNotificationConfig
import ru.mesh.expressive.util.MealsSmartAnalyzer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class MealsHistoryFilter(val title: String) {
    ALL("Все"),
    DEBITS("Списания"),
    TOPUPS("Пополнения")
}

private data class MealsBudgetForecast(
    val avgDailySpendRub: Double,
    val spendDaysCount: Int,
    val daysLeft: Double?
)

private fun computeMealsBudgetForecast(
    transactions: List<ru.mesh.expressive.data.model.MealTransaction>,
    balanceRub: Double
): MealsBudgetForecast {
    val spends = transactions.filter { tx ->
        !tx.isPreferential && ((tx.isDebit && tx.amountRub > 0.0) || tx.amountRub < 0.0)
    }
    if (spends.isEmpty()) return MealsBudgetForecast(0.0, 0, null)
    val byDay = spends.groupBy { it.timestamp.trim().substringBefore(" ") }
    val totalSpent = spends.sumOf { kotlin.math.abs(it.amountRub) }
    val avg = totalSpent / byDay.size.coerceAtLeast(1)
    val daysLeft = if (avg > 0.0) (balanceRub.coerceAtLeast(0.0) / avg) else null
    return MealsBudgetForecast(avg, byDay.size, daysLeft)
}

private fun pluralDays(n: Int): String = when {
    n % 10 == 1 && n % 100 != 11 -> "$n школьный день"
    n % 10 in 2..4 && (n % 100 < 10 || n % 100 >= 20) -> "$n школьных дня"
    else -> "$n школьных дней"
}

private fun formatDateLabelRu(date: LocalDate, today: LocalDate): String {
    val ruFmt = DateTimeFormatter.ofPattern("d MMM, EEE", Locale("ru"))
    val base = date.format(ruFmt)
    return when (date) {
        today -> "Сегодня • $base"
        today.plusDays(1) -> "Завтра • $base"
        today.minusDays(1) -> "Вчера • $base"
        else -> base
    }
}

private fun formatHm(hour: Int, minute: Int): String =
    String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MealsScreen(viewModel: MeshMainViewModel) {
    val meals by viewModel.mealsBalance.collectAsState()
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val uriHandler = LocalUriHandler.current
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        VibeAdvancedSettingsStore.load(context)
    }

    val today = remember { LocalDate.now() }
    val todayStr = remember(today) { today.toString() }
    var selectedDate by remember { mutableStateOf(today) }
    val selectedDateIso = remember(selectedDate) { selectedDate.toString() }
    var showDatePicker by remember { mutableStateOf(false) }
    var showCycleDialog by remember { mutableStateOf(false) }

    var useSmartPatterns by remember { mutableStateOf(true) }
    var showTodayMenuSheet by remember { mutableStateOf(false) }
    var historyFilter by remember { mutableStateOf(MealsHistoryFilter.ALL) }
    var historyQuery by remember { mutableStateOf("") }

    var cycleHistory by remember { mutableStateOf(MealsCycleStore.loadHistory(context)) }
    var notifyConfig by remember { mutableStateOf(MealsSmartAnalyzer.loadNotificationConfig(context)) }

    val forecast = remember(meals.transactions, meals.clientBalanceRub) {
        computeMealsBudgetForecast(meals.transactions, meals.clientBalanceRub)
    }
    val cafeteriaStats = remember(meals.transactions) {
        SubjectCustomizationStore.computeTopCafeteriaStats(meals.transactions)
    }
    val filteredTransactions = remember(meals.transactions, historyFilter, historyQuery) {
        val q = historyQuery.trim()
        meals.transactions.filter { tx ->
            val matchesFilter = when (historyFilter) {
                MealsHistoryFilter.ALL -> true
                MealsHistoryFilter.DEBITS -> tx.isDebit
                MealsHistoryFilter.TOPUPS -> !tx.isDebit
            }
            matchesFilter && (q.isBlank() || tx.title.contains(q, ignoreCase = true) || tx.timestamp.contains(q, ignoreCase = true))
        }
    }

    val menuList = meals.menuItems.orEmpty()
    val todayMenu = remember(menuList, todayStr) {
        menuList.filter { it.date.isBlank() || it.date.take(10) == todayStr }.ifEmpty { menuList }
    }

    LaunchedEffect(selectedDateIso) {
        viewModel.refreshMealsMenu(selectedDateIso)
    }

    // Автоматически наполняем MealsCycleStore из истории прошлых заказов питания МЭШ,
    // чтобы 3-недельный прогноз работал сразу без ожидания накопления кэша
    LaunchedEffect(meals.transactions) {
        val txs = meals.transactions
        if (txs.isNotEmpty()) {
            val isoRegex = Regex("""(\d{4})-(\d{2})-(\d{2})""")
            val ruDateRegex = Regex("""(\d{2})\.(\d{2})\.(\d{4})""")
            val timeRegex = Regex("""\b(\d{1,2}):(\d{2})\b""")
            val groupedByDate = linkedMapOf<String, Pair<MutableList<String>, MutableList<String>>>()

            txs.forEach { tx ->
                if (!tx.isDebit && !tx.isPreferential) return@forEach
                val rawTitle = tx.title.trim()
                if (rawTitle.isBlank() || rawTitle.contains("пополнен", ignoreCase = true)) return@forEach

                val ts = tx.timestamp.trim()
                val dateIso = isoRegex.find(ts)?.value ?: ruDateRegex.find(ts)?.let { m ->
                    "${m.groupValues[3]}-${m.groupValues[2]}-${m.groupValues[1]}"
                } ?: return@forEach

                val timeMatch = timeRegex.find(ts)
                val minutesOfDay = timeMatch?.let { m ->
                    val h = m.groupValues[1].toIntOrNull() ?: return@let null
                    val min = m.groupValues[2].toIntOrNull() ?: return@let null
                    h * 60 + min
                }
                val lowerTitle = rawTitle.lowercase(Locale.ROOT)
                val isBreakfast = when {
                    lowerTitle.contains("завтрак") -> true
                    lowerTitle.contains("обед") || lowerTitle.contains("полдник") -> false
                    minutesOfDay != null -> minutesOfDay < (11 * 60 + 30)
                    else -> false
                }

                val dishes = rawTitle
                    .replace(Regex("^(?:завтрак|обед|полдник|горячее питание|комплекс)\\s*[:\\-–—]?\\s*", RegexOption.IGNORE_CASE), "")
                    .split(Regex("[,;+\\n•]+"))
                    .map { it.trim() }
                    .filter { it.length >= 2 }
                    .ifEmpty { listOf(rawTitle) }

                val bucket = groupedByDate.getOrPut(dateIso) { mutableListOf<String>() to mutableListOf<String>() }
                if (isBreakfast) {
                    dishes.forEach { d -> if (d !in bucket.first) bucket.first += d }
                } else {
                    dishes.forEach { d -> if (d !in bucket.second) bucket.second += d }
                }
            }

            if (groupedByDate.isNotEmpty()) {
                val existing = MealsCycleStore.loadHistory(context)
                var seeded = false
                groupedByDate.forEach { (dateIso, pair) ->
                    val (bList, lList) = pair
                    if (bList.isEmpty() && lList.isEmpty()) return@forEach
                    val cur = existing[dateIso]
                    if (cur == null || cur.isEmpty) {
                        MealsCycleStore.saveDayMenu(context, dateIso, CachedDayMenu(breakfast = bList, lunch = lList))
                        seeded = true
                    } else if ((cur.breakfast.isEmpty() && bList.isNotEmpty()) || (cur.lunch.isEmpty() && lList.isNotEmpty())) {
                        val merged = CachedDayMenu(
                            breakfast = cur.breakfast.ifEmpty { bList },
                            lunch = cur.lunch.ifEmpty { lList },
                        )
                        MealsCycleStore.saveDayMenu(context, dateIso, merged)
                        seeded = true
                    }
                }
                if (seeded) {
                    cycleHistory = MealsCycleStore.loadHistory(context)
                }
            }
        }
    }

    // Сохраняем живые данные МЭШ в локальный кэш циклов
    LaunchedEffect(menuList) {
        if (menuList.isNotEmpty()) {
            val datesInMenu = menuList.map { it.date.take(10).ifBlank { todayStr } }.distinct()
            var updated = false
            datesInMenu.forEach { dIso ->
                val extracted = MealsSmartAnalyzer.extractBreakfastAndLunch(menuList, dIso)
                if (!extracted.isEmpty) {
                    MealsCycleStore.saveDayMenu(context, dIso, extracted)
                    updated = true
                }
            }
            if (updated) {
                cycleHistory = MealsCycleStore.loadHistory(context)
            }
        }
    }

    val autoCyclePreview = remember(cycleHistory) {
        MealsSmartAnalyzer.detectMealCycleLengthFromHistory(
            history = cycleHistory,
            candidateRange = 7..28,
            fallbackDays = MealsCycleStore.DEFAULT_CYCLE_DAYS,
        )
    }

    val cycleDetection = remember(
        autoCyclePreview,
        cycleHistory.size,
        advSettings.mealCycleAutoDetect,
        advSettings.mealCycleManualDays,
    ) {
        if (!advSettings.mealCycleAutoDetect) {
            MealCycleDetectionResult(
                cycleDays = advSettings.mealCycleManualDays.coerceIn(7, 28),
                confidencePercent = 100,
                matchedPairs = 0,
                sampleDays = cycleHistory.size,
                isManualOverride = true,
            )
        } else {
            autoCyclePreview
        }
    }
    val detectedCycleDays = cycleDetection.cycleDays

    val liveSelectedMenu = remember(menuList, selectedDateIso, todayStr) {
        val exact = menuList.filter { it.date.take(10) == selectedDateIso }
        if (exact.isNotEmpty()) {
            MealsSmartAnalyzer.extractBreakfastAndLunch(exact, selectedDateIso)
        } else if (selectedDateIso == todayStr) {
            MealsSmartAnalyzer.extractBreakfastAndLunch(menuList, todayStr)
        } else {
            CachedDayMenu()
        }
    }

    val cachedSelectedMenu = remember(cycleHistory, selectedDateIso) {
        cycleHistory[selectedDateIso]
    }

    val predictedSelectedMenu = remember(cycleHistory, selectedDateIso, detectedCycleDays, liveSelectedMenu, cachedSelectedMenu) {
        val hasLive = !liveSelectedMenu.isEmpty
        val hasCached = cachedSelectedMenu != null && !cachedSelectedMenu.isEmpty
        if (!hasLive && !hasCached) {
            MealsCycleStore.predictMenuForDate(cycleHistory, selectedDateIso, detectedCycleDays)
        } else {
            null
        }
    }

    val effectiveBreakfast = remember(liveSelectedMenu, cachedSelectedMenu, predictedSelectedMenu) {
        when {
            liveSelectedMenu.breakfast.isNotEmpty() -> liveSelectedMenu.breakfast
            !cachedSelectedMenu?.breakfast.isNullOrEmpty() -> cachedSelectedMenu!!.breakfast
            !predictedSelectedMenu?.breakfast.isNullOrEmpty() -> predictedSelectedMenu!!.breakfast
            else -> emptyList()
        }
    }

    val effectiveLunch = remember(liveSelectedMenu, cachedSelectedMenu, predictedSelectedMenu) {
        when {
            liveSelectedMenu.lunch.isNotEmpty() -> liveSelectedMenu.lunch
            !cachedSelectedMenu?.lunch.isNullOrEmpty() -> cachedSelectedMenu!!.lunch
            !predictedSelectedMenu?.lunch.isNullOrEmpty() -> predictedSelectedMenu!!.lunch
            else -> emptyList()
        }
    }

    val isShowingPrediction = predictedSelectedMenu != null && !predictedSelectedMenu.isEmpty

    val copyCardId = {
        if (meals.cardId.isNotBlank()) {
            clipboardManager.setText(AnnotatedString(meals.cardId))
            Toast.makeText(context, "Лицевой счёт скопирован", Toast.LENGTH_SHORT).show()
        }
    }

    val updateAndScheduleNotify: (MealsNotificationConfig) -> Unit = { updated ->
        notifyConfig = updated
        MealsSmartAnalyzer.schedule(context, updated)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 104.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    ) {
        // Заголовок экрана «Завтрак и обед» и переключатель дат
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .cardBackdropBlur(ExpressiveHeroShape),
                shape = ExpressiveHeroShape,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Завтрак и обед",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = formatDateLabelRu(selectedDate, today),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val cyclePillText = when {
                            cycleDetection.isManualOverride -> "Цикл ${cycleDetection.cycleDays} дн. (вручную)"
                            cycleDetection.confidencePercent > 0 -> "Авто-цикл: ${cycleDetection.cycleDays} дн. (${cycleDetection.confidencePercent}%)"
                            else -> "Цикл ${cycleDetection.cycleDays} дн. (мало данных)"
                        }
                        Surface(
                            onClick = { showCycleDialog = true },
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (cycleDetection.isManualOverride) Icons.Rounded.Tune else Icons.Rounded.Autorenew,
                                    contentDescription = "Настроить цикл питания",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = cyclePillText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Навигация по датам: ← / Сегодня / → / Календарь
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = { selectedDate = selectedDate.minusDays(1) }
                        ) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Предыдущий день")
                        }

                        FilledTonalButton(
                            onClick = { selectedDate = today },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            colors = if (selectedDate == today) {
                                ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                ButtonDefaults.filledTonalButtonColors()
                            }
                        ) {
                            Text(
                                text = "Сегодня",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { selectedDate = selectedDate.plusDays(1) }
                        ) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "Следующий день")
                        }

                        FilledTonalIconButton(
                            onClick = { showDatePicker = true }
                        ) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = "Выбрать дату")
                        }
                    }

                    // Переключатель «Паттерны / Полный список»
                    ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                        items = listOf(true, false),
                        selectedItem = useSmartPatterns,
                        onItemSelected = { useSmartPatterns = it },
                        label = { if (it) "Паттерны" else "Полный список" },
                        scrollable = false
                    )

                    if (isShowingPrediction && predictedSelectedMenu != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Insights,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Прогноз по ${predictedSelectedMenu.cycleDays}-дневному циклу (база: ${predictedSelectedMenu.sourceDateIso})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Карточка «Завтрак»
        item {
            SmartMealCourseCard(
                title = "Завтрак",
                timeHint = formatHm(notifyConfig.breakfastHour, notifyConfig.breakfastMinute),
                icon = Icons.Rounded.FreeBreakfast,
                dishes = effectiveBreakfast,
                useSmartPatterns = useSmartPatterns,
                isPredicted = isShowingPrediction,
                emptyText = "Меню завтрака на выбранную дату пока не опубликовано"
            )
        }

        // Карточка «Обед»
        item {
            SmartMealCourseCard(
                title = "Обед",
                timeHint = formatHm(notifyConfig.lunchHour, notifyConfig.lunchMinute),
                icon = Icons.Rounded.LunchDining,
                dishes = effectiveLunch,
                useSmartPatterns = useSmartPatterns,
                isPredicted = isShowingPrediction,
                emptyText = "Меню обеда на выбранную дату пока не опубликовано"
            )
        }

        // Кнопка «Скопировать промпт анализа меню для внешнего ИИ»
        item {
            fun buildMealsAnalysisPrompt(): String {
                val groupedBreakfast = MealsSmartAnalyzer.groupMealDishes(effectiveBreakfast)
                val groupedLunch = MealsSmartAnalyzer.groupMealDishes(effectiveLunch)
                val historyPreview = cycleHistory.entries
                    .sortedByDescending { it.key }
                    .take(7)
                    .joinToString("\n") { (date, menu) ->
                        val b = MealsSmartAnalyzer.groupMealDishes(menu.breakfast).mainCourses.joinToString(", ")
                        val l = MealsSmartAnalyzer.groupMealDishes(menu.lunch).mainCourses.joinToString(", ")
                        "$date: Завтрак [$b] | Обед [$l]"
                    }
                val cycleInfoStr = when {
                    cycleDetection.isManualOverride -> "задан вручную: $detectedCycleDays дней"
                    cycleDetection.confidencePercent > 0 -> "автоопределён: $detectedCycleDays дней (уверенность ${cycleDetection.confidencePercent}%, совпадений: ${cycleDetection.matchedPairs})"
                    else -> "по умолчанию: $detectedCycleDays дней (мало данных)"
                }
                return buildString {
                    appendLine("Ты нутрициолог и помощник школьника. Пиши кратко, структурированно и на русском языке.")
                    appendLine("Дата: $selectedDateIso (цикл повторения — $cycleInfoStr, дней в истории: ${cycleHistory.size}).")
                    appendLine("Завтрак: ${groupedBreakfast.mainCourses.joinToString(", ").ifBlank { "нет данных" }}.")
                    if (groupedBreakfast.baseItems.isNotEmpty()) {
                        appendLine("База завтрака: ${groupedBreakfast.baseItems.joinToString(", ")}.")
                    }
                    appendLine("Обед: ${groupedLunch.mainCourses.joinToString(", ").ifBlank { "нет данных" }}.")
                    if (groupedLunch.baseItems.isNotEmpty()) {
                        appendLine("База обеда: ${groupedLunch.baseItems.joinToString(", ")}.")
                    }
                    if (historyPreview.isNotBlank()) {
                        appendLine("\nПоследние сохранённые дни:")
                        appendLine(historyPreview)
                    }
                    appendLine("\nСделай короткий дружелюбный разбор (4–6 пунктов): баланс БЖУ/энергии на день, какие блюда главные, подтверждается ли $detectedCycleDays-дневный цикл и что стоит докупить/учесть школьнику.")
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .cardBackdropBlur(ExpressiveCardShape),
                shape = ExpressiveCardShape,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val prompt = buildMealsAnalysisPrompt()
                            clipboardManager.setText(AnnotatedString(prompt))
                            Toast.makeText(
                                context,
                                "Промпт анализа меню скопирован — вставьте во внешний ИИ",
                                Toast.LENGTH_LONG
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = PillShape
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Скопировать промпт анализа меню для внешнего ИИ",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            val prompt = buildMealsAnalysisPrompt()
                            viewModel.openExternalAiWithPrompt(context = context, prompt = prompt)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = PillShape
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Открыть ${advSettings.preferredExternalAi.label} с промптом",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Карточка «Уведомления перед завтраком (10:00) и обедом (13:00)»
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
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "Уведомления перед завтраком (${formatHm(notifyConfig.breakfastHour, notifyConfig.breakfastMinute)}) и обедом (${formatHm(notifyConfig.lunchHour, notifyConfig.lunchMinute)})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Точный AlarmManager (~0% батареи)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = notifyConfig.enabled,
                            onCheckedChange = { enabled ->
                                updateAndScheduleNotify(notifyConfig.copy(enabled = enabled))
                                Toast.makeText(
                                    context,
                                    if (enabled) "Уведомления о завтраке и обеде включены" else "Уведомления отключены",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        updateAndScheduleNotify(
                                            notifyConfig.copy(breakfastHour = h, breakfastMinute = m)
                                        )
                                    },
                                    notifyConfig.breakfastHour,
                                    notifyConfig.breakfastMinute,
                                    true
                                ).show()
                            },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Завтрак ${formatHm(notifyConfig.breakfastHour, notifyConfig.breakfastMinute)}",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        updateAndScheduleNotify(
                                            notifyConfig.copy(lunchHour = h, lunchMinute = m)
                                        )
                                    },
                                    notifyConfig.lunchHour,
                                    notifyConfig.lunchMinute,
                                    true
                                ).show()
                            },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Обед ${formatHm(notifyConfig.lunchHour, notifyConfig.lunchMinute)}",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Сгруппированные паттерны в пуше",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        )
                        Switch(
                            checked = notifyConfig.useSmartPatterns,
                            onCheckedChange = { checked ->
                                updateAndScheduleNotify(notifyConfig.copy(useSmartPatterns = checked))
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Только по учебным дням (Пн–Пт)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        )
                        Switch(
                            checked = notifyConfig.weekdaysOnly,
                            onCheckedChange = { checked ->
                                updateAndScheduleNotify(notifyConfig.copy(weekdaysOnly = checked))
                            }
                        )
                    }
                }
            }
        }

        // Hero Moskvionok Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .cardBackdropBlur(ExpressiveHeroShape),
                shape = ExpressiveHeroShape,
                colors = CardDefaults.cardColors(
                    containerColor = MoskvionokBlueContainer
                )
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Карта «Москвёнок»",
                                style = MaterialTheme.typography.labelLarge,
                                color = MoskvionokBlue
                            )
                            Text(
                                text = "${String.format("%.2f", meals.clientBalanceRub)} ₽",
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF01579B)
                            )
                        }

                        Icon(
                            imageVector = Icons.Rounded.CreditCard,
                            contentDescription = null,
                            tint = MoskvionokBlue,
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = meals.cardId.isNotBlank()) { copyCardId() }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "Лицевой счет: ${meals.cardId}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF0277BD)
                            )
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Копировать лицевой счёт",
                                tint = Color(0xFF0277BD),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Лимит: ${if (meals.dailyLimitRub != null && meals.dailyLimitRub!! > 0) "${meals.dailyLimitRub!!.toInt()} ₽/день" else "Не установлен"}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0277BD)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            uriHandler.openUri("https://moskvenok.mos.ru/payment/")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = PillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MoskvionokBlue
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Пополнить через MosPay (СБП)")
                    }
                }
            }
        }

        // Прогноз бюджета питания
        item {
            val daysLeft = forecast.daysLeft
            val needTopUp = daysLeft != null && daysLeft < 3.0
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .cardBackdropBlur(ExpressiveCardShape),
                shape = ExpressiveCardShape,
                colors = CardDefaults.cardColors(
                    containerColor = if (needTopUp) ScoreOrangeContainer else MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Insights,
                            contentDescription = null,
                            tint = if (needTopUp) ScoreOrange else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "На сколько дней хватит баланса",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (needTopUp) ScoreOrange else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (daysLeft != null) {
                                    "≈ ${pluralDays(daysLeft.toInt())} • траты в среднем ${String.format(Locale.getDefault(), "%.0f", forecast.avgDailySpendRub)} ₽/день (по ${forecast.spendDaysCount} дн.)"
                                } else {
                                    "Недостаточно данных о списаниях для прогноза"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (needTopUp) {
                        Surface(shape = PillShape, color = ScoreOrange) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                Text(
                                    text = "Пора пополнить баланс",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        // Статистика буфета (общие траты + Топ-3 частых позиций)
        if (cafeteriaStats.first > 0.0 || cafeteriaStats.second.isNotEmpty()) {
            item {
                val (totalSpentRub, topDishes) = cafeteriaStats
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cardBackdropBlur(ExpressiveCardShape),
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "Статистика буфета",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "По загруженным покупкам",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = String.format(Locale.getDefault(), "%.0f ₽", totalSpentRub),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        if (topDishes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Топ-3 частых покупок",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                topDishes.forEachIndexed { idx, (dishName, count) ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                                    color = when (idx) {
                                                        0 -> MaterialTheme.colorScheme.primary
                                                        1 -> MaterialTheme.colorScheme.secondary
                                                        else -> MaterialTheme.colorScheme.tertiary
                                                    },
                                                    modifier = Modifier.size(22.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Text(
                                                            text = "${idx + 1}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = when (idx) {
                                                                0 -> MaterialTheme.colorScheme.onPrimary
                                                                1 -> MaterialTheme.colorScheme.onSecondary
                                                                else -> MaterialTheme.colorScheme.onTertiary
                                                            }
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = dishName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = PillShape,
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    text = "×$count",
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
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

        // Canteen Status Section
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Restaurant,
                            contentDescription = null,
                            tint = if (meals.hotMealSubscribed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Горячее школьное питание",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (meals.hotMealSubscribed) "Завтрак и обед подключены" else "Комплексное питание не подключено",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (meals.hotMealSubscribed) ScoreGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Surface(
                        shape = PillShape,
                        color = if (meals.hotMealSubscribed) ScoreGreenContainer else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = if (meals.hotMealSubscribed) "Активно" else "Не активно",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (meals.hotMealSubscribed) ScoreGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Заказанные обеды (предзаказы)
        val preorders = meals.preorders.orEmpty()
        if (preorders.isNotEmpty()) {
            item {
                Text(
                    text = "Заказанные обеды",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(preorders, key = { "${it.id}_${it.date}_${it.title}" }) { preorder ->
                val dateFmt = if (preorder.date.length >= 10) {
                    "${preorder.date.substring(8, 10)}.${preorder.date.substring(5, 7)}"
                } else {
                    preorder.date
                }
                val statusLabel = when (preorder.status) {
                    1 -> "Собран"
                    2 -> "Загружен"
                    3 -> "Выдан"
                    else -> "Заказан"
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cardBackdropBlur(ExpressiveCardShape),
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (dateFmt.isNotBlank()) "$dateFmt • ${preorder.title}" else preorder.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = if (preorder.priceRub > 0.0) {
                                        "$statusLabel • ${preorder.priceRub.toInt()} ₽"
                                    } else {
                                        statusLabel
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        if (preorder.dishes.isNotEmpty()) {
                            Text(
                                text = preorder.dishes.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Кнопка полного каталога столовой и буфета
        item {
            FilledTonalButton(
                onClick = { showTodayMenuSheet = true },
                modifier = Modifier.fillMaxWidth(),
                shape = PillShape,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestaurantMenu,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (todayMenu.isNotEmpty()) {
                        "Всё меню столовой и буфета (${todayMenu.size})"
                    } else {
                        "Всё меню столовой и буфета"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Transactions History
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "История питания и покупок",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (meals.transactions.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = {
                            val statement = buildString {
                                appendLine("Выписка по карте «Москвёнок» (${meals.cardId})")
                                appendLine("Баланс: ${String.format(Locale.getDefault(), "%.2f", meals.clientBalanceRub)} ₽")
                                filteredTransactions.forEach { tx ->
                                    val sum = when {
                                        tx.isPreferential || tx.amountRub <= 0.0 -> "0 ₽"
                                        tx.isDebit -> String.format(Locale.getDefault(), "-%.2f ₽", tx.amountRub)
                                        else -> String.format(Locale.getDefault(), "+%.2f ₽", tx.amountRub)
                                    }
                                    appendLine("${tx.timestamp} • ${tx.title} • $sum")
                                }
                            }.trimEnd()
                            clipboardManager.setText(AnnotatedString(statement))
                            Toast.makeText(context, "Выписка скопирована", Toast.LENGTH_SHORT).show()
                        },
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Копировать выписку",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (meals.transactions.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = historyQuery,
                        onValueChange = { historyQuery = it },
                        placeholder = { Text("Поиск по операциям") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MealsHistoryFilter.entries) { f ->
                            FilterChip(
                                selected = historyFilter == f,
                                onClick = { historyFilter = f },
                                label = { Text(f.title) },
                                shape = PillShape
                            )
                        }
                    }
                }
            }
        }

        if (meals.transactions.isEmpty()) {
            item {
                ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                    title = "Здесь ничего нет",
                    subtitle = "История покупок и операций пуста",
                    icon = Icons.Rounded.Restaurant
                )
            }
        } else if (filteredTransactions.isEmpty()) {
            item {
                ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                    title = "Ничего не найдено",
                    subtitle = "Попробуйте изменить фильтр или запрос",
                    icon = Icons.Rounded.Search
                )
            }
        } else {
            items(filteredTransactions) { tx ->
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tx.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = tx.timestamp,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Text(
                            text = when {
                                tx.isPreferential || tx.amountRub <= 0.0 -> "Питание"
                                tx.isDebit -> String.format(Locale.getDefault(), "-%.2f ₽", tx.amountRub)
                                else -> String.format(Locale.getDefault(), "+%.2f ₽", tx.amountRub)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (tx.isPreferential || tx.amountRub <= 0.0 || !tx.isDebit) ScoreGreen else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }

    if (showCycleDialog) {
        MealCycleConfigDialog(
            autoDetect = advSettings.mealCycleAutoDetect,
            manualDays = advSettings.mealCycleManualDays.coerceIn(7, 28),
            autoPreview = autoCyclePreview,
            onDismiss = { showCycleDialog = false },
            onSave = { autoEnabled, manual ->
                VibeAdvancedSettingsStore.update(context) { cur ->
                    cur.copy(
                        mealCycleAutoDetect = autoEnabled,
                        mealCycleManualDays = manual.coerceIn(7, 28),
                    )
                }
                showCycleDialog = false
            }
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            selectedDate = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Выбрать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Отмена")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTodayMenuSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTodayMenuSheet = false },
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.RestaurantMenu,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Завтрак, обед и буфет",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Полный список блюд столовой",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (todayMenu.isEmpty()) {
                    ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                        title = "Меню не найдено",
                        subtitle = "На сегодня столовая ещё не опубликовала меню",
                        icon = Icons.Rounded.Restaurant
                    )
                } else {
                    var menuFilter by remember { mutableStateOf("ALL") }
                    var menuQuery by remember { mutableStateOf("") }
                    val hasBuffet = remember(todayMenu) {
                        todayMenu.any { it.category.equals("Буфет", ignoreCase = true) }
                    }
                    val hasCanteen = remember(todayMenu) {
                        todayMenu.any { !it.category.equals("Буфет", ignoreCase = true) }
                    }

                    if (hasBuffet && hasCanteen) {
                        ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                            items = listOf("ALL", "CANTEEN", "BUFFET"),
                            selectedItem = menuFilter,
                            onItemSelected = { menuFilter = it },
                            label = {
                                when (it) {
                                    "CANTEEN" -> "Столовая"
                                    "BUFFET" -> "Буфет"
                                    else -> "Всё"
                                }
                            },
                            scrollable = false
                        )
                    }

                    val totalDishes = remember(todayMenu) { todayMenu.sumOf { it.dishes.size } }
                    if (totalDishes > 15) {
                        OutlinedTextField(
                            value = menuQuery,
                            onValueChange = { menuQuery = it },
                            placeholder = { Text("Поиск по блюдам и напиткам") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    val q = menuQuery.trim()
                    val filteredMenu = remember(todayMenu, menuFilter, q) {
                        todayMenu.mapNotNull { item ->
                            val isBuffet = item.category.equals("Буфет", ignoreCase = true)
                            val matchesFilter = when (menuFilter) {
                                "CANTEEN" -> !isBuffet
                                "BUFFET" -> isBuffet
                                else -> true
                            }
                            if (!matchesFilter) return@mapNotNull null
                            if (q.isBlank()) {
                                item
                            } else {
                                val titleMatch = item.title.contains(q, ignoreCase = true) ||
                                    item.category.contains(q, ignoreCase = true)
                                val matchedDishes = item.dishes.filter { it.contains(q, ignoreCase = true) }
                                when {
                                    matchedDishes.isNotEmpty() -> item.copy(dishes = matchedDishes)
                                    titleMatch -> item
                                    else -> null
                                }
                            }
                        }
                    }

                    if (filteredMenu.isEmpty()) {
                        ru.mesh.expressive.ui.components.ExpressiveEmptyState(
                            title = "Ничего не найдено",
                            subtitle = "Попробуйте изменить фильтр или запрос",
                            icon = Icons.Rounded.Search
                        )
                    } else {
                        filteredMenu.forEach { menu ->
                            val isLargeList = menu.dishes.size > 8 && q.isBlank()
                            var expanded by remember(menu.category, menu.title, q) {
                                mutableStateOf(!isLargeList)
                            }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .cardBackdropBlur(ExpressiveCardShape)
                                    .then(
                                        if (menu.dishes.size > 8) {
                                            Modifier.clickable { expanded = !expanded }
                                        } else {
                                            Modifier
                                        }
                                    ),
                                shape = ExpressiveCardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = if (menu.dishes.size > 8) "${menu.category} · ${menu.dishes.size}" else menu.category,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            menu.priceRub?.let { price ->
                                                Text(
                                                    text = String.format(Locale.getDefault(), "%.0f ₽", price),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (menu.dishes.size > 8) {
                                                Icon(
                                                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                    contentDescription = if (expanded) "Свернуть" else "Развернуть",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    if (menu.title.isNotBlank() && !menu.title.equals(menu.category, ignoreCase = true)) {
                                        Text(
                                            text = menu.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (expanded && menu.dishes.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            menu.dishes.forEach { dish ->
                                                Text(
                                                    text = "• $dish",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    } else if (!expanded && menu.dishes.isNotEmpty()) {
                                        Text(
                                            text = "Нажмите, чтобы показать ${menu.dishes.size} поз.",
                                            style = MaterialTheme.typography.bodySmall,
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
    }
}

@Composable
private fun SmartMealCourseCard(
    title: String,
    timeHint: String,
    icon: ImageVector,
    dishes: List<String>,
    useSmartPatterns: Boolean,
    isPredicted: Boolean,
    emptyText: String,
) {
    val grouped = remember(dishes) { MealsSmartAnalyzer.groupMealDishes(dishes) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isPredicted && dishes.isNotEmpty()) "Прогноз цикла • $timeHint" else "Ориентир • $timeHint",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (dishes.isNotEmpty()) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = if (useSmartPatterns) {
                                "${grouped.mainCourses.size} осн."
                            } else {
                                "${dishes.size} поз."
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            if (dishes.isEmpty()) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (useSmartPatterns) {
                if (grouped.mainCourses.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        grouped.mainCourses.forEach { course ->
                            Text(
                                text = "• $course",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                if (grouped.baseItems.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Text(
                        text = "База: ${grouped.baseItems.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    dishes.forEach { dish ->
                        Text(
                            text = "• $dish",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MealCycleConfigDialog(
    autoDetect: Boolean,
    manualDays: Int,
    autoPreview: MealCycleDetectionResult,
    onDismiss: () -> Unit,
    onSave: (autoEnabled: Boolean, manualDays: Int) -> Unit,
) {
    var autoEnabled by remember(autoDetect) { mutableStateOf(autoDetect) }
    var days by remember(manualDays) { mutableStateOf(manualDays.coerceIn(7, 28)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ExpressiveCardShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        icon = {
            Icon(
                imageVector = Icons.Rounded.Autorenew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Цикл школьного меню",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (autoPreview.confidencePercent > 0) {
                                "Найдено по истории: ${autoPreview.cycleDays} дн. (совпадение ${autoPreview.confidencePercent}%)"
                            } else {
                                "Пока мало истории для автоопределения (фоллбек: ${autoPreview.cycleDays} дн.)"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Дней в истории: ${autoPreview.sampleDays} • подтверждённых пар: ${autoPreview.matchedPairs}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp)
                    ) {
                        Text(
                            text = "Автоопределение цикла",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Сравнение повторяемости блюд (7–28 дн.)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoEnabled,
                        onCheckedChange = { autoEnabled = it }
                    )
                }

                AnimatedVisibility(visible = !autoEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Длина цикла вручную (7–28 дн.)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(10, 14, 20, 21, 28).forEach { preset ->
                                FilterChip(
                                    selected = days == preset,
                                    onClick = { days = preset },
                                    label = { Text("$preset дн.", maxLines = 1, softWrap = false) },
                                    shape = PillShape
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            FilledTonalIconButton(
                                onClick = { days = (days - 1).coerceIn(7, 28) },
                                enabled = days > 7
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Уменьшить цикл")
                            }
                            Text(
                                text = "$days дн.",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            FilledTonalIconButton(
                                onClick = { days = (days + 1).coerceIn(7, 28) },
                                enabled = days < 28
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Увеличить цикл")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(autoEnabled, days) },
                shape = PillShape
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = PillShape
            ) {
                Text("Отмена")
            }
        }
    )
}
