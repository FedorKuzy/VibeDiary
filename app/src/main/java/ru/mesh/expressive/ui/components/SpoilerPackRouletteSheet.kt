package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.mesh.expressive.data.local.MarkSpoilerStore
import ru.mesh.expressive.data.local.VisualCustomizationStore
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.ui.theme.PillShape
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class RouletteMarkCard(
    val subject: String,
    val mark: MarkItem
)

enum class RouletteRevealMode(val title: String) {
    SCRATCH("Скретч пальцем"),
    CONFETTI("Салют / Взрыв"),
    FLIP_3D("3D-Переворот"),
    NEON_PULSE("Неон-волна")
}

/**
 * Полноэкранная спойлер-рулетка оценок (v5.12.0):
 * - Открывается на ВЕСЬ экран (Dialog) с космическим фоном
 * - Реальный скретч-слой пальцем (стираешь голографическую фольгу!) + 3 дополнительных эффекта
 * - Уникальный взрыв / салют / тряска под каждую оценку (5 / 4 / 3 / 2)
 * - Авто-приоритет новых (неоткрытых) оценок + кнопки «Обновить МЭШ» и «Перетасовать пак»
 */
@Composable
fun SpoilerPackRouletteSheet(
    cards: List<RouletteMarkCard>,
    onRefresh: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val visualState by VisualCustomizationStore.state.collectAsState()
    val gyroTilt by rememberGyroscopeTilt(enabled = visualState.gyroTiltEnabled)
    val hapticsEnabled = LocalHapticFeedbackEnabled.current

    var packSeed by remember { mutableIntStateOf(0) }
    var revealMode by remember { mutableStateOf(RouletteRevealMode.SCRATCH) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var isCurrentRevealed by remember { mutableStateOf(false) }

    // Формируем свежий пак: сначала неоткрытые спойлеры, либо перетасованный свежий набор
    val spoilerState by MarkSpoilerStore.state.collectAsState()
    val activePack = remember(cards, packSeed, spoilerState.revealedIds) {
        if (cards.isEmpty()) emptyList()
        else {
            val unrevealed = cards.filter { !spoilerState.revealedIds.contains(MarkSpoilerStore.canonicalKey(it.mark)) }
            if (packSeed == 0 && unrevealed.isNotEmpty()) {
                unrevealed.take(12)
            } else {
                cards.shuffled(Random(System.currentTimeMillis() + packSeed * 9973L)).take(12)
            }
        }
    }

    // Точки стирания для реального скретч-слоя
    val scratchPoints = remember(currentIndex, packSeed) { mutableStateListOf<Offset>() }
    val burstProgress = remember(currentIndex, packSeed) { Animatable(0f) }

    LaunchedEffect(isCurrentRevealed, currentIndex, packSeed) {
        if (isCurrentRevealed) {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(1f, animationSpec = tween(750, easing = FastOutSlowInEasing))
        }
    }

    fun triggerReveal(activeCard: RouletteMarkCard) {
        if (isCurrentRevealed) return
        isCurrentRevealed = true
        MarkSpoilerStore.reveal(context, MarkSpoilerStore.canonicalKey(activeCard.mark))
        if (visualState.perGradeHapticsEnabled) {
            ExpressiveHaptics.gradeImpact(view, activeCard.mark.effectiveValue, hapticsEnabled)
        } else {
            ExpressiveHaptics.confirm(view, hapticsEnabled)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0A0E1A), Color(0xFF131B33), Color(0xFF090C16))
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Шапка
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = Color(0xFFFFD54F),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Спойлер-рулетка",
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = if (activePack.isEmpty()) "Свежих оценок нет"
                            else "Карточка ${(currentIndex + 1).coerceAtMost(activePack.size)} из ${activePack.size}",
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (onRefresh != null) {
                        Surface(
                            onClick = {
                                onRefresh()
                                packSeed++
                                currentIndex = 0
                                isCurrentRevealed = false
                            },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Обновить МЭШ", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    Surface(
                        onClick = {
                            packSeed++
                            currentIndex = 0
                            isCurrentRevealed = false
                        },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = "Перетасовать", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрыть", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // 2. Переключатель анимации (Скретч / Салют / 3D-Флип / Неон)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RouletteRevealMode.entries.forEach { mode ->
                        FilterChip(
                            selected = revealMode == mode,
                            onClick = { revealMode = mode },
                            label = { Text(mode.title, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.White.copy(alpha = 0.08f),
                                labelColor = Color.White.copy(alpha = 0.85f),
                                selectedContainerColor = Color(0xFF6366F1),
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }

                if (activePack.isEmpty()) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Пока нет оценок для рулетки — нажми кнопку обновления сверху.",
                            color = Color.White.copy(alpha = 0.78f),
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val safeIdx = currentIndex.coerceIn(0, activePack.lastIndex)
                    val activeCard = activePack[safeIdx]
                    val activeGrade = activeCard.mark.effectiveValue

                    ExpressiveWavyProgressBar(
                        progress = (safeIdx + if (isCurrentRevealed) 1 else 0).toFloat() / activePack.size.toFloat(),
                        animate = !isCurrentRevealed
                    )

                    val cardAccent = when (activeGrade) {
                        5 -> Color(0xFF22C55E)
                        4 -> Color(0xFF3B82F6)
                        3 -> Color(0xFFF59E0B)
                        2 -> Color(0xFFEF4444)
                        else -> Color(0xFF818CF8)
                    }

                    val flipAngle by animateFloatAsState(
                        targetValue = if (revealMode == RouletteRevealMode.FLIP_3D && !isCurrentRevealed) 180f else 0f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 240f),
                        label = "flip_angle"
                    )
                    val shakeX = if (isCurrentRevealed && activeGrade <= 2 && burstProgress.value < 0.7f) {
                        sin(burstProgress.value * 45f) * 14f * (1f - burstProgress.value)
                    } else 0f

                    // 3. Огромная полноэкранная карточка рулетки
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(targetState = Pair(safeIdx, packSeed), label = "roulette_pack_card") { _ ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(340.dp)
                                    .graphicsLayer {
                                        translationX = shakeX
                                        rotationY = if (revealMode == RouletteRevealMode.FLIP_3D) flipAngle else 0f
                                        cameraDistance = 16f * density
                                    }
                                    .gyroParallax3D(
                                        tilt = gyroTilt,
                                        enabled = visualState.gyroTiltEnabled,
                                        intensity = visualState.gyroIntensity,
                                        withHoloSheen = true
                                    )
                                    .clip(RoundedCornerShape(30.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                cardAccent.copy(alpha = 0.28f),
                                                Color(0xFF141B2D)
                                            )
                                        )
                                    )
                                    .clickable(enabled = !isCurrentRevealed && revealMode != RouletteRevealMode.SCRATCH) {
                                        triggerReveal(activeCard)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                // Слой 1: Сама открытая карточка оценки (под скретч-фольгой)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Text(
                                        text = activeCard.subject,
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = activeCard.mark.rawValue.ifBlank { activeGrade.toString() },
                                        color = cardAccent,
                                        fontSize = 96.sp,
                                        fontWeight = FontWeight.Black,
                                        style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum")
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            activeCard.mark.controlFormName?.takeIf { it.isNotBlank() },
                                            "вес ×${String.format(java.util.Locale.US, "%.1f", activeCard.mark.weight)}",
                                            activeCard.mark.date.take(10).takeIf { it.isNotBlank() }
                                        ).joinToString(" · "),
                                        color = Color.White.copy(alpha = 0.78f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        textAlign = TextAlign.Center
                                    )
                                }

                                // Слой 2: Защитная фольга (скретч пальцем ИЛИ закрытая рубашка)
                                if (!isCurrentRevealed) {
                                    if (revealMode == RouletteRevealMode.SCRATCH) {
                                        Canvas(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                                .pointerInput(safeIdx, packSeed) {
                                                    detectDragGestures(
                                                        onDrag = { change, _ ->
                                                            change.consume()
                                                            scratchPoints.add(change.position)
                                                            if (scratchPoints.size >= 24) {
                                                                triggerReveal(activeCard)
                                                            }
                                                        }
                                                    )
                                                }
                                        ) {
                                            // Голографическая серебристо-золотая фольга
                                            drawRect(
                                                brush = Brush.linearGradient(
                                                    listOf(Color(0xFF334155), Color(0xFF64748B), Color(0xFF475569))
                                                )
                                            )
                                            // Стираемые пальцем штрихи
                                            for (i in 1 until scratchPoints.size) {
                                                drawLine(
                                                    color = Color.Transparent,
                                                    start = scratchPoints[i - 1],
                                                    end = scratchPoints[i],
                                                    strokeWidth = 76f,
                                                    cap = StrokeCap.Round,
                                                    blendMode = BlendMode.Clear
                                                )
                                            }
                                        }
                                        if (scratchPoints.isEmpty()) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
                                                Spacer(Modifier.height(8.dp))
                                                Text(
                                                    text = "Сотри пальцем фольгу!",
                                                    color = Color.White,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.ExtraBold
                                                )
                                                Text(
                                                    text = activeCard.subject,
                                                    color = Color.White.copy(alpha = 0.78f),
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF312E81)))
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.padding(24.dp)
                                            ) {
                                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(46.dp))
                                                Text(
                                                    text = activeCard.subject,
                                                    color = Color.White,
                                                    style = MaterialTheme.typography.titleLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Center
                                                )
                                                Text(
                                                    text = "Нажми, чтобы открыть оценку",
                                                    color = Color.White.copy(alpha = 0.75f),
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                            }
                                        }
                                    }
                                }

                                // Слой 3: Салют / волна при открытии!
                                if (isCurrentRevealed && burstProgress.value < 1f) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val p = burstProgress.value
                                        val cx = size.width / 2f
                                        val cy = size.height / 2f
                                        val count = if (activeGrade >= 5) 28 else 16
                                        for (k in 0 until count) {
                                            val angle = (k.toFloat() / count) * 6.2831855f
                                            val dist = size.minDimension * 0.48f * p
                                            val px = cx + cos(angle) * dist
                                            val py = cy + sin(angle) * dist
                                            val pColor = when {
                                                activeGrade >= 5 && k % 3 == 0 -> Color(0xFFFFD54F)
                                                activeGrade >= 5 && k % 3 == 1 -> Color(0xFF4ADE80)
                                                else -> cardAccent
                                            }
                                            drawCircle(
                                                color = pColor.copy(alpha = (1f - p).coerceIn(0f, 1f)),
                                                radius = (10f * (1f - p * 0.5f)).coerceAtLeast(2f),
                                                center = Offset(px, py)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Нижние кнопки
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!isCurrentRevealed) {
                            Button(
                                onClick = { triggerReveal(activeCard) },
                                shape = PillShape,
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0F172A)),
                                modifier = Modifier.weight(1f).height(52.dp)
                            ) {
                                Text(
                                    text = if (revealMode == RouletteRevealMode.SCRATCH) "Стереть мгновенно" else "Открыть карточку",
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        } else {
                            val hasNext = safeIdx < activePack.lastIndex
                            OutlinedButton(
                                onClick = {
                                    packSeed++
                                    currentIndex = 0
                                    isCurrentRevealed = false
                                },
                                shape = PillShape,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                                modifier = Modifier.height(52.dp)
                            ) {
                                Text("Новый пак", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = {
                                    if (hasNext) {
                                        currentIndex = safeIdx + 1
                                        isCurrentRevealed = false
                                    } else {
                                        onDismiss()
                                    }
                                },
                                shape = PillShape,
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0F172A)),
                                modifier = Modifier.weight(1f).height(52.dp)
                            ) {
                                Text(
                                    text = if (hasNext) "Следующая →" else "Готово",
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
