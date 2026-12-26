package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.data.local.MarkSpoilerStore
import ru.mesh.expressive.data.local.VisualCustomizationStore
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.PillShape

data class RouletteMarkCard(
    val subject: String,
    val mark: MarkItem
)

/**
 * Спойлер-рулетка «Открыть все оценки дня» (v5.8.0):
 * открывай свежие оценки серией 3D-карточек с гироскоп-бликом и уникальным виброоткликом под каждую оценку.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpoilerPackRouletteSheet(
    cards: List<RouletteMarkCard>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val visualState by VisualCustomizationStore.state.collectAsState()
    val gyroTilt by rememberGyroscopeTilt(enabled = visualState.gyroTiltEnabled)
    val hapticsEnabled = LocalHapticFeedbackEnabled.current

    var currentIndex by remember { mutableIntStateOf(0) }
    var isCurrentRevealed by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = ExpressiveBottomSheetShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Спойлер-рулетка оценок",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (cards.isEmpty()) "Свежих оценок нет"
                        else "Карточка ${(currentIndex + 1).coerceAtMost(cards.size)} из ${cards.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                }
            }

            if (cards.isEmpty()) {
                Text(
                    text = "Пока нет оценок для открытия в рулетке.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                val card = cards[currentIndex.coerceIn(0, cards.lastIndex)]
                val grade = card.mark.effectiveValue

                ExpressiveWavyProgressBar(
                    progress = (currentIndex + if (isCurrentRevealed) 1 else 0).toFloat() / cards.size.toFloat(),
                    animate = !isCurrentRevealed
                )

                AnimatedContent(targetState = currentIndex, label = "roulette_card") { idx ->
                    val activeCard = cards[idx.coerceIn(0, cards.lastIndex)]
                    val activeGrade = activeCard.mark.effectiveValue
                    val cardTint = when (activeGrade) {
                        5 -> Color(0xFF1B5E20)
                        4 -> Color(0xFF0D47A1)
                        3 -> Color(0xFFE65100)
                        2 -> Color(0xFFB71C1C)
                        else -> MaterialTheme.colorScheme.primaryContainer
                    }
                    Surface(
                        shape = RoundedCornerShape(visualState.cardCornerRadiusDp.dp),
                        color = if (isCurrentRevealed) cardTint.copy(alpha = 0.24f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = 1.5.dp,
                            color = if (isCurrentRevealed) cardTint.copy(alpha = 0.7f)
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .gyroParallax3D(
                                tilt = gyroTilt,
                                enabled = visualState.gyroTiltEnabled,
                                intensity = visualState.gyroIntensity,
                                withHoloSheen = visualState.gyroHoloSheenEnabled && (!isCurrentRevealed || activeGrade >= 5)
                            )
                            .clickable {
                                if (!isCurrentRevealed) {
                                    isCurrentRevealed = true
                                    MarkSpoilerStore.reveal(context, MarkSpoilerStore.canonicalKey(activeCard.mark))
                                    if (visualState.perGradeHapticsEnabled) {
                                        ExpressiveHaptics.gradeImpact(view, activeGrade, hapticsEnabled)
                                    } else {
                                        ExpressiveHaptics.confirm(view, hapticsEnabled)
                                    }
                                }
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = activeCard.subject,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                if (isCurrentRevealed) {
                                    Text(
                                        text = activeCard.mark.rawValue.ifBlank { activeGrade.toString() },
                                        style = MaterialTheme.typography.displayLarge.copy(
                                            fontSize = 68.sp,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = buildString {
                                            if (activeCard.mark.weight > 1.0) append("Вес ×${activeCard.mark.weight.toInt()} • ")
                                            append(activeCard.mark.controlFormName.orEmpty().ifBlank { activeCard.mark.date.take(10) })
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.TouchApp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Text(
                                        text = "Нажми, чтобы вскрыть карточку",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        if (!isCurrentRevealed) {
                            isCurrentRevealed = true
                            MarkSpoilerStore.reveal(context, MarkSpoilerStore.canonicalKey(card.mark))
                            if (visualState.perGradeHapticsEnabled) {
                                ExpressiveHaptics.gradeImpact(view, grade, hapticsEnabled)
                            }
                        } else if (currentIndex < cards.lastIndex) {
                            currentIndex++
                            isCurrentRevealed = false
                        } else {
                            onDismiss()
                        }
                    },
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        when {
                            !isCurrentRevealed -> "Открыть оценку"
                            currentIndex < cards.lastIndex -> "Следующая карточка (${currentIndex + 2}/${cards.size})"
                            else -> "Готово!"
                        }
                    )
                }
            }
        }
    }
}
