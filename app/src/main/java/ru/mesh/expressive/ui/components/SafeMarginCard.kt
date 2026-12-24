package ru.mesh.expressive.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.util.SafeMarginHelper

@Composable
fun SafeMarginCard(
    subject: SubjectSummary,
    roundingLimits: RoundingLimits,
    showWeightedGpa: Boolean,
    isAntiStressMode: Boolean,
    modifier: Modifier = Modifier,
    initialWeight: Double = 1.0
) {
    var selectedWeight by remember(subject.subjectId, subject.subject, showWeightedGpa, initialWeight) {
        mutableDoubleStateOf(if (showWeightedGpa && initialWeight >= 1.5) 2.0 else 1.0)
    }

    val result = remember(subject, roundingLimits, showWeightedGpa, selectedWeight) {
        SafeMarginHelper.calculate(
            subject = subject,
            limits = roundingLimits,
            showWeightedGpa = showWeightedGpa,
            markWeight = selectedWeight
        )
    }

    if (!result.hasEnoughData) return

    val isWarning = !isAntiStressMode && (result.isOnEdge || result.currentGrade <= 2)
    val containerColor by animateColorAsState(
        targetValue = when {
            isAntiStressMode -> MaterialTheme.colorScheme.surfaceContainerHigh
            isWarning -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        },
        label = "safeMarginBg"
    )
    val contentColor = when {
        isAntiStressMode -> MaterialTheme.colorScheme.onSurface
        isWarning -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val accentTint = when {
        isAntiStressMode -> MaterialTheme.colorScheme.primary
        isWarning -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(
            width = 1.dp,
            color = accentTint.copy(alpha = 0.22f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isWarning) Icons.Rounded.WarningAmber else Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = accentTint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Запас прочности",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor
                    )
                }

                if (showWeightedGpa) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WeightTogglePill(
                            label = "×1",
                            selected = selectedWeight < 1.5,
                            onClick = { selectedWeight = 1.0 }
                        )
                        WeightTogglePill(
                            label = "×2",
                            selected = selectedWeight >= 1.5,
                            onClick = { selectedWeight = 2.0 }
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = "Вес ×1",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Text(
                text = SafeMarginHelper.formatHeadline(result, isAntiStressMode),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val threeCountText = when {
                    result.currentGrade < 3 -> "0"
                    result.threesUnlimited -> "∞"
                    else -> "${result.maxCountOfThrees}"
                }
                val twoCountText = if (result.currentGrade < 3) "0" else "${result.maxCountOfTwos}"

                MarginPreviewChip(
                    title = "Допустимо «3»",
                    countText = threeCountText,
                    previewText = "1×«3» → ${SafeMarginHelper.formatAvg(result.resultingAvgIfOneThree)}",
                    modifier = Modifier.weight(1f)
                )
                MarginPreviewChip(
                    title = "Допустимо «2»",
                    countText = twoCountText,
                    previewText = "1×«2» → ${SafeMarginHelper.formatAvg(result.resultingAvgIfOneTwo)}",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun WeightTogglePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
        },
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun MarginPreviewChip(
    title: String,
    countText: String,
    previewText: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = countText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = previewText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
