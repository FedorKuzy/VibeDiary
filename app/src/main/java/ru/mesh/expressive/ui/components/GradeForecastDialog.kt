package ru.mesh.expressive.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.util.GradeForecastSummary
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GradeForecastDialog(
    summary: GradeForecastSummary,
    periodTitle: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        icon = {
            Icon(
                imageVector = Icons.Rounded.AutoGraph,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Прогноз итогов ($periodTitle)",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ForecastCountChip(label = "5 × ${summary.count5}", highlight = summary.count5 > 0)
                    ForecastCountChip(label = "4 × ${summary.count4}", highlight = false)
                    if (summary.count3 > 0) {
                        ForecastCountChip(label = "3 × ${summary.count3}", highlight = false)
                    }
                    if (summary.count2 > 0) {
                        ForecastCountChip(label = "2 × ${summary.count2}", highlight = false)
                    }
                    if (summary.borderlineCount > 0) {
                        ForecastCountChip(
                            label = "Спорных: ${summary.borderlineCount}",
                            highlight = true
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                summary.entries.forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (entry.isBorderline) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    text = entry.subject,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val avgText = if (entry.averageMark > 0.0) {
                                    String.format(Locale.US, "Ср. балл: %.2f", entry.averageMark)
                                } else {
                                    "Итог выставлен"
                                }
                                val hintText = when {
                                    entry.isFinalized -> "Аттестация закрыта"
                                    entry.isBorderline && entry.deltaToNextGrade != null -> {
                                        val gap = String.format(Locale.US, "+%.2f", entry.deltaToNextGrade)
                                        val fivesNote = entry.fivesToNextGrade?.let { " • нужно «5»: $it" }.orEmpty()
                                        "$avgText • до ${entry.predictedGrade + 1}: $gap$fivesNote"
                                    }
                                    entry.fivesToNextGrade != null && entry.fivesToNextGrade <= 4 ->
                                        "$avgText • до ${entry.predictedGrade + 1} нужно «5»: ${entry.fivesToNextGrade}"
                                    else -> avgText
                                }
                                Text(
                                    text = hintText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.isBorderline) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }

                            Surface(
                                shape = PillShape,
                                color = when (entry.predictedGrade) {
                                    5 -> MaterialTheme.colorScheme.primaryContainer
                                    4 -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.errorContainer
                                },
                                modifier = Modifier.size(width = 36.dp, height = 28.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${entry.predictedGrade}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = when (entry.predictedGrade) {
                                            5 -> MaterialTheme.colorScheme.onPrimaryContainer
                                            4 -> MaterialTheme.colorScheme.onSecondaryContainer
                                            else -> MaterialTheme.colorScheme.onErrorContainer
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shape = PillShape) {
                Text("Закрыть")
            }
        }
    )
}

@Composable
private fun ForecastCountChip(
    label: String,
    highlight: Boolean
) {
    Surface(
        shape = PillShape,
        color = if (highlight) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (highlight) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}
