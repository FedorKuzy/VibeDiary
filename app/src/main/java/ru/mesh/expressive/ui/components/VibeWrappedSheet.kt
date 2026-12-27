package ru.mesh.expressive.ui.components

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.mesh.expressive.data.local.VisualCustomizationStore
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.analytics.MeshDataIntelligenceEngine
import ru.mesh.expressive.feature.marks.CardRarity
import ru.mesh.expressive.feature.marks.CertificateForecastHelper
import ru.mesh.expressive.feature.marks.CollectibleMarkCard
import ru.mesh.expressive.feature.marks.VibeWrappedEngine
import ru.mesh.expressive.feature.marks.VibeWrappedSummary
import ru.mesh.expressive.ui.theme.PillShape
import java.util.Locale

/**
 * Обновлённые «Итоги года / Vibe Wrapped» (10 интерактивных слайдов в стиле MeshExpressive v3.1.0 + Spotify Wrapped):
 * - Чёткие безопасные отступы (ни одна кнопка не съезжает под статус-бар или нижнюю панель)
 * - 3D-гироскоп на карточках + тактильный отклик при переключении слайдов
 * - Глубокая аналитика из реальных данных МЭШ (формы контроля, дни недели, импульс, аттестат и коллекция карточек)
 */
@Composable
fun VibeWrappedDialog(
    subjects: List<SubjectSummary>,
    periodLabel: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val hapticsOn = LocalHapticFeedbackEnabled.current
    val visualCfg by VisualCustomizationStore.state.collectAsState()
    val gyroTilt by rememberGyroscopeTilt(enabled = visualCfg.gyroTiltEnabled)

    val summary = remember(subjects, periodLabel) {
        VibeWrappedEngine.buildSummary(subjects, periodLabel)
    }
    val intel = remember(subjects) {
        MeshDataIntelligenceEngine.buildFullReport(subjects = subjects, academicClassRanks = emptyList())
    }
    val certForecast = remember(subjects) {
        val grades = subjects.mapNotNull { s ->
            val f = s.finalMark?.filter { it.isDigit() }?.toIntOrNull()
            if (f != null && f in 2..5) f
            else when {
                s.averageMark >= 4.60 -> 5
                s.averageMark >= 3.60 -> 4
                s.averageMark >= 2.60 -> 3
                s.averageMark > 0.0 -> 2
                else -> null
            }
        }
        CertificateForecastHelper.compute(grades)
    }

    var slideIndex by remember { mutableIntStateOf(0) }
    val totalSlides = 8

    val gradients = listOf(
        listOf(Color(0xFF0A122A), Color(0xFF1E3A8A), Color(0xFF090D1A)),
        listOf(Color(0xFF0A241E), Color(0xFF0F766E), Color(0xFF071312)),
        listOf(Color(0xFF1F0E33), Color(0xFF6D28D9), Color(0xFF0F081A)),
        listOf(Color(0xFF2B1218), Color(0xFFBE185D), Color(0xFF14080C)),
        listOf(Color(0xFF1C1917), Color(0xFFB45309), Color(0xFF110E0B)),
        listOf(Color(0xFF0C1B2A), Color(0xFF0284C7), Color(0xFF081018)),
        listOf(Color(0xFF23103A), Color(0xFF7E22CE), Color(0xFF10071B)),
        listOf(Color(0xFF0F172A), Color(0xFF334155), Color(0xFF090D16))
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(gradients[slideIndex % gradients.size]))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 1. Полоса прогресса историй (8 слайдов)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    repeat(totalSlides) { idx ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(
                                    if (idx <= slideIndex) Color.White else Color.White.copy(alpha = 0.25f)
                                )
                                .clickable {
                                    ExpressiveHaptics.tabSwitch(view, hapticsOn)
                                    slideIndex = idx
                                }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 2. Аккуратная шапка (ничего не съезжает)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = PillShape,
                        color = Color.White.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = "Итоги • ${summary.periodLabel}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Surface(
                        onClick = {
                            ExpressiveHaptics.tap(view, hapticsOn)
                            onDismiss()
                        },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрыть", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // 3. Контент слайда
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = slideIndex,
                        transitionSpec = {
                            if (targetState > initialState) {
                                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                                    (slideOutHorizontally { -it / 3 } + fadeOut())
                            } else {
                                (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith
                                    (slideOutHorizontally { it / 3 } + fadeOut())
                            }
                        },
                        label = "wrapped_slide_v511"
                    ) { idx ->
                        when (idx) {
                            0 -> WrappedHeroSlide(summary, gyroTilt, visualCfg.gyroTiltEnabled, visualCfg.gyroIntensity)
                            1 -> WrappedMarksBreakdownSlide(summary)
                            2 -> WrappedBestAndGrowthSlide(summary)
                            3 -> WrappedControlFormsSlide(intel.controlForms.stats.firstOrNull()?.category?.titleRu, intel.controlForms.stats.firstOrNull()?.weightedAverage, intel.controlForms.growthOpportunity?.category?.titleRu, intel.controlForms.growthOpportunity?.weightedAverage)
                            4 -> WrappedWeekdaysSlide(
                                intel.weekdayRisk.luckiestDay?.fullNameRu,
                                intel.weekdayRisk.luckiestDay?.weightedAverage,
                                intel.weekdayRisk.toughestDay?.fullNameRu,
                                intel.weekdayRisk.toughestDay?.weightedAverage
                            )
                            5 -> WrappedMomentumSlide(intel.momentum.risingStars.firstOrNull()?.subject, intel.momentum.risingStars.firstOrNull()?.delta)
                            6 -> WrappedCardsSlide(summary, gyroTilt, visualCfg.gyroTiltEnabled, visualCfg.gyroIntensity)
                            else -> WrappedShareSlide(summary, certForecast?.medalLabel) {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, summary.shareTextAnonymized)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Поделиться итогами"))
                                }.onFailure {
                                    Toast.makeText(context, "Не удалось открыть меню отправки", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }

                // 4. Чётко выровненная нижняя панель навигации в стеклянной пилюле
                Surface(
                    shape = PillShape,
                    color = Color.White.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                if (slideIndex > 0) {
                                    ExpressiveHaptics.tabSwitch(view, hapticsOn)
                                    slideIndex--
                                }
                            },
                            shape = PillShape,
                            color = if (slideIndex > 0) Color.White.copy(alpha = 0.18f) else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Назад",
                                    tint = if (slideIndex > 0) Color.White else Color.White.copy(alpha = 0.3f),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Назад",
                                    color = if (slideIndex > 0) Color.White else Color.White.copy(alpha = 0.3f),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Text(
                            text = "${slideIndex + 1} / $totalSlides",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )

                        Surface(
                            onClick = {
                                ExpressiveHaptics.tabSwitch(view, hapticsOn)
                                if (slideIndex < totalSlides - 1) slideIndex++ else onDismiss()
                            },
                            shape = PillShape,
                            color = Color.White
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (slideIndex < totalSlides - 1) "Далее" else "Готово",
                                    color = Color(0xFF0F172A),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Icon(
                                    if (slideIndex < totalSlides - 1) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.Close,
                                    contentDescription = "Далее",
                                    tint = Color(0xFF0F172A),
                                    modifier = Modifier.size(18.dp)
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
private fun WrappedHeroSlide(
    summary: VibeWrappedSummary,
    gyroTilt: GyroTiltState,
    gyroEnabled: Boolean,
    gyroIntensity: Float
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = Color.White.copy(alpha = 0.12f),
        border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.24f)),
        modifier = Modifier
            .fillMaxWidth()
            .gyroParallax3D(tilt = gyroTilt, enabled = gyroEnabled, intensity = gyroIntensity, withHoloSheen = true)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(46.dp))
            Text(
                text = summary.headlineTag,
                color = Color(0xFFFFD54F),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = String.format(Locale.US, "%.2f", summary.overallAverage),
                color = Color.White,
                fontSize = 68.sp,
                fontWeight = FontWeight.Black,
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum")
            )
            Text(
                text = "Твой средний балл за период",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun WrappedMarksBreakdownSlide(summary: VibeWrappedSummary) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Твой улов оценок", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
        Text(
            text = "${summary.totalMarks}",
            color = Color(0xFF69F0AE),
            fontSize = 60.sp,
            fontWeight = FontWeight.Black,
            style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum")
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WrappedMiniMetric("Пятёрок", "${summary.fivesCount}", Modifier.weight(1f))
            WrappedMiniMetric("Четвёрок", "${summary.foursCount}", Modifier.weight(1f))
            WrappedMiniMetric("Серия 4–5", "${summary.longestGoodStreak}", Modifier.weight(1f))
        }
        val pct5 = if (summary.totalMarks > 0) (summary.fivesCount * 100 / summary.totalMarks) else 0
        Text(
            text = "Доля пятёрок: $pct5% от всех оценок",
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun WrappedBestAndGrowthSlide(summary: VibeWrappedSummary) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(44.dp))
        Text("Главный предмет-козырь", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.titleMedium)
        WrappedHighlightCard(
            title = summary.topSubject?.subject ?: "Пока нет лидера",
            subtitle = summary.topSubject?.let { "Средний балл ${String.format(Locale.US, "%.2f", it.average)} · ${it.fives} пятёрок" } ?: "Загрузи оценки",
            accent = Color(0xFF69F0AE)
        )
        summary.mostActiveSubject?.let { active ->
            WrappedHighlightCard(
                title = "Самый активный: ${active.subject}",
                subtitle = "${active.count} оценок · средний ${String.format(Locale.US, "%.2f", active.average)}",
                accent = Color(0xFFFFAB40)
            )
        }
    }
}

@Composable
private fun WrappedControlFormsSlide(
    bestForm: String?,
    bestAvg: Double?,
    weakForm: String?,
    weakAvg: Double?
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.Radar, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(44.dp))
        Text("Твой стиль работ в МЭШ", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        WrappedHighlightCard(
            title = "Сильнее всего: ${bestForm ?: "Все работы"}",
            subtitle = if (bestAvg != null) "Средний балл ${String.format(Locale.US, "%.2f", bestAvg)}" else "Оценки распределены ровно",
            accent = Color(0xFF38BDF8)
        )
        if (weakForm != null && weakAvg != null && weakForm != bestForm) {
            WrappedHighlightCard(
                title = "Резерв роста: $weakForm",
                subtitle = "Средний ${String.format(Locale.US, "%.2f", weakAvg)}",
                accent = Color(0xFFF472B6)
            )
        }
    }
}

@Composable
private fun WrappedWeekdaysSlide(
    luckyDay: String?,
    luckyAvg: Double?,
    toughDay: String?,
    toughAvg: Double?
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = Color(0xFFFDE047), modifier = Modifier.size(44.dp))
        Text("Дни недели в журнале", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        WrappedHighlightCard(
            title = "Самый удачный день: ${luckyDay ?: "—"}",
            subtitle = if (luckyAvg != null) "Средний балл ${String.format(Locale.US, "%.2f", luckyAvg)}" else "Пока мало данных",
            accent = Color(0xFF4ADE80)
        )
        if (toughDay != null && toughAvg != null) {
            WrappedHighlightCard(
                title = "Самый строгий день: $toughDay",
                subtitle = "Средний балл ${String.format(Locale.US, "%.2f", toughAvg)}",
                accent = Color(0xFFFB7185)
            )
        }
    }
}

@Composable
private fun WrappedMomentumSlide(risingSubj: String?, delta: Double?) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.TrendingUp, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(48.dp))
        Text("Главный рывок периода", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (risingSubj != null && delta != null) {
            WrappedHighlightCard(
                title = risingSubj,
                subtitle = "Разгон +${String.format(Locale.US, "%.2f", delta)} на последних оценках!",
                accent = Color(0xFF34D399)
            )
        } else {
            WrappedHighlightCard(
                title = "Стабильный темп",
                subtitle = "Оценки держатся ровно без резких просадок — отличный контроль!",
                accent = Color(0xFF60A5FA)
            )
        }
    }
}

@Composable
private fun WrappedCardsSlide(
    summary: VibeWrappedSummary,
    gyroTilt: GyroTiltState,
    gyroEnabled: Boolean,
    gyroIntensity: Float
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Коллекция редких карточек (${summary.rarestCards.size})",
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold
        )
        if (summary.rarestCards.isEmpty()) {
            Text(
                text = "Получай пятёрки за контрольные и закрывай сложные темы, чтобы открыть редкие карточки.",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.bodyMedium
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(summary.rarestCards, key = { it.id }) { card ->
                    CollectibleCardRow(card, gyroTilt, gyroEnabled, gyroIntensity)
                }
            }
        }
    }
}

@Composable
private fun CollectibleCardRow(
    card: CollectibleMarkCard,
    gyroTilt: GyroTiltState,
    gyroEnabled: Boolean,
    gyroIntensity: Float
) {
    val borderColor = when (card.rarity) {
        CardRarity.LEGENDARY -> Color(0xFFFFD54F)
        CardRarity.EPIC -> Color(0xFFCE93D8)
        CardRarity.RARE -> Color(0xFF64B5F6)
        CardRarity.COMMON -> Color.White.copy(alpha = 0.35f)
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White.copy(alpha = 0.12f),
        modifier = Modifier
            .fillMaxWidth()
            .gyroParallax3D(tilt = gyroTilt, enabled = gyroEnabled, intensity = gyroIntensity * 0.6f, withHoloSheen = card.rarity == CardRarity.LEGENDARY)
            .border(1.4.dp, borderColor, RoundedCornerShape(18.dp))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(borderColor.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Text("${card.value}", color = borderColor, fontWeight = FontWeight.Black, fontSize = 18.sp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${card.rarity.badge} ${card.rarity.title.uppercase(Locale.getDefault())}",
                    color = borderColor,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(card.subject, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = "${card.controlForm.ifBlank { "Оценка" }} · вес ×${String.format(Locale.US, "%.1f", card.weight)} · +${card.xp} XP",
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun WrappedShareSlide(
    summary: VibeWrappedSummary,
    medalLabel: String?,
    onShare: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(52.dp))
        Text(
            text = medalLabel ?: "Твоя карточка готова!",
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color.White.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = summary.shareTextAnonymized,
                color = Color.White.copy(alpha = 0.92f),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp)
            )
        }
        Button(
            onClick = onShare,
            shape = PillShape,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0F172A)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Поделиться итогами (без ФИО)", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WrappedHighlightCard(title: String, subtitle: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun WrappedMiniMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White.copy(alpha = 0.12f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            Text(label, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
