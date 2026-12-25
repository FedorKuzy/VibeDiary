package ru.mesh.expressive.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.local.FriendLessonEntry
import ru.mesh.expressive.data.local.FriendScheduleProfile
import ru.mesh.expressive.data.local.FriendScheduleStore
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import java.time.LocalDate

@Composable
fun FriendScheduleScreen(viewModel: MeshMainViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val friends by FriendScheduleStore.friends.collectAsState()

    LaunchedEffect(Unit) {
        FriendScheduleStore.load(context)
    }

    var selectedFriendId by remember(friends) { mutableStateOf(friends.firstOrNull()?.id) }
    val activeFriend = friends.firstOrNull { it.id == selectedFriendId } ?: friends.firstOrNull()
    var selectedDay by remember { mutableIntStateOf(LocalDate.now().dayOfWeek.value.coerceIn(1, 6)) }

    var showNewFriendDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var editingLesson by remember { mutableStateOf<FriendLessonEntry?>(null) }
    var showAddLessonDialog by remember { mutableStateOf(false) }

    val myDayLessons = remember(weekSchedule, selectedDay) {
        weekSchedule.entries
            .firstOrNull { (dateKey, _) ->
                runCatching { LocalDate.parse(dateKey.take(10)).dayOfWeek.value }.getOrNull() == selectedDay
            }
            ?.value
            .orEmpty()
            .filter { !it.isCanceled }
            .sortedBy { it.startTime }
    }

    val comparison = remember(activeFriend, myDayLessons, selectedDay) {
        activeFriend?.let { FriendScheduleStore.compareDay(selectedDay, myDayLessons, it) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "actions_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showNewFriendDialog = true },
                        shape = PillShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Новый друг")
                    }
                    OutlinedButton(
                        onClick = { showImportDialog = true },
                        shape = PillShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Импорт кода")
                    }
                }
            }

            if (friends.isNotEmpty()) {
                item(key = "friends_chips") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        friends.forEach { fr ->
                            FilterChip(
                                selected = fr.id == activeFriend?.id,
                                onClick = { selectedFriendId = fr.id },
                                label = { Text(fr.name) },
                                leadingIcon = { Icon(Icons.Rounded.Group, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                shape = PillShape
                            )
                        }
                    }
                }
            }

            item(key = "my_code_export") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Код моего расписания", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "Отправь другу без сервера и без личных данных",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = {
                                val myProfile = FriendScheduleStore.createProfileFromMySchedule("Друг", weekSchedule)
                                val code = FriendScheduleStore.exportShareCode(myProfile)
                                clipboard.setText(AnnotatedString(code))
                                Toast.makeText(context, "Код расписания скопирован!", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Копия")
                        }
                    }
                }
            }

            if (activeFriend == null) {
                item(key = "empty_friend") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("Добавь расписание друга", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Создай вручную или вставь код друга, чтобы сравнивать уроки, искать общие окна и редактировать расписание в любой момент.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                item(key = "active_friend_header") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(activeFriend.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "Уроков в профиле: ${activeFriend.lessons.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    val code = FriendScheduleStore.exportShareCode(activeFriend)
                                    clipboard.setText(AnnotatedString(code))
                                    Toast.makeText(context, "Код ${activeFriend.name} скопирован", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Скопировать код")
                            }
                            IconButton(
                                onClick = {
                                    FriendScheduleStore.deleteFriend(context, activeFriend.id)
                                    selectedFriendId = friends.firstOrNull { it.id != activeFriend.id }?.id
                                }
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Удалить друга", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                item(key = "day_selector") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (1..6).forEach { dow ->
                            FilterChip(
                                selected = selectedDay == dow,
                                onClick = { selectedDay = dow },
                                label = { Text(FriendScheduleStore.dayNameShort(dow)) },
                                shape = PillShape
                            )
                        }
                    }
                }

                if (comparison != null && (comparison.sharedFreeWindows.isNotEmpty() || comparison.matchingSubjects.isNotEmpty())) {
                    item(key = "comparison_summary") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Сравнение на ${FriendScheduleStore.dayNameFull(selectedDay).lowercase()}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (comparison.sharedFreeWindows.isNotEmpty()) {
                                    Text(
                                        text = "Общие окна: " + comparison.sharedFreeWindows.joinToString(", ") {
                                            "${it.startTime}–${it.endTime} (${it.durationMinutes} мин)"
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                if (comparison.matchingSubjects.isNotEmpty()) {
                                    Text(
                                        text = "Общие предметы: ${comparison.matchingSubjects.joinToString(", ")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                comparison.bothFinishAt?.let { end ->
                                    Text(
                                        text = "Оба освобождаетесь к $end",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                val dayLessons = activeFriend.lessons.filter { it.dayOfWeek == selectedDay }
                item(key = "friend_lessons_title") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Уроки ${activeFriend.name} (${dayLessons.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = { showAddLessonDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Добавить урок")
                        }
                    }
                }

                items(dayLessons, key = { it.id }) { lesson ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.width(56.dp)) {
                                Text(lesson.startTime, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Text(lesson.endTime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(lesson.subject, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                val details = listOfNotNull(
                                    lesson.room.takeIf { it.isNotBlank() }?.let { "каб. $it" },
                                    lesson.teacher.takeIf { it.isNotBlank() }
                                ).joinToString(" • ")
                                if (details.isNotBlank()) {
                                    Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { editingLesson = lesson }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Редактировать", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { FriendScheduleStore.deleteLesson(context, activeFriend.id, lesson.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                if (myDayLessons.isNotEmpty()) {
                    item(key = "my_day_comparison_header") {
                        Text(
                            text = "Твои уроки в этот день (${myDayLessons.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(myDayLessons.indices.toList(), key = { "my_$selectedDay" + "_$it" }) { idx ->
                        val mine = myDayLessons[idx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("${mine.startTime}–${mine.endTime}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(mine.subject, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            if (mine.room.isNotBlank()) {
                                Text("каб. ${mine.room}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        if (activeFriend != null) {
            FloatingActionButton(
                onClick = { showAddLessonDialog = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 104.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Добавить урок")
            }
        }
    }

    if (showNewFriendDialog) {
        var name by remember { mutableStateOf("") }
        var copyMine by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showNewFriendDialog = false },
            title = { Text("Добавить друга") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Имя или ник") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChip(
                        selected = copyMine,
                        onClick = { copyMine = !copyMine },
                        label = { Text("Скопировать моё расписание как шаблон") }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val created = if (copyMine) {
                        FriendScheduleStore.createProfileFromMySchedule(name.ifBlank { "Друг" }, weekSchedule)
                    } else {
                        FriendScheduleProfile(name = name.ifBlank { "Друг" })
                    }
                    FriendScheduleStore.upsertFriend(context, created)
                    selectedFriendId = created.id
                    showNewFriendDialog = false
                }) { Text("Создать") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFriendDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showImportDialog) {
        var rawCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Импорт по коду") },
            text = {
                OutlinedTextField(
                    value = rawCode,
                    onValueChange = { rawCode = it },
                    label = { Text("Вставь код VIBE_SCHED_V1:...") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    FriendScheduleStore.importShareCode(rawCode)
                        .onSuccess { imported ->
                            FriendScheduleStore.upsertFriend(context, imported)
                            selectedFriendId = imported.id
                            Toast.makeText(context, "Импортировано: ${imported.name} (${imported.lessons.size} ур.)", Toast.LENGTH_SHORT).show()
                            showImportDialog = false
                        }
                        .onFailure {
                            Toast.makeText(context, "Неверный код расписания", Toast.LENGTH_SHORT).show()
                        }
                }) { Text("Импортировать") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Отмена") }
            }
        )
    }

    val lessonToEdit = editingLesson
    if ((showAddLessonDialog || lessonToEdit != null) && activeFriend != null) {
        var subj by remember(lessonToEdit) { mutableStateOf(lessonToEdit?.subject.orEmpty()) }
        var start by remember(lessonToEdit) { mutableStateOf(lessonToEdit?.startTime ?: "08:30") }
        var end by remember(lessonToEdit) { mutableStateOf(lessonToEdit?.endTime ?: "09:15") }
        var room by remember(lessonToEdit) { mutableStateOf(lessonToEdit?.room.orEmpty()) }
        var teacher by remember(lessonToEdit) { mutableStateOf(lessonToEdit?.teacher.orEmpty()) }
        AlertDialog(
            onDismissRequest = {
                showAddLessonDialog = false
                editingLesson = null
            },
            title = { Text(if (lessonToEdit == null) "Новый урок (${FriendScheduleStore.dayNameShort(selectedDay)})" else "Редактировать урок") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = subj, onValueChange = { subj = it }, label = { Text("Предмет") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Начало") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("Конец") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("Кабинет") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("Учитель (по желанию)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val updated = (lessonToEdit ?: FriendLessonEntry(dayOfWeek = selectedDay, startTime = start, endTime = end, subject = subj))
                        .copy(
                            dayOfWeek = lessonToEdit?.dayOfWeek ?: selectedDay,
                            subject = subj.ifBlank { "Урок" },
                            startTime = start,
                            endTime = end,
                            room = room,
                            teacher = teacher
                        )
                    FriendScheduleStore.upsertLesson(context, activeFriend.id, updated)
                    showAddLessonDialog = false
                    editingLesson = null
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddLessonDialog = false
                    editingLesson = null
                }) { Text("Отмена") }
            }
        )
    }
}
