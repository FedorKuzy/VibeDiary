package ru.mesh.expressive.ui.components

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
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
import kotlin.math.cos
import kotlin.math.sin

/**
 * «Итоги года / Vibe Wrapped» v5.12.0:
 * - Настоящие свайпы влево/вправо через [HorizontalPager]
 * - Живые анимированные аврора-сферы и светящееся кольцо балла
 * - Фиксированная нижняя панель с идеально отцентрованными круглыми стрелками (ничего не съезжает)
 * - 3D-гироскоп на карточках + глубокая аналитика МЭШ
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VibeWrappedDialog(
    subjects: List<SubjectSummary>,
    periodLabel: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val hapticsOn = LocalHapticFeedbackEnabled.current
    val visualCfg by VisualCustomizationStore.state.collectAsState()
    val gyroTilt by rememberGyroscopeTilt(enabled = visualCfg.gyroTiltEnabled)

    val summary = remember(subjects, periodLabel) {
        VibeWrappedEngine.buildSummary(subjects, periodLabel)
    }
    val controlForms = remember(subjects) { MeshDataIntelligenceEngine.analyzeControlForms(subjects) }
    val weekdayRisk = remember(subjects) { MeshDataIntelligenceEngine.analyzeWeekdayRisk(subjects) }
    val momentum = remember(subjects) { MeshDataIntelligenceEngine.analyzeMomentum(subjects) }
    val certForecast = remember(subjects) {
        val grades = subjects.mapNotNull { s ->
            s.finalMark?.filter { it.isDigit() }?.toIntOrNull()?.takeIf { it in 2..5 }
                ?: if (s.averageMark >= 4.6) 5 else if (s.averageMark >= 3.6) 4 else if (s.averageMark >= 2.6) 3 else if (s.averageMark > 0.0) 2 else null
        }
        if (grades.isNotEmpty()) CertificateForecastHelper.compute(grades) else null
    }

    val totalSlides = 8
    val pagerState = rememberPagerState(pageCount = { totalSlides })

    LaunchedEffect(pagerState.currentPage) {
        ExpressiveHaptics.tabSwitch(view, hapticsOn)
    }

    val slideAccents = remember {
        listOf(
            Triple(Color(0xFF0E0B24), Color(0xFF7C3AED), Color(0xFF38BDF8)),
            Triple(Color(0xFF071E1A), Color(0xFF10B981), Color(0xFF34D399)),
            Triple(Color(0xFF1E1208), Color(0xFFF59E0B), Color(0xFFFB7185)),
            Triple(Color(0xFF09192B), Color(0xFF0EA5E9), Color(0xFF818CF8)),
            Triple(Color(0xFF210B1F), Color(0xFFEC4899), Color(0xFFA855F7)),
            Triple(Color(0xFF081F1C), Color(0xFF14B8A6), Color(0xFF22C55E)),
            Triple(Color(0xFF1B1506), Color(0xFFEAB308), Color(0xFFF97316)),
            Triple(Color(0xFF110D29), Color(0xFF6366F1), Color(0xFFEC4899))
        )
    }
    val activePalette = slideAccents[pagerState.currentPage.coerceIn(0, slideAccents.lastIndex)]
    val bgBase by animateColorAsState(activePalette.first, tween(500), label = "wrapped_bg")
    val orbA by animateColorAsState(activePalette.second, tween(500), label = "wrapped_orbA")
    val orbB by animateColorAsState(activePalette.third, tween(500), label = "wrapped_orbB")

    val inf = rememberInfiniteTransition(label = "wrapped_aurora")
    val drift by inf.animateFloat(
        initialValue = 0f,
        targetValue = 6.2831855f,
        animationSpec = infiniteRepeatable(tween(9000, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "drift"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        SideEffect {
            (dialogView.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.setDecorFitsSystemWindows(w, false)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBase)
        ) {
            // Живой аврора-фон (Canvas)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx1 = size.width * (0.22f + 0.14f * cos(drift))
                val cy1 = size.height * (0.24f + 0.08f * sin(drift))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(orbA.copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(cx1, cy1),
                        radius = size.minDimension * 0.72f
                    ),
                    center = Offset(cx1, cy1),
                    radius = size.minDimension * 0.72f
                )
                val cx2 = size.width * (0.78f + 0.12f * sin(drift))
                val cy2 = size.height * (0.74f + 0.09f * cos(drift))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(orbB.copy(alpha = 0.38f), Color.Transparent),
                        center = Offset(cx2, cy2),
                        radius = size.minDimension * 0.78f
                    ),
                    center = Offset(cx2, cy2),
                    radius = size.minDimension * 0.78f
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 28.dp)
            ) {
                // 1. Полоски прогресса сторис
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    repeat(totalSlides) { i ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.5.dp)
                                .clip(PillShape)
                                .background(
                                    if (i <= pagerState.currentPage) Color.White
                                    else Color.White.copy(alpha = 0.24f)
                                )
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // 2. Шапка
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Vibe Wrapped • Итоги",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${summary.periodLabel} · свайпай влево/вправо",
                            color = Color.White.copy(alpha = 0.68f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Закрыть",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // 3. Настоящий HorizontalPager со свайпами
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { page ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        when (page) {
                            0 -> WrappedHeroSlide(summary, orbA, orbB, gyroTilt, visualCfg.gyroTiltEnabled, visualCfg.gyroIntensity)
                            1 -> WrappedMarksBreakdownSlide(summary)
                            2 -> WrappedBestAndGrowthSlide(summary)
                            3 -> WrappedControlFormsSlide(
                                controlForms.stats.firstOrNull()?.category?.titleRu,
                                controlForms.stats.firstOrNull()?.weightedAverage,
                                controlForms.growthOpportunity?.category?.titleRu,
                                controlForms.growthOpportunity?.weightedAverage
                            )
                            4 -> WrappedWeekdaysSlide(
                                weekdayRisk.luckiestDay?.fullNameRu,
                                weekdayRisk.luckiestDay?.weightedAverage,
                                weekdayRisk.toughestDay?.fullNameRu,
                                weekdayRisk.toughestDay?.weightedAverage
                            )
                            5 -> WrappedMomentumSlide(
                                momentum.risingStars.firstOrNull()?.subject,
                                momentum.risingStars.firstOrNull()?.delta
                            )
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

                Spacer(Modifier.height(10.dp))

                // 4. Идеально симметричная нижняя панель — круглые стрелки никогда не съезжают!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canBack = pagerState.currentPage > 0
                    Surface(
                        onClick = {
                            if (canBack) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                            }
                        },
                        shape = CircleShape,
                        color = if (canBack) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = if (canBack) 0.30f else 0.10f)),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад",
                                tint = if (canBack) Color.White else Color.White.copy(alpha = 0.3f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Surface(
                        shape = PillShape,
                        color = Color.White.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1} / $totalSlides",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                        )
                    }

                    val isLast = pagerState.currentPage >= totalSlides - 1
                    Surface(
                        onClick = {
                            if (!isLast) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            } else {
                                onDismiss()
                            }
                        },
                        shape = CircleShape,
                        color = Color.White,
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (isLast) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = if (isLast) "Готово" else "Далее",
                                tint = Color(0xFF0F172A),
                                modifier = Modifier.size(22.dp)
                            )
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
    orbA: Color,
    orbB: Color,
    gyroTilt: GyroTiltState,
    gyroEnabled: Boolean,
    gyroIntensity: Float
) {
    val ringProgress by animateFloatAsState(
        targetValue = ((summary.overallAverage - 2.0) / 3.0).toFloat().coerceIn(0.08f, 1f),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 220f),
        label = "hero_ring"
    )
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Color.White.copy(alpha = 0.11f),
        border = BorderStroke(
            1.4.dp,
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.48f), orbB.copy(alpha = 0.22f)))
        ),
        modifier = Modifier
            .fillMaxWidth()
            .gyroParallax3D(tilt = gyroTilt, enabled = gyroEnabled, intensity = gyroIntensity, withHoloSheen = true)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Surface(
                shape = PillShape,
                color = Color(0x33FFD54F),
                border = BorderStroke(1.dp, Color(0x88FFD54F))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(16.dp))
                    Text(
                        text = summary.headlineTag,
                        color = Color(0xFFFFE082),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Box(
                modifier = Modifier.size(186.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = Color.White.copy(alpha = 0.12f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    drawArc(
                        brush = Brush.sweepGradient(listOf(orbA, orbB, Color(0xFFFFD54F), orbA)),
                        startAngle = -90f,
                        sweepAngle = 360f * ringProgress,
                        useCenter = false,
                        style = stroke
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = String.format(Locale.US, "%.2f", summary.overallAverage),
                        color = Color.White,
                        fontSize = 50.sp,
                        fontWeight = FontWeight.Black,
                        style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "+${summary.totalXp} XP",
                        color = Color(0xFF69F0AE),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = "Твой средний балл за период • ${summary.totalMarks} оценок",
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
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
            fontSize = 68.sp,
            fontWeight = FontWeight.Black,
            style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum")
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WrappedMiniMetric("Пятёрок", "${summary.fivesCount}", Modifier.weight(1f))
            WrappedMiniMetric("Четвёрок", "${summary.foursCount}", Modifier.weight(1f))
            WrappedMiniMetric("Серия 4–5", "${summary.longestGoodStreak}", Modifier.weight(1f))
        }
        val pct5 = if (summary.totalMarks > 0) (summary.fivesCount * 100 / summary.totalMarks) else 0
        Surface(
            shape = PillShape,
            color = Color.White.copy(alpha = 0.12f)
        ) {
            Text(
                text = "Доля пятёрок: $pct5% от всех оценок",
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun WrappedBestAndGrowthSlide(summary: VibeWrappedSummary) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(48.dp))
        Text("Главный предмет-козырь", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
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
        Icon(Icons.Rounded.Radar, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(48.dp))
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
        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = Color(0xFFFDE047), modifier = Modifier.size(48.dp))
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
        Icon(Icons.AutoMirrored.Rounded.TrendingUp, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(52.dp))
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
        Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(56.dp))
        Text(
            text = medalLabel ?: "Твоя карточка готова!",
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.White.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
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
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Поделиться итогами", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WrappedMiniMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White.copy(alpha = 0.13f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp)
        ) {
            Text(
                text = value,
                color = Color.White,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Black
            )
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun WrappedHighlightCard(title: String, subtitle: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.White.copy(alpha = 0.12f),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(title, color = accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
