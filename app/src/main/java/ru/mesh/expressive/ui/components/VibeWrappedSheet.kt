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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.feature.marks.CardRarity
import ru.mesh.expressive.feature.marks.CollectibleMarkCard
import ru.mesh.expressive.feature.marks.VibeWrappedEngine
import ru.mesh.expressive.feature.marks.VibeWrappedSummary
import ru.mesh.expressive.ui.theme.PillShape
import java.util.Locale

@Composable
fun VibeWrappedDialog(
    subjects: List<SubjectSummary>,
    periodLabel: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val summary = remember(subjects, periodLabel) {
        VibeWrappedEngine.buildSummary(subjects, periodLabel)
    }
    var slideIndex by remember { mutableIntStateOf(0) }
    val totalSlides = 4

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = when (slideIndex) {
                            0 -> listOf(Color(0xFF0E1B3A), Color(0xFF1F3B6E), Color(0xFF0B1221))
                            1 -> listOf(Color(0xFF102A24), Color(0xFF1C5E4E), Color(0xFF0C1816))
                            2 -> listOf(Color(0xFF2B133D), Color(0xFF5D2677), Color(0xFF13091B))
                            else -> listOf(Color(0xFF1D1D24), Color(0xFF2E3548), Color(0xFF101218))
                        }
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Story progress bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                                .clickable { slideIndex = idx }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Vibe Wrapped • ${summary.periodLabel}",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Закрыть", tint = Color.White)
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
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
                        label = "wrapped_slide"
                    ) { idx ->
                        when (idx) {
                            0 -> WrappedHeroSlide(summary)
                            1 -> WrappedSubjectsAndStreakSlide(summary)
                            2 -> WrappedCardsSlide(summary)
                            else -> WrappedShareSlide(summary) {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, summary.shareTextAnonymized)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Поделиться Vibe Wrapped"))
                                }.onFailure {
                                    Toast.makeText(context, "Не удалось открыть меню отправки", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { if (slideIndex > 0) slideIndex-- },
                        enabled = slideIndex > 0
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Назад",
                            tint = if (slideIndex > 0) Color.White else Color.White.copy(alpha = 0.25f)
                        )
                    }
                    Text(
                        text = "${slideIndex + 1} / $totalSlides",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelMedium
                    )
                    IconButton(
                        onClick = { if (slideIndex < totalSlides - 1) slideIndex++ else onDismiss() }
                    ) {
                        Icon(
                            if (slideIndex < totalSlides - 1) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.Close,
                            contentDescription = "Далее",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedHeroSlide(summary: VibeWrappedSummary) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(horizontal = 8.dp)
    ) {
        Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = Color(0xFFFFD54F),
            modifier = Modifier.size(44.dp)
        )
        Text(
            text = summary.headlineTag,
            color = Color(0xFFFFD54F),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        OdometerNumberText(
            text = String.format(Locale.US, "%.2f", summary.overallAverage),
            color = Color.White,
            style = MaterialTheme.typography.displayLarge.copy(
                fontSize = 68.sp,
                fontWeight = FontWeight.Black
            )
        )
        Text(
            text = "Средний балл • оценок: ${summary.totalMarks}",
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.titleMedium
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 8.dp)
        ) {
            WrappedStatPill("5", summary.fivesCount, Color(0xFF4CAF50))
            WrappedStatPill("4", summary.foursCount, Color(0xFF2196F3))
            WrappedStatPill("3", summary.threesCount, Color(0xFFFF9800))
            WrappedStatPill("2", summary.twosCount, Color(0xFFE53935))
        }
        Text(
            text = "+${summary.totalXp} XP за период",
            color = Color(0xFF80D8FF),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun WrappedSubjectsAndStreakSlide(summary: VibeWrappedSummary) {
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Твои главные рекорды",
            color = Color.White,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        summary.topSubject?.let { top ->
            WrappedInfoGlassCard(
                label = "Сильнейший предмет",
                title = top.subject,
                subtitle = "${String.format(Locale.US, "%.2f", top.average)} • пятёрок: ${top.fives} из ${top.count}"
            )
        }
        summary.mostActiveSubject?.let { active ->
            WrappedInfoGlassCard(
                label = "Больше всего оценок",
                title = active.subject,
                subtitle = "${active.count} оц. • средний ${String.format(Locale.US, "%.2f", active.average)}"
            )
        }
        summary.bestWeekdayName?.let { day ->
            val avgStr = summary.bestWeekdayAvg?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
            WrappedInfoGlassCard(
                label = "Удачный день недели",
                title = day,
                subtitle = "Средний балл в этот день: $avgStr"
            )
        }
        WrappedInfoGlassCard(
            label = "Серия и камбэки",
            title = "Серия «4/5» подряд: ${summary.longestGoodStreak}",
            subtitle = "Исправленных точек на 4/5: ${summary.comebackCount}"
        )
    }
}

@Composable
private fun WrappedCardsSlide(summary: VibeWrappedSummary) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        Text(
            text = "Коллекционные карточки",
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Редкость зависит от оценки и веса работы",
            color = Color.White.copy(alpha = 0.72f),
            style = MaterialTheme.typography.bodySmall
        )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(summary.rarestCards, key = { it.id }) { card ->
                CollectibleCardRow(card)
            }
        }
    }
}

@Composable
private fun CollectibleCardRow(card: CollectibleMarkCard) {
    val accent = when (card.rarity) {
        CardRarity.LEGENDARY -> Color(0xFFFFD54F)
        CardRarity.EPIC -> Color(0xFFCE93D8)
        CardRarity.RARE -> Color(0xFF64B5F6)
        CardRarity.COMMON -> Color(0xFFB0BEC5)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.1f))
            .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${card.value}",
                color = accent,
                fontWeight = FontWeight.Black,
                fontSize = 20.sp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = card.subject,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = "${card.rarity.badge} ${card.rarity.title} • ×${card.weight} • ${card.controlForm}",
                color = accent,
                style = MaterialTheme.typography.labelSmall
            )
        }
        Text(
            text = "+${card.xp} XP",
            color = Color.White.copy(alpha = 0.9f),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun WrappedShareSlide(summary: VibeWrappedSummary, onShare: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Готово к отправке",
            color = Color.White,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Сводка автоматически обезличена — без имени, класса и номера школы.",
            color = Color.White.copy(alpha = 0.75f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color.White.copy(alpha = 0.1f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = summary.shareTextAnonymized,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp)
            )
        }
        Button(
            onClick = onShare,
            shape = PillShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Поделиться сводкой")
        }
    }
}

@Composable
private fun WrappedStatPill(label: String, count: Int, tint: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(tint.copy(alpha = 0.22f))
            .border(1.dp, tint.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, color = tint, fontWeight = FontWeight.Black, fontSize = 16.sp)
        Text("$count", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun WrappedInfoGlassCard(label: String, title: String, subtitle: String) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = Color(0xFF90CAF9), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.bodySmall)
        }
    }
}
