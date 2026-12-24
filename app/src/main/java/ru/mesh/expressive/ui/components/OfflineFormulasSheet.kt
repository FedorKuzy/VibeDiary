package ru.mesh.expressive.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.PillShape

data class FormulaEntry(
    val category: String,
    val title: String,
    val expression: String,
    val note: String
)

object OfflineFormulasCatalog {
    val categories: List<String> = listOf(
        "Все",
        "Алгебра",
        "Геометрия",
        "Физика",
        "Химия",
        "Русский",
        "Информатика"
    )

    val entries: List<FormulaEntry> = listOf(
        // Алгебра
        FormulaEntry("Алгебра", "Квадратное уравнение", "D = b² − 4ac;  x₁,₂ = (−b ± √D) / (2a)", "При D > 0 — два корня, D = 0 — один корень."),
        FormulaEntry("Алгебра", "Теорема Виета", "x₁ + x₂ = −b/a;  x₁ · x₂ = c/a", "Для приведённого (a = 1): x₁ + x₂ = −b, x₁x₂ = c."),
        FormulaEntry("Алгебра", "Формулы сокращённого умножения", "(a ± b)² = a² ± 2ab + b²\na² − b² = (a − b)(a + b)", "Кубы: a³ ± b³ = (a ± b)(a² ∓ ab + b²)."),
        FormulaEntry("Алгебра", "Арифметическая прогрессия", "aₙ = a₁ + d(n − 1)\nSₙ = (a₁ + aₙ) · n / 2", "d — разность прогрессии."),
        FormulaEntry("Алгебра", "Геометрическая прогрессия", "bₙ = b₁ · qⁿ⁻¹\nSₙ = b₁(qⁿ − 1) / (q − 1)", "Для |q| < 1: S = b₁ / (1 − q)."),
        FormulaEntry("Алгебра", "Логарифмы", "logₐ(xy) = logₐx + logₐy\nlogₐ(x/y) = logₐx − logₐy\nlogₐ(xᵏ) = k·logₐx", "ОДЗ: a > 0, a ≠ 1, x > 0."),
        FormulaEntry("Алгебра", "Тригонометрия", "sin²α + cos²α = 1\nsin(2α) = 2sinα·cosα\ncos(2α) = cos²α − sin²α", "tgα = sinα / cosα."),
        // Геометрия
        FormulaEntry("Геометрия", "Теорема Пифагора", "c² = a² + b²", "В прямоугольном треугольнике квадрат гипотенузы равен сумме квадратов катетов."),
        FormulaEntry("Геометрия", "Площадь треугольника", "S = ½ah = ½ab·sinγ = √(p(p−a)(p−b)(p−c))", "p = (a + b + c) / 2 — полупериметр (формула Герона)."),
        FormulaEntry("Геометрия", "Теорема косинусов и синусов", "c² = a² + b² − 2ab·cosγ\na/sinα = b/sinβ = c/sinγ = 2R", "R — радиус описанной окружности."),
        FormulaEntry("Геометрия", "Окружность и круг", "C = 2πR;  S = πR²", "π ≈ 3.14159."),
        FormulaEntry("Геометрия", "Площадь трапеции", "S = (a + b) / 2 · h", "Полусумма оснований на высоту."),
        // Физика
        FormulaEntry("Физика", "Кинематика (равноускоренное)", "v = v₀ + at\nS = v₀t + at²/2 = (v² − v₀²) / (2a)", "При свободном падении a = g ≈ 9.8 м/с²."),
        FormulaEntry("Физика", "Второй закон Ньютона", "F = ma;  F_тяж = mg;  F_тр = μN", "Импульс: p = mv, закон сохранения: Σp = const."),
        FormulaEntry("Физика", "Работа, энергия, мощность", "A = F·S·cosα;  N = A / t\nE_к = mv²/2;  E_п = mgh", "КПД: η = (A_полезн / A_затр) · 100%."),
        FormulaEntry("Физика", "Закон Ома и мощность тока", "I = U / R;  P = U·I = I²R = U²/R\nQ = I²Rt", "Последовательно: R = R₁+R₂. Параллельно: 1/R = 1/R₁+1/R₂."),
        FormulaEntry("Физика", "Термодинамика и МКТ", "Q = cmΔT;  Q = λm;  Q = Lm\npV = νRT", "R = 8.31 Дж/(моль·К)."),
        // Химия
        FormulaEntry("Химия", "Количество вещества (моль)", "n = m / M = V / Vₘ = N / Nₐ", "Vₘ = 22.4 л/моль (н.у.), Nₐ = 6.02·10²³ моль⁻¹."),
        FormulaEntry("Химия", "Массовая доля раствора", "ω = m(вещ-ва) / m(раствора) · 100%", "m(раствора) = m(вещ-ва) + m(воды)."),
        FormulaEntry("Химия", "Ряд активности металлов", "Li K Ba Ca Na Mg Al Zn Fe Ni Sn Pb (H) Cu Hg Ag Pt Au", "Металлы до (H) вытесняют водород из кислот."),
        // Русский
        FormulaEntry("Русский", "Н и НН в причастиях", "НН: есть приставка (кроме не-), зависимое слово, -ова-/-ева-, сов. вид", "В кратких причастиях всегда одна Н (сделана, решена)."),
        FormulaEntry("Русский", "Чередующиеся корни", "гар/гор, зар/зор, клан/клон, твар/твор, лаг/лож, раст/ращ/рос, кас/кос", "бер/бир, дер/дир, мер/мир, пер/пир, тер/тир, блест/блист, жег/жиг — «и» перед -а-."),
        FormulaEntry("Русский", "НЕ с частями речи", "Слитно: без НЕ не употр., можно заменить синонимом\nРаздельно: противопоставление с «а», далеко не, вовсе не", "С глаголами и деепричастиями почти всегда раздельно."),
        // Информатика
        FormulaEntry("Информатика", "Объём информации", "N = 2ⁱ;  I = K · i", "1 байт = 8 бит, 1 Кбайт = 1024 байт, 1 Мбайт = 1024 Кбайт."),
        FormulaEntry("Информатика", "Законы де Моргана", "¬(A ∧ B) = ¬A ∨ ¬B\n¬(A ∨ B) = ¬A ∧ ¬B", "Импликация: A → B ≡ ¬A ∨ B.")
    )

    fun search(query: String, category: String? = null): List<FormulaEntry> {
        val cleanQuery = query.trim().lowercase()
        val activeCat = category?.takeIf { it.isNotBlank() && it != "Все" }
        return entries.filter { entry ->
            val catOk = activeCat == null || entry.category.equals(activeCat, ignoreCase = true)
            val queryOk = cleanQuery.isEmpty() ||
                entry.title.lowercase().contains(cleanQuery) ||
                entry.expression.lowercase().contains(cleanQuery) ||
                entry.note.lowercase().contains(cleanQuery) ||
                entry.category.lowercase().contains(cleanQuery)
            catOk && queryOk
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineFormulasSheet(
    onDismiss: () -> Unit,
    initialCategory: String = "Все"
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember(initialCategory) {
        mutableStateOf(
            if (initialCategory in OfflineFormulasCatalog.categories) initialCategory else "Все"
        )
    }
    val filtered = remember(query, selectedCategory) {
        OfflineFormulasCatalog.search(query, selectedCategory)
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
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Справочник формул и правил",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Работает полностью офлайн",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Поиск формулы, закона или правила...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                        }
                    }
                } else null,
                singleLine = true,
                shape = PillShape,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(OfflineFormulasCatalog.categories) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat, style = MaterialTheme.typography.labelMedium) },
                        shape = PillShape
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { "${it.category}_${it.title}" }) { entry ->
                    Surface(
                        shape = ExpressiveCardShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.category.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(
                                            ClipData.newPlainText(
                                                entry.title,
                                                "${entry.title}: ${entry.expression}"
                                            )
                                        )
                                        Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Скопировать",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = entry.expression,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                            if (entry.note.isNotBlank()) {
                                Text(
                                    text = entry.note,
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
