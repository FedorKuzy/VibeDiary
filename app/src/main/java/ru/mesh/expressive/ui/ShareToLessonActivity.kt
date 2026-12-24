package ru.mesh.expressive.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.ui.theme.MeshExpressiveTheme
import ru.mesh.expressive.ui.viewmodel.MainTab
import ru.mesh.expressive.ui.widgets.WidgetExtras
import ru.mesh.expressive.util.DateUtils
import ru.mesh.expressive.util.ScheduleExportHelper
import java.io.File
import java.time.LocalDate

data class ShareLessonDayGroup(
    val dateIso: String,
    val label: String,
    val lessons: List<LessonScheduleItem>
)

data class SharedPayload(
    val text: String,
    val imageUri: Uri?
) {
    val isEmpty: Boolean get() = text.isBlank() && imageUri == null
}

/**
 * Lightweight Android Share target («В заметку к уроку») receiving text or images
 * from Telegram / VK / Gallery and attaching them directly to a cached school lesson.
 */
class ShareToLessonActivity : ComponentActivity() {

    private lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        sessionManager = SessionManager(applicationContext)

        val payload = extractSharedPayload(intent)
        if (payload.isEmpty) {
            Toast.makeText(this, "Нечего сохранить в заметку", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val dayGroups = loadCandidateDayGroups(sessionManager)
        val existingNotes = sessionManager.getAllLessonNotes()

        setContent {
            val darkTheme = when (sessionManager.themeMode) {
                "DARK" -> true
                "LIGHT" -> false
                else -> isSystemInDarkTheme()
            }
            MeshExpressiveTheme(
                darkTheme = darkTheme,
                dynamicColor = sessionManager.isMonetEnabled,
                amoledDark = sessionManager.isAmoledDark,
                accentId = sessionManager.accentPresetId,
                customAccentArgb = sessionManager.customAccentArgb,
                wallpaperAccentArgb = sessionManager.wallpaperAccentArgb
            ) {
                var isSaving by remember { mutableStateOf(false) }

                ShareToLessonScreen(
                    payload = payload,
                    dayGroups = dayGroups,
                    existingNotes = existingNotes,
                    isSaving = isSaving,
                    onSelectLesson = { group, lesson ->
                        if (!isSaving) {
                            isSaving = true
                            savePayloadToLesson(group, lesson, payload)
                        }
                    },
                    onOpenDiary = {
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                putExtra(WidgetExtras.EXTRA_TARGET_TAB, MainTab.SCHEDULE.name)
                            }
                        )
                        finish()
                    },
                    onClose = { finish() }
                )
            }
        }
    }

    private fun savePayloadToLesson(
        dayGroup: ShareLessonDayGroup,
        lesson: LessonScheduleItem,
        payload: SharedPayload
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            val key = ScheduleExportHelper.buildLessonNoteKey(lesson, fallbackDate = dayGroup.dateIso)
            val (prevText, prevPhoto) = sessionManager.getLessonNote(key)

            val updatedText = if (payload.text.isNotBlank()) {
                if (prevText.isBlank()) payload.text.trim()
                else "${prevText.trim()}\n${payload.text.trim()}"
            } else {
                prevText
            }

            var updatedPhoto = prevPhoto
            var imageCopyFailed = false
            if (payload.imageUri != null) {
                val copiedPath = copySharedImageToNotesDir(payload.imageUri)
                if (!copiedPath.isNullOrBlank()) {
                    updatedPhoto = copiedPath
                } else {
                    imageCopyFailed = true
                }
            }

            if (!imageCopyFailed || updatedText != prevText) {
                sessionManager.saveLessonNote(key, updatedText, updatedPhoto)
            }

            withContext(Dispatchers.Main) {
                val message = when {
                    imageCopyFailed && updatedText == prevText -> "Не удалось прочитать изображение"
                    imageCopyFailed -> "Текст сохранён, но фото не удалось скопировать"
                    else -> "Сохранено в заметку: ${lesson.subject}"
                }
                Toast.makeText(this@ShareToLessonActivity, message, Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun copySharedImageToNotesDir(uri: Uri): String? = runCatching {
        val dir = File(filesDir, "lesson_notes").apply { mkdirs() }
        val mime = contentResolver.getType(uri).orEmpty().lowercase()
        val ext = when {
            "png" in mime -> "png"
            "webp" in mime -> "webp"
            else -> "jpg"
        }
        val dest = File(dir, "note_${System.currentTimeMillis()}.$ext")
        contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: return@runCatching null
        dest.takeIf { it.exists() && it.length() > 0L }?.absolutePath
    }.getOrNull()

    private fun extractSharedPayload(intent: Intent?): SharedPayload {
        if (intent == null || intent.action != Intent.ACTION_SEND) {
            return SharedPayload("", null)
        }
        val textExtra = (
            intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ).orEmpty().trim()

        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        } ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri

        val isImageIntent = intent.type?.startsWith("image/") == true ||
            (streamUri != null && contentResolver.getType(streamUri)?.startsWith("image/") == true)

        return SharedPayload(
            text = textExtra,
            imageUri = if (isImageIntent) streamUri else null
        )
    }

    companion object {
        internal fun loadCandidateDayGroups(
            sessionManager: SessionManager,
            today: LocalDate = LocalDate.now()
        ): List<ShareLessonDayGroup> {
            val weekMap = sessionManager.cachedWeekSchedule.orEmpty()
            val todayIso = today.toString()
            val tomorrowIso = today.plusDays(1).toString()

            val todayLessons = (weekMap[todayIso]?.takeIf { it.isNotEmpty() }
                ?: sessionManager.cachedScheduleToday.orEmpty())
                .filter { !it.isCanceled }
                .sortedWith(compareBy({ it.lessonNumber }, { it.startTime }))

            val tomorrowRaw = weekMap[tomorrowIso]?.takeIf { it.isNotEmpty() }
                ?: sessionManager.cachedScheduleTomorrow.orEmpty()

            val nextSchoolEntry = if (tomorrowRaw.any { !it.isCanceled }) {
                tomorrowIso to tomorrowRaw
            } else {
                weekMap.entries
                    .filter { (dateKey, list) ->
                        dateKey > todayIso && list.any { !it.isCanceled }
                    }
                    .minByOrNull { it.key }
                    ?.let { it.key to it.value }
            }

            val groups = mutableListOf<ShareLessonDayGroup>()
            if (todayLessons.isNotEmpty()) {
                groups += ShareLessonDayGroup(
                    dateIso = todayIso,
                    label = "Сегодня",
                    lessons = todayLessons
                )
            }
            if (nextSchoolEntry != null) {
                val (nextDate, nextList) = nextSchoolEntry
                val filtered = nextList
                    .filter { !it.isCanceled }
                    .sortedWith(compareBy({ it.lessonNumber }, { it.startTime }))
                if (filtered.isNotEmpty()) {
                    val label = if (nextDate == tomorrowIso) {
                        "Завтра"
                    } else {
                        DateUtils.formatRelativeDate(nextDate).ifBlank { nextDate }
                    }
                    groups += ShareLessonDayGroup(
                        dateIso = nextDate,
                        label = label,
                        lessons = filtered
                    )
                }
            }
            return groups
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareToLessonScreen(
    payload: SharedPayload,
    dayGroups: List<ShareLessonDayGroup>,
    existingNotes: Map<String, Pair<String, String>>,
    isSaving: Boolean,
    onSelectLesson: (ShareLessonDayGroup, LessonScheduleItem) -> Unit,
    onOpenDiary: () -> Unit,
    onClose: () -> Unit
) {
    var selectedDayIndex by remember(dayGroups) { mutableIntStateOf(0) }
    val activeGroup = dayGroups.getOrNull(selectedDayIndex)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "В заметку к уроку",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Выберите урок из расписания",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onClose, enabled = !isSaving) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SharePreviewBanner(payload = payload)

            if (dayGroups.isEmpty() || activeGroup == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "Нет кэшированного расписания",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Откройте дневник хотя бы один раз, чтобы загрузить уроки на сегодня и завтра.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = onOpenDiary) {
                            Text("Открыть VibeДневник")
                        }
                    }
                }
            } else {
                if (dayGroups.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        dayGroups.forEachIndexed { index, group ->
                            FilterChip(
                                selected = selectedDayIndex == index,
                                onClick = { selectedDayIndex = index },
                                label = { Text(group.label) },
                                enabled = !isSaving
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = activeGroup.lessons,
                        key = { "${activeGroup.dateIso}_${it.id}_${it.lessonNumber}_${it.startTime}" }
                    ) { lesson ->
                        val noteKey = ScheduleExportHelper.buildLessonNoteKey(
                            lesson = lesson,
                            fallbackDate = activeGroup.dateIso
                        )
                        val existing = existingNotes[noteKey]
                        val hasExistingNote = existing != null &&
                            (existing.first.isNotBlank() || existing.second.isNotBlank())

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable(enabled = !isSaving) {
                                    onSelectLesson(activeGroup, lesson)
                                },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${lesson.lessonNumber}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = lesson.subject,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val timeRange = listOf(
                                        lesson.startTime.take(5),
                                        lesson.endTime.take(5)
                                    ).filter { it.isNotBlank() }.joinToString("–")
                                    val roomPart = lesson.room.takeIf { it.isNotBlank() && it != "—" }
                                        ?.let { " • каб. $it" }
                                        .orEmpty()
                                    Text(
                                        text = "$timeRange$roomPart",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (hasExistingNote) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Уже есть заметка",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkAdd,
                                    contentDescription = "Добавить в заметку",
                                    tint = MaterialTheme.colorScheme.primary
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
private fun SharePreviewBanner(payload: SharedPayload) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (payload.imageUri != null) {
                Image(
                    painter = rememberAsyncImagePainter(model = payload.imageUri),
                    contentDescription = "Прикреплённое фото",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.EditNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (payload.imageUri != null) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = when {
                            payload.imageUri != null && payload.text.isNotBlank() -> "Фото и текст"
                            payload.imageUri != null -> "Изображение к уроку"
                            else -> "Текст в заметку"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                if (payload.text.isNotBlank()) {
                    Text(
                        text = payload.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = "Фотография будет сохранена в локальную заметку урока",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                        maxLines = 2
                    )
                }
            }
        }
    }
}
