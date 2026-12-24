package ru.mesh.expressive.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.model.HomeworkItem
import ru.mesh.expressive.util.HomeworkTtsPlayer

/** «Аудио-ДЗ в дорогу»: sequential offline voice reading of homework items. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkTtsSheet(
    homeworkList: List<HomeworkItem>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val player = remember { HomeworkTtsPlayer(context) }

    DisposableEffect(player, lifecycleOwner) {
        lifecycleOwner.lifecycle.addObserver(player)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(player)
            player.release()
        }
    }
    LaunchedEffect(homeworkList) { player.load(homeworkList) }

    val state by player.state.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(state.currentIndex) {
        if (homeworkList.isNotEmpty()) listState.animateScrollToItem(state.currentIndex.coerceIn(0, homeworkList.lastIndex))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Аудио-ДЗ в дорогу", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            val subtitle = when {
                state.isLanguageMissing -> "Русский голос не установлен в системных настройках озвучки"
                homeworkList.isEmpty() -> "Нет заданий для озвучки"
                !state.isReady -> "Подготовка голосового движка…"
                state.isFinished -> "Озвучка завершена"
                else -> "Задание ${state.currentIndex + 1} из ${state.total}"
            }
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(homeworkList, key = { i, hw -> "${hw.id}_$i" }) { index, hw ->
                    val isCurrent = index == state.currentIndex
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { player.jumpTo(index) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                hw.subject,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                HomeworkTtsPlayer.stripHtml(hw.description).ifBlank { "—" },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = { player.cycleSpeed() },
                    label = { Text("${state.speed}x".replace(".0x", ".0x")) }
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = { player.previous() }, enabled = state.currentIndex > 0) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Предыдущее")
                    }
                    FilledIconButton(
                        onClick = { player.togglePlayPause() },
                        enabled = state.isReady && homeworkList.isNotEmpty(),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Пауза" else "Играть"
                        )
                    }
                    IconButton(onClick = { player.next() }, enabled = state.currentIndex < state.total - 1) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Следующее")
                    }
                }
            }
        }
    }
}
