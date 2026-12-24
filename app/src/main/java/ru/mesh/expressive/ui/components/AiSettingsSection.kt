package ru.mesh.expressive.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.local.ExternalAiTarget
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.feature.cdz.CdzAccuracyErrorInjector
import ru.mesh.expressive.feature.cdz.CdzMagicSettingsPanel
import ru.mesh.expressive.ui.theme.PillShape

/**
 * Компактная секция настроек ЦДЗ: коллажи 2×2, JSON из буфера/файла, выбор внешнего ИИ,
 * шаблоны точности/времени сдачи и авто-сбор звёзд.
 */
internal fun LazyListScope.cdzCollageAndExternalAiSettingsItems(
    settings: VibeAdvancedSettings,
    onUpdateSettings: ((VibeAdvancedSettings) -> VibeAdvancedSettings) -> Unit,
) {
    item(key = "cdz_collage_external_ai_section") {
        val context = LocalContext.current
        var cdzTimingSettings by remember { mutableStateOf(CdzAccuracyErrorInjector.load(context)) }
        var customUrlDraft by remember(settings.customExternalAiUrl) {
            mutableStateOf(settings.customExternalAiUrl)
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "ЦДЗ: коллажи и внешний ИИ",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 6.dp),
            )

            // 1. Внешний ИИ (уведомление коллажа + промпты уроков/оценок/меню)
            CdzSettingsCard(index = 0, count = 3) {
                CdzExternalAiPickerBlock(
                    settings = settings,
                    customUrlDraft = customUrlDraft,
                    onCustomUrlDraftChange = { next ->
                        customUrlDraft = next
                        onUpdateSettings { it.copy(customExternalAiUrl = next.trim()) }
                    },
                    onSelectTarget = { target ->
                        onUpdateSettings { it.copy(preferredExternalAi = target) }
                    },
                )
            }

            // 2. Шаблоны точности и времени сдачи ЦДЗ
            CdzSettingsCard(index = 1, count = 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CdzSettingsIconBadge(icon = Icons.Rounded.AutoAwesomeMotion, accent = true)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Точность и время сдачи ЦДЗ",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Применяются при сдаче JSON в ДЗ. Подарки и Турниры всегда сдаются на 100% без задержки.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                CdzMagicSettingsPanel(
                    settings = cdzTimingSettings,
                    onSettingsChange = { updated ->
                        cdzTimingSettings = updated
                        CdzAccuracyErrorInjector.save(context, updated)
                    },
                    title = "Шаблоны точности и таймера",
                )
            }

            // 3. Авто-сбор звёзд в Подарках и Турнирах
            CdzSettingsCard(index = 2, count = 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CdzSettingsIconBadge(
                            icon = Icons.Rounded.Star,
                            accent = settings.autoClaimStarsEnabled,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "Авто-сбор звёзд в Подарках и Турнирах",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Автоматически забирать ежедневный подарок, готовые задания и награды турниров после синхронизации и сдачи ЦДЗ",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = settings.autoClaimStarsEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(autoClaimStarsEnabled = enabled) }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CdzExternalAiPickerBlock(
    settings: VibeAdvancedSettings,
    customUrlDraft: String,
    onCustomUrlDraftChange: (String) -> Unit,
    onSelectTarget: (ExternalAiTarget) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CdzSettingsIconBadge(icon = Icons.Rounded.OpenInNew, accent = true)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Внешний ИИ для коллажей и промптов",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Открывается по кнопке в уведомлении после сборки коллажей 2×2, а также при разборе уроков, оценок и голосовом конспекте",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ExternalAiTarget.entries.forEach { target ->
                FilterChip(
                    selected = settings.preferredExternalAi == target,
                    onClick = { onSelectTarget(target) },
                    label = {
                        Text(
                            text = target.label,
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                    shape = PillShape,
                )
            }
        }

        AnimatedVisibility(
            visible = settings.preferredExternalAi == ExternalAiTarget.CUSTOM,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            OutlinedTextField(
                value = customUrlDraft,
                onValueChange = onCustomUrlDraftChange,
                label = { Text("Свой URL внешнего ИИ") },
                placeholder = { Text("https://chatgpt.com/") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Text(
            text = "Откроется: ${settings.resolveExternalAiUrl()}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CdzSettingsCard(
    index: Int,
    count: Int,
    content: @Composable () -> Unit,
) {
    val shape = when {
        count <= 1 -> RoundedCornerShape(24.dp)
        index == 0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
        index == count - 1 -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
        else -> RoundedCornerShape(6.dp)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun CdzSettingsIconBadge(
    icon: ImageVector,
    accent: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (accent) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.secondaryContainer
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accent) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp),
        )
    }
}
