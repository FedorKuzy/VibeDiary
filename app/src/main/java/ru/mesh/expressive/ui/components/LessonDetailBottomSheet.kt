package ru.mesh.expressive.ui.components

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import ru.mesh.expressive.ui.components.Button
import ru.mesh.expressive.ui.components.FilledTonalButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.AcademicClassRankItem
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkDateFormatter
import ru.mesh.expressive.feature.marks.ClassWorkInferenceResult
import ru.mesh.expressive.feature.marks.ClassWorkInferenceStatus
import ru.mesh.expressive.feature.marks.GradeRescueAndPointsHelper
import ru.mesh.expressive.feature.marks.InferenceConfidence
import ru.mesh.expressive.feature.marks.InferredClassmateWorkMark
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.ScheduleChangeDetector

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonDetailBottomSheet(viewModel: MeshMainViewModel) {
    val selectedLesson by viewModel.selectedLessonForDetails.collectAsState()
    val isLoading by viewModel.isLessonDetailsLoading.collectAsState()
    val isUploadingWorkPhoto by viewModel.isUploadingWorkPhoto.collectAsState()
    val uploadedWorkPhotosMap by viewModel.uploadedWorkPhotos.collectAsState()
    val workPhotoUploadError by viewModel.workPhotoUploadError.collectAsState()
    val context = LocalContext.current
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    LaunchedEffect(context) {
        VibeAdvancedSettingsStore.load(context)
    }
    val coroutineScope = rememberCoroutineScope()

    var pendingCameraUriStr by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var isBuildingPdf by remember { mutableStateOf(false) }
    var pendingBuiltPdf by remember { mutableStateOf<ru.mesh.expressive.util.BuiltHomeworkPdf?>(null) }
    var activeNoteKeyForPicker by remember { mutableStateOf<String?>(null) }
    var notePhotoUpdateTick by remember { mutableIntStateOf(0) }

    // #7: Голосовой конспект урока -> ИИ-чат (Antigravity overlay)
    var showVoiceSummarySheet by remember { mutableStateOf(false) }
    LaunchedEffect(selectedLesson?.id) {
        showVoiceSummarySheet = false
    }

    val lessonNotePhotoPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        val key = activeNoteKeyForPicker
        activeNoteKeyForPicker = null
        if (uri != null && key != null) {
            coroutineScope.launch(Dispatchers.IO) {
                val destPath = runCatching {
                    val dir = java.io.File(context.filesDir, "lesson_notes").apply { mkdirs() }
                    val dest = java.io.File(dir, "note_${System.currentTimeMillis()}.jpg")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@runCatching null
                    dest.takeIf { it.exists() && it.length() > 0L }?.absolutePath
                }.getOrNull()
                withContext(Dispatchers.Main) {
                    if (!destPath.isNullOrBlank()) {
                        val prevText = viewModel.sessionManager.getLessonNote(key).first
                        viewModel.sessionManager.saveLessonNote(key, prevText, destPath)
                        viewModel.notifyLessonNoteUpdated()
                        notePhotoUpdateTick++
                    } else {
                        android.widget.Toast.makeText(
                            context,
                            "Не удалось прикрепить фото",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }

    val pdfPhotoPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(12)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val subjectName = selectedLesson?.subject.orEmpty()
            isBuildingPdf = true
            coroutineScope.launch {
                val res = withContext(Dispatchers.IO) {
                    ru.mesh.expressive.util.PdfHomeworkBuilder.buildCompressedPdfFromImages(
                        context = context,
                        imageUris = uris,
                        lessonSubject = subjectName
                    )
                }
                isBuildingPdf = false
                res.onSuccess { built ->
                    pendingBuiltPdf = built
                }.onFailure { err ->
                    android.widget.Toast.makeText(
                        context,
                        err.localizedMessage ?: "Не удалось собрать PDF",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val photoPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val lessonId = selectedLesson?.id?.replace("ev_", "")?.substringBefore("_")?.toLongOrNull()
        android.util.Log.d("MeshWorkPhoto", "PhotoPicker result: uri=$uri lessonId=$lessonId")
        if (uri != null && lessonId != null) {
            viewModel.uploadLessonWorkPhoto(lessonId, uri, context)
        }
    }

    val cameraLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.TakePicture()
    ) { success ->
        val lessonId = selectedLesson?.id?.replace("ev_", "")?.substringBefore("_")?.toLongOrNull()
        val uri = pendingCameraUriStr?.let { Uri.parse(it) }
        android.util.Log.d("MeshWorkPhoto", "TakePicture result: success=$success uri=$uri lessonId=$lessonId")
        if (success && uri != null && lessonId != null) {
            viewModel.uploadLessonWorkPhoto(lessonId, uri, context)
        }
        pendingCameraUriStr = null
    }

        if (selectedLesson != null) {
        val lesson = selectedLesson!!

        pendingBuiltPdf?.let { pdf ->
            AlertDialog(
                onDismissRequest = { pendingBuiltPdf = null },
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.PictureAsPdf,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                title = { Text("PDF тетради готов", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Страниц: ${pdf.pageCount} • Размер: ${pdf.readableSize} (сжато под лимит МЭШ).",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Файл: ${pdf.fileName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                coroutineScope.launch {
                                    val savedName = withContext(Dispatchers.IO) {
                                        ru.mesh.expressive.util.PdfHomeworkBuilder.copyPdfToDownloads(context, pdf)
                                    }
                                    val msg = if (savedName != null) {
                                        "Сохранено в Downloads/MeshExpressive/$savedName"
                                    } else {
                                        "Не удалось сохранить PDF"
                                    }
                                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = PillShape,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Сохранить копию в Загрузки")
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val lessonId = lesson.id.replace("ev_", "").substringBefore("_").toLongOrNull()
                            pendingBuiltPdf = null
                            if (lessonId != null) {
                                viewModel.uploadLessonWorkPhoto(lessonId, pdf.fileUri, context)
                                android.widget.Toast.makeText(
                                    context,
                                    "Загружаем PDF (${pdf.readableSize}) на урок...",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                android.widget.Toast.makeText(context, "Не удалось определить урок", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = PillShape
                    ) {
                        Text("Отправить на урок")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingBuiltPdf = null }, shape = PillShape) {
                        Text("Отмена")
                    }
                }
            )
        }
        val isLiquidGlass = LocalBlurredWallpaper.current.liquidGlass
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeLessonDetails() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            windowInsets = WindowInsets(0, 0, 0, 0),
            shape = ExpressiveBottomSheetShape,
            containerColor = if (isLiquidGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
            dragHandle = if (isLiquidGlass) null else {
                {
                    BottomSheetDefaults.DragHandle(
                        width = 32.dp,
                        height = 4.dp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    )
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isLiquidGlass) {
                            Modifier
                                .cardBackdropBlur(ExpressiveBottomSheetShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.36f))
                                .padding(top = 18.dp)
                        } else {
                            Modifier
                        }
                    )
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                val (normalizedLessonFiles, normalizedLessonTests) = remember(lesson.fileMaterials, lesson.testMaterials) {
                    ru.mesh.expressive.data.repository.partitionTestAndFileMaterials(
                        lesson.fileMaterials,
                        lesson.testMaterials
                    )
                }

                // Hero Header (M3 Expressive)
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.MenuBook,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Text(
                                text = lesson.subject,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )

                            val hasMarkOrPoint = lesson.marks.isNotEmpty() || lesson.mark != null || lesson.isPoint || !lesson.rawMark.isNullOrBlank()
                            if (hasMarkOrPoint) {
                                val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current
                                if (lesson.marks.size > 1) {
                                    val badgeSize = if (lesson.marks.size > 2) 44.dp else 52.dp
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        lesson.marks.forEach { markItem ->
                                            val isPoint = markItem.isPoint || markItem.rawValue.endsWith(".") || markItem.rawValue == "."
                                            val baseMarkText = formatMarkBadgeText(
                                                rawValue = markItem.rawValue,
                                                numericValue = markItem.value,
                                                isPoint = isPoint,
                                                isExpired = markItem.isPointExpired,
                                                effectiveValue = markItem.effectiveValue
                                            )
                                            val weightSuper = if (markItem.weight > 1.0) formatWeightSuperscript(markItem.weight) else ""
                                            val markText = "$baseMarkText$weightSuper"
                                            val (markBg, markFg, _) = getMarkPlaqueColors(
                                                rawValue = markItem.rawValue,
                                                numericValue = markItem.value,
                                                isPoint = isPoint,
                                                isExpired = markItem.isPointExpired,
                                                isDark = isDark
                                            )
                                            val badgeFontSize = when {
                                                markText.length >= 4 -> 13.sp
                                                markText.length == 3 -> 15.sp
                                                markText.length == 2 -> 18.sp
                                                else -> 22.sp
                                            }

                                            Surface(
                                                shape = M3Cookie7Shape(points = 8),
                                                color = markBg,
                                                modifier = Modifier
                                                    .size(badgeSize)
                                                    .clip(M3Cookie7Shape(points = 8))
                                                    .clickable {
                                                        viewModel.openMarkDetails(markItem)
                                                    }
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = markText,
                                                        fontSize = badgeFontSize,
                                                        fontWeight = FontWeight.Bold,
                                                        color = markFg,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    val isPoint = lesson.isPoint || lesson.rawMark?.endsWith(".") == true || lesson.rawMark == "."
                                    val baseMarkText = formatMarkBadgeText(
                                        rawValue = lesson.rawMark,
                                        numericValue = lesson.mark,
                                        isPoint = isPoint,
                                        isExpired = lesson.isPointExpired,
                                        effectiveValue = lesson.mark ?: 0
                                    )
                                    val weightVal = lesson.marks.firstOrNull()?.weight ?: lesson.markWeight
                                    val weightSuper = if (weightVal > 1.0) formatWeightSuperscript(weightVal) else ""
                                    val markText = "$baseMarkText$weightSuper"
                                    val (markBg, markFg, _) = getMarkPlaqueColors(
                                        rawValue = lesson.rawMark,
                                        numericValue = lesson.mark,
                                        isPoint = isPoint,
                                        isExpired = lesson.isPointExpired,
                                        isDark = isDark
                                    )
                                    val badgeFontSize = when {
                                        markText.length >= 4 -> 13.sp
                                        markText.length == 3 -> 15.sp
                                        markText.length == 2 -> 18.sp
                                        else -> 22.sp
                                    }

                                    Surface(
                                        shape = M3Cookie7Shape(points = 8),
                                        color = markBg,
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(M3Cookie7Shape(points = 8))
                                            .clickable {
                                                viewModel.openMarkDetails(lesson)
                                            }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = markText,
                                                fontSize = badgeFontSize,
                                                fontWeight = FontWeight.Bold,
                                                color = markFg,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        val hasTime = lesson.startTime.isNotBlank() && lesson.endTime.isNotBlank()
                        val hasRoom = lesson.room.isNotBlank()
                        val hasTeacher = lesson.teacherName.isNotBlank() && lesson.teacherName != "Учитель"
                        val isControlWork = lesson.isControlWork ||
                            lesson.lessonFormName?.contains("Контрольн", ignoreCase = true) == true
                        val isReplaced = ScheduleChangeDetector.shouldShowReplacementBadgeInUi(lesson, advSettings)
                        if (hasTime || hasRoom || hasTeacher || isControlWork || isReplaced) {
                            Spacer(modifier = Modifier.height(12.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (isReplaced) {
                                    item {
                                        val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current
                                        Surface(
                                            shape = PillShape,
                                            color = if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.SwapHoriz,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = if (isDark) ScoreOrangeDark else ScoreOrangeLight
                                                )
                                                Text(
                                                    text = "Замена учителя",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isDark) ScoreOrangeDark else ScoreOrangeLight
                                                )
                                            }
                                        }
                                    }
                                }
                                if (isControlWork) {
                                    item {
                                        val badgeText = lesson.lessonFormName?.takeIf { it.isNotBlank() }
                                            ?: "Контрольная работа"
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.errorContainer
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Assignment,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                            }
                                        }
                                    }
                                }
                                if (hasTime) {
                                    item {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Schedule,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = "${lesson.startTime} – ${lesson.endTime}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                                if (hasRoom) {
                                    item {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.MeetingRoom,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.secondary
                                                )
                                                Text(
                                                    text = lesson.room,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                if (hasTeacher) {
                                    item {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Person,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                                Text(
                                                    text = lesson.teacherName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (isLoading) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val lessonPrompt = buildString {
                                append("Помоги разобраться с уроком по предмету «${lesson.subject}».")
                                if (!lesson.topic.isNullOrBlank()) append("\nТема урока: ${lesson.topic.trim()}")
                                if (!lesson.homework.isNullOrBlank()) append("\nДомашнее задание: ${lesson.homework.trim()}")
                            }.trim()
                            viewModel.closeLessonDetails()
                            viewModel.openExternalAiWithPrompt(prompt = lessonPrompt)
                        },
                        shape = PillShape,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Внешний ИИ",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }

                    // #7: 1-tap голосовой конспект урока -> ИИ-чат
                    FilledTonalButton(
                        onClick = { showVoiceSummarySheet = true },
                        shape = PillShape,
                        modifier = Modifier.weight(1.25f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Голос → Конспект",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Сегментированная группа: Тема урока + Домашнее задание (M3 Expressive: зазор 2.dp)
                val hasTopic = !lesson.topic.isNullOrBlank()
                val lessonSegCount = if (hasTopic) 2 else 1
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (hasTopic) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = expressiveSheetSegmentShape(0, lessonSegCount),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.MenuBook,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Тема урока",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                LinkifiedText(
                                    text = lesson.topic!!,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    val hwShape = expressiveSheetSegmentShape(if (hasTopic) 1 else 0, lessonSegCount)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(hwShape)
                            .then(
                                if (!lesson.homework.isNullOrBlank()) {
                                    Modifier.clickable {
                                        val lessonIdLong = lesson.id.replace("ev_", "").substringBefore("_").toLongOrNull()
                                        viewModel.openHomeworkDetails(
                                            ru.mesh.expressive.data.model.HomeworkItem(
                                                id = lesson.id,
                                                lessonId = lessonIdLong,
                                                subject = lesson.subject,
                                                subjectId = lesson.subjectId,
                                                description = lesson.homework,
                                                date = lesson.date,
                                                dueDate = lesson.date,
                                                teacherFiles = normalizedLessonFiles.filterNot { mat ->
                                                    mat.isLessonMaterial && ru.mesh.expressive.data.repository.isExplicitDigitalTest(
                                                        type = null,
                                                        typeName = mat.typeName
                                                    )
                                                },
                                                testMaterials = normalizedLessonTests,
                                                hasDigitalTest = normalizedLessonTests.isNotEmpty(),
                                                materialsCount = normalizedLessonFiles.size + normalizedLessonTests.size
                                            )
                                        )
                                    }
                                } else Modifier
                            ),
                        shape = hwShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.EditNote,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Заданное на этот урок задание",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                if (!lesson.homework.isNullOrBlank()) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            if (!lesson.homework.isNullOrBlank()) {
                                LinkifiedText(
                                    text = lesson.homework,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            } else {
                                Text(
                                    text = "Домашнее задание на этот урок не задано",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // #6: Постоянная личная заметка к предмету / учителю
                val subjTeacherKey = remember(lesson.subject, lesson.teacherName) {
                    ru.mesh.expressive.util.SubjectTeacherNotesStore.buildKey(lesson.subject, lesson.teacherName)
                }
                var subjectTeacherNote by remember(subjTeacherKey) {
                    mutableStateOf(
                        ru.mesh.expressive.util.SubjectTeacherNotesStore.getNote(
                            context = context,
                            subject = lesson.subject,
                            teacherName = lesson.teacherName
                        )
                    )
                }
                val subjectNoteTitle = remember(lesson.subject, lesson.teacherName) {
                    val teacher = lesson.teacherName.trim()
                        .takeIf { it.isNotBlank() && it != "Учитель" && it != "Учитель предмета" }
                    if (teacher != null) "Заметка к предмету · $teacher" else "Заметка к предмету (${lesson.subject})"
                }
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PersonPin,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = subjectNoteTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        OutlinedTextField(
                            value = subjectTeacherNote,
                            onValueChange = { updated ->
                                subjectTeacherNote = updated
                                ru.mesh.expressive.util.SubjectTeacherNotesStore.saveNote(
                                    context = context,
                                    subject = lesson.subject,
                                    teacherName = lesson.teacherName,
                                    note = updated
                                )
                            },
                            placeholder = {
                                Text(
                                    text = "Особенности учителя, требования к тетради, что повторить...",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            textStyle = MaterialTheme.typography.bodyMedium,
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Офлайн-шпаргалка: компактный блок «Моя заметка к уроку» (StudyNotesStore, мгновенное сохранение)
                val studyLessonId = remember(lesson.id, lesson.date, lesson.subject, lesson.lessonNumber) {
                    ru.mesh.expressive.util.StudyNotesStore.lessonIdentifier(
                        lessonId = lesson.id,
                        date = lesson.date,
                        subject = lesson.subject,
                        lessonNumber = lesson.lessonNumber
                    )
                }
                var quickLessonStudyNote by remember(studyLessonId) {
                    mutableStateOf(
                        ru.mesh.expressive.util.StudyNotesStore.getNote(
                            context = context,
                            scope = ru.mesh.expressive.util.StudyNoteScope.LESSON,
                            identifier = studyLessonId
                        )
                    )
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ExpressiveSheetCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.StickyNote2,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Моя заметка к уроку",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (quickLessonStudyNote.isNotBlank()) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "Офлайн",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = quickLessonStudyNote,
                            onValueChange = { updated ->
                                quickLessonStudyNote = updated
                                ru.mesh.expressive.util.StudyNotesStore.saveNote(
                                    context = context,
                                    scope = ru.mesh.expressive.util.StudyNoteScope.LESSON,
                                    identifier = studyLessonId,
                                    text = updated
                                )
                            },
                            placeholder = { Text("Быстрая офлайн-заметка к уроку (сохраняется мгновенно)...") },
                            minLines = 1,
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Личная заметка, фото конспекта и экспорт в Календарь
                val noteKey = remember(lesson) {
                    ru.mesh.expressive.util.ScheduleExportHelper.buildLessonNoteKey(lesson)
                }
                val initialNotePair = remember(noteKey, notePhotoUpdateTick) {
                    viewModel.sessionManager.getLessonNote(noteKey)
                }
                var lessonNoteText by remember(noteKey) { mutableStateOf(initialNotePair.first) }
                var lessonNotePhotoPath by remember(noteKey, notePhotoUpdateTick) { mutableStateOf(initialNotePair.second) }
                var previewNotePhotoPath by remember { mutableStateOf<String?>(null) }
                val latestNoteText by rememberUpdatedState(lessonNoteText)
                val latestNotePhotoPath by rememberUpdatedState(lessonNotePhotoPath)

                LaunchedEffect(noteKey, lessonNoteText, lessonNotePhotoPath) {
                    kotlinx.coroutines.delay(250L)
                    viewModel.sessionManager.saveLessonNote(noteKey, lessonNoteText, lessonNotePhotoPath)
                    viewModel.notifyLessonNoteUpdated()
                }
                DisposableEffect(noteKey) {
                    onDispose {
                        viewModel.sessionManager.saveLessonNote(noteKey, latestNoteText, latestNotePhotoPath)
                        viewModel.notifyLessonNoteUpdated()
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ExpressiveSheetCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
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
                                    Icons.Rounded.EditNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Личная заметка и конспект",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (lessonNoteText.isNotBlank() || lessonNotePhotoPath.isNotBlank()) {
                                Surface(
                                    shape = PillShape,
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "Сохранено",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = lessonNoteText,
                            onValueChange = { lessonNoteText = it },
                            placeholder = { Text("Заметка к уроку, § учебника или что взять с собой...") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        val photoFile = remember(lessonNotePhotoPath) {
                            lessonNotePhotoPath.takeIf { it.isNotBlank() }?.let { java.io.File(it) }?.takeIf { it.exists() }
                        }
                        if (photoFile != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { previewNotePhotoPath = photoFile.absolutePath }
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(photoFile)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = "Фото конспекта",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = {
                                        runCatching {
                                            if (photoFile.parentFile?.name == "lesson_notes") {
                                                photoFile.delete()
                                            }
                                        }
                                        lessonNotePhotoPath = ""
                                        viewModel.sessionManager.saveLessonNote(noteKey, lessonNoteText, "")
                                        viewModel.notifyLessonNoteUpdated()
                                    },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(30.dp)
                                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Удалить фото",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    viewModel.sessionManager.saveLessonNote(noteKey, lessonNoteText, lessonNotePhotoPath)
                                    viewModel.notifyLessonNoteUpdated()
                                    activeNoteKeyForPicker = noteKey
                                    lessonNotePhotoPickerLauncher.launch("image/*")
                                },
                                shape = PillShape,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (photoFile != null) "Заменить фото" else "Фото конспекта",
                                    maxLines = 1
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val dateStr = lesson.date.trim().take(10).ifBlank {
                                        java.time.LocalDate.now().toString()
                                    }
                                    runCatching {
                                        context.startActivity(
                                            ru.mesh.expressive.util.ScheduleExportHelper.buildCalendarLessonIntent(
                                                lesson = lesson,
                                                dateStr = dateStr
                                            )
                                        )
                                    }.onFailure {
                                        android.widget.Toast.makeText(
                                            context,
                                            "Приложение календаря не найдено",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                shape = PillShape,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Event,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("В Календарь", maxLines = 1)
                            }
                        }
                    }
                }

                if (previewNotePhotoPath != null) {
                    var noteZoomScale by remember(previewNotePhotoPath) { mutableFloatStateOf(1f) }
                    var noteZoomOffset by remember(previewNotePhotoPath) { mutableStateOf(Offset.Zero) }
                    Dialog(
                        onDismissRequest = { previewNotePhotoPath = null },
                        properties = DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.94f))
                                .pointerInput(previewNotePhotoPath) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        val nextScale = (noteZoomScale * zoom).coerceIn(1f, 4f)
                                        noteZoomScale = nextScale
                                        noteZoomOffset = if (nextScale > 1f) noteZoomOffset + pan else Offset.Zero
                                    }
                                }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(java.io.File(previewNotePhotoPath!!))
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "Фото конспекта",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = noteZoomScale
                                        scaleY = noteZoomScale
                                        translationX = noteZoomOffset.x
                                        translationY = noteZoomOffset.y
                                    }
                            )
                            ExpressiveIconButton(
                                onClick = { previewNotePhotoPath = null },
                                tooltipText = "Закрыть",
                                containerColor = Color.Black.copy(alpha = 0.6f),
                                contentColor = Color.White,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .statusBarsPadding()
                                    .padding(16.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Место проведения (только адрес здания)
                val placeAddress = lesson.locationInfo?.takeIf { it.isNotBlank() }
                if (placeAddress != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ExpressiveSheetCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Column(modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Place,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Место проведения",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LinkifiedText(
                                text = placeAddress,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Teacher Files Card
                if (normalizedLessonFiles.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    TeacherAttachmentsSection(
                        files = normalizedLessonFiles,
                        viewModel = viewModel
                    )
                }

                // Student Work Photo Attachment Card
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ExpressiveSheetCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.AddAPhoto,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Фото работы к уроку",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (isUploadingWorkPhoto) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        }

                        val sourceItems = lesson.mergedLessons?.takeIf { it.isNotEmpty() } ?: listOf(lesson)
                        val uploadedForLesson = sourceItems.flatMap { part ->
                            val idLong = part.id.replace("ev_", "").substringBefore("_").toLongOrNull()
                            if (idLong != null) uploadedWorkPhotosMap[idLong].orEmpty() else emptyList()
                        }.distinct()
                        if (uploadedForLesson.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            uploadedForLesson.forEach { fileName ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = ScoreGreen
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = fileName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (!workPhotoUploadError.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = workPhotoUploadError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        androidx.activity.result.PickVisualMediaRequest(
                                            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                                        )
                                    )
                                },
                                enabled = !isUploadingWorkPhoto,
                                shape = PillShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (isUploadingWorkPhoto) "Загрузка..." else "Прикрепить фото")
                            }

                            ExpressiveIconButton(
                                tooltipText = "Сделать фото",
                                onClick = {
                                    val tempFile = java.io.File(
                                        context.cacheDir,
                                        "IMG_${System.currentTimeMillis()}.jpg"
                                    )
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        tempFile
                                    )
                                    pendingCameraUriStr = uri.toString()
                                    android.util.Log.d("MeshWorkPhoto", "Launching camera: uri=$uri")
                                    cameraLauncher.launch(uri)
                                },
                                enabled = !isUploadingWorkPhoto && !isBuildingPdf,
                                shape = RoundedCornerShape(16.dp),
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.CameraAlt,
                                    contentDescription = "Сделать фото",
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            ExpressiveIconButton(
                                tooltipText = "Собрать PDF из фото тетради",
                                onClick = {
                                    pdfPhotoPickerLauncher.launch(
                                        androidx.activity.result.PickVisualMediaRequest(
                                            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                                        )
                                    )
                                },
                                enabled = !isUploadingWorkPhoto && !isBuildingPdf,
                                shape = RoundedCornerShape(16.dp),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.PictureAsPdf,
                                    contentDescription = "Собрать PDF из фото",
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            ExpressiveIconButton(
                                tooltipText = "Ломанный файл",
                                onClick = {
                                    val lessonId = lesson.id.replace("ev_", "").substringBefore("_").toLongOrNull()
                                    if (lessonId != null) {
                                        val brokenUri = ru.mesh.expressive.util.FakeCameraJpegGenerator
                                            .createBrokenCameraJpegUri(context)
                                        viewModel.uploadLessonWorkPhoto(lessonId, brokenUri, context)
                                    }
                                },
                                enabled = !isUploadingWorkPhoto,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.size(48.dp),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                                ),
                                contentColor = MaterialTheme.colorScheme.error
                            ) {
                                Icon(
                                    Icons.Rounded.BrokenImage,
                                    contentDescription = "Ломанный файл",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Test Materials Card (Only Tests!)
                if (normalizedLessonTests.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ExpressiveSheetCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Quiz,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Прикрепленные тесты (ЦДЗ)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            val lessonNumericId = lesson.id.replace("ev_", "").substringBefore("_").toLongOrNull()
                            normalizedLessonTests.forEach { testMat ->
                                val testTitle = "${lesson.subject}: ${testMat.title}"
                                DigitalTestMaterialRow(
                                    testMat = testMat,
                                    onOpen = { url ->
                                        viewModel.openTestExecution(
                                            url = url,
                                            title = testTitle,
                                            homeworkEntryId = testMat.homeworkEntryId,
                                            materialUuid = testMat.materialUuid,
                                            lessonId = lessonNumericId,
                                            typeName = testMat.typeName,
                                        )
                                    },
                                    onOpenResults = { url ->
                                        viewModel.openTestResults(
                                            url = url,
                                            title = testTitle,
                                            homeworkEntryId = testMat.homeworkEntryId,
                                            materialUuid = testMat.materialUuid,
                                            lessonId = lessonNumericId
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // If Mark exists or is point, card(s) to view Mark details and class statistics
                val hasMarkCard = lesson.marks.isNotEmpty() || lesson.mark != null || lesson.isPoint || !lesson.rawMark.isNullOrBlank()
                if (hasMarkCard) {
                    if (lesson.marks.size > 1) {
                        lesson.marks.forEach { markItem ->
                            Spacer(modifier = Modifier.height(12.dp))
                            val isPt = markItem.isPoint || markItem.rawValue.endsWith(".") || markItem.rawValue == "."
                            val baseDisplayMark = when {
                                markItem.rawValue.isNotBlank() -> markItem.rawValue
                                isPt -> if (markItem.value > 0) "${markItem.value}." else "•"
                                markItem.value > 0 -> "${markItem.value}"
                                else -> "•"
                            }
                            val weightSuper = if (markItem.weight > 1.0) formatWeightSuperscript(markItem.weight) else ""
                            val displayMark = "$baseDisplayMark$weightSuper"
                            val formattedPtDate = if (isPt && !markItem.pointDate.isNullOrBlank()) {
                                ru.mesh.expressive.util.DateUtils.formatPointDate(markItem.pointDate)
                            } else null

                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.openMarkDetails(markItem)
                                    },
                                shape = ExpressiveSheetCardShape,
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isPt) ScoreOrangeContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = if (isPt) "Точка: $displayMark" else "Оценка: $displayMark",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            if (isPt) {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Surface(
                                                    shape = PillShape,
                                                    color = ScoreOrange
                                                ) {
                                                    Text(
                                                        text = "Временная",
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                        }
                                        val form = markItem.controlFormName ?: "Ответ на уроке"
                                        Text(
                                            text = "Форма: $form • Вес: ${markItem.weight}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (!formattedPtDate.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "Выставляется до $formattedPtDate",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = ScoreOrange
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { viewModel.openMarkDetails(markItem) },
                                        shape = PillShape
                                    ) {
                                        Text("Статистика", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(12.dp))
                        val isPt = lesson.isPoint || lesson.rawMark?.endsWith(".") == true || lesson.rawMark == "."
                        val baseDisplayMark = when {
                            !lesson.rawMark.isNullOrBlank() -> lesson.rawMark!!
                            isPt -> if (lesson.mark != null) "${lesson.mark}." else "•"
                            lesson.mark != null -> "${lesson.mark}"
                            else -> "•"
                        }
                        val weightVal = lesson.marks.firstOrNull()?.weight ?: lesson.markWeight
                        val weightSuper = if (weightVal > 1.0) formatWeightSuperscript(weightVal) else ""
                        val displayMark = "$baseDisplayMark$weightSuper"
                        val formattedPtDate = if (isPt && !lesson.pointDate.isNullOrBlank()) {
                            ru.mesh.expressive.util.DateUtils.formatPointDate(lesson.pointDate)
                        } else null

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.openMarkDetails(lesson)
                                },
                            shape = ExpressiveSheetCardShape,
                            colors = CardDefaults.cardColors(
                                containerColor = if (isPt) ScoreOrangeContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = if (isPt) "Точка: $displayMark" else "Оценка: $displayMark",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isPt) ScoreOrange else MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        if (isPt) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = PillShape,
                                                color = ScoreOrange
                                            ) {
                                                Text(
                                                    text = "Временная",
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    }
                                    val form = lesson.markControlForm ?: "Ответ на уроке"
                                    Text(
                                        text = "Форма: $form • Вес: $weightVal",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!formattedPtDate.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "Выставляется до $formattedPtDate",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ScoreOrange
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { viewModel.openMarkDetails(lesson) },
                                    shape = PillShape
                                ) {
                                    Text("Статистика", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showVoiceSummarySheet) {
            VoiceDictationModalSheet(
                title = "Голосовой конспект",
                subtitle = lesson.subject,
                placeholder = "Продиктуйте главное с урока (${lesson.subject})…",
                fallbackPrompt = "Продиктуйте главное с урока (${lesson.subject})...",
                confirmLabel = "Готово",
                onDismiss = { showVoiceSummarySheet = false },
                onConfirm = { transcript ->
                    showVoiceSummarySheet = false
                    val cleanTranscript = transcript.trim()
                    if (cleanTranscript.isNotBlank()) {
                        val prompt = ru.mesh.expressive.util.StudentToolsHelper.buildVoiceLessonSummaryPrompt(
                            subject = lesson.subject,
                            lessonTopic = lesson.topic,
                            transcript = cleanTranscript
                        )
                        viewModel.closeLessonDetails()
                        viewModel.openExternalAiWithPrompt(prompt = prompt)
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarkDetailBottomSheet(
    viewModel: MeshMainViewModel,
    onExplainWithAi: ((subject: String, prompt: String) -> Unit)? = null
) {
    val selectedMarkLesson by viewModel.selectedMarkLesson.collectAsState()
    val detailedMark by viewModel.selectedMarkDetailed.collectAsState()
    val isDetailedLoading by viewModel.isMarkDetailedLoading.collectAsState()
    val ranks by viewModel.markSubjectRanks.collectAsState()
    val isRanksLoading by viewModel.isMarkSubjectRanksLoading.collectAsState()

    if (selectedMarkLesson != null) {
        val lesson = selectedMarkLesson!!
        val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current
        val isPoint = lesson.isPoint || (detailedMark?.isPoint == true) || lesson.rawMark?.endsWith(".") == true || (detailedMark?.value?.endsWith(".") == true) || lesson.rawMark == "."
        val isPointCorrected = detailedMark?.isPointCorrected == true || lesson.isPointCorrected || (detailedMark?.history.orEmpty().any { it.before?.isPoint == true || it.before?.value == "." })
        val markHistory = detailedMark?.history.orEmpty()
        val pointDateRaw = detailedMark?.pointDate ?: lesson.pointDate
        val formattedPointDate = ru.mesh.expressive.util.DateUtils.formatPointDate(pointDateRaw)
        val isExpired = lesson.isPointExpired || (detailedMark?.isPointExpired == true)
        val weightVal = detailedMark?.weight ?: lesson.markWeight

        val rawVal = detailedMark?.value ?: lesson.rawMark
        val displayVal = when {
            isPoint && isExpired -> if (lesson.mark != null && lesson.mark in 2..5) "${lesson.mark}" else "2"
            !rawVal.isNullOrBlank() -> rawVal
            isPoint -> if (lesson.mark != null) "${lesson.mark}." else "•"
            lesson.mark != null -> "${lesson.mark}"
            else -> "—"
        }

        val myMarkNumeric = when {
            isPoint && isExpired -> if (lesson.mark != null && lesson.mark in 2..5) lesson.mark else 2
            else -> lesson.mark ?: displayVal.removeSuffix(".").toIntOrNull()
        }

        val badgeVal = formatMarkBadgeText(
            rawValue = rawVal,
            numericValue = myMarkNumeric,
            isPoint = isPoint,
            isExpired = isExpired,
            effectiveValue = myMarkNumeric ?: 0
        )
        val badgeValFormatted = if (isPointCorrected && !isPoint && !badgeVal.contains("*")) "$badgeVal*" else badgeVal

        val (markBadgeBg, markBadgeFg, _) = getMarkPlaqueColors(
            rawValue = rawVal,
            numericValue = myMarkNumeric,
            isPoint = isPoint,
            isExpired = isExpired,
            isDark = isDark
        )

        ModalBottomSheet(
            onDismissRequest = { viewModel.closeMarkDetails() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            windowInsets = WindowInsets(0, 0, 0, 0),
            shape = ExpressiveBottomSheetShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f),
            dragHandle = {
                BottomSheetDefaults.DragHandle(
                    width = 32.dp,
                    height = 4.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                // Grade & Subject header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = M3Cookie7Shape(points = 8),
                        color = markBadgeBg,
                        modifier = Modifier.size(60.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            val weightSuper = if (weightVal > 1.0) formatWeightSuperscript(weightVal) else ""
                            val badgeText = "$badgeValFormatted$weightSuper"
                            val badgeFontSize = when {
                                badgeText.length >= 4 -> 14.sp
                                badgeText.length == 3 -> 17.sp
                                badgeText.length == 2 -> 22.sp
                                else -> 28.sp
                            }
                            Text(
                                text = badgeText,
                                fontSize = badgeFontSize,
                                fontWeight = FontWeight.Bold,
                                color = markBadgeFg,
                                maxLines = 1,
                                softWrap = false
                            )
                            if (isPoint) {
                                val dotColor = if (isExpired) {
                                    if (isDark) Color(0xFFFF5252) else Color(0xFFD32F2F)
                                } else {
                                    if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 6.dp, y = (-2).dp)
                                        .size(6.5.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = lesson.subject,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isPoint) {
                                Spacer(modifier = Modifier.width(8.dp))
                                if (isExpired) {
                                    Surface(
                                        shape = PillShape,
                                        color = if (isDark) ScoreRedContainerDark else ScoreRedContainerLight
                                    ) {
                                        Text(
                                            text = "Точка истекла",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isDark) ScoreRedDark else ScoreRedLight
                                        )
                                    }
                                } else {
                                    Surface(
                                        shape = PillShape,
                                        color = if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0)
                                    ) {
                                        Text(
                                            text = if (!formattedPointDate.isNullOrBlank()) "Точка до $formattedPointDate" else "Точка",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
                                        )
                                    }
                                }
                            } else if (isPointCorrected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = PillShape,
                                    color = if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight
                                ) {
                                    Text(
                                        text = "Точка исправлена на $displayVal",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDark) ScoreBlueDark else ScoreBlueLight
                                    )
                                }
                            }
                        }
                        val form = detailedMark?.controlFormName ?: lesson.markControlForm ?: "Ответ на уроке"
                        if (!isPoint && displayVal != badgeVal && displayVal != "—") {
                            Text(
                                text = "Оценка: $displayVal",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = markBadgeFg
                            )
                        }
                        Text(
                            text = "Форма контроля: $form",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Вес оценки: $weightVal",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // If it is an active point, display info card with point expiration date
                if (isPoint && !isExpired) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0)
                        ),
                        border = BorderStroke(1.dp, if (isDark) Color(0xFFFB843D).copy(alpha = 0.45f) else Color(0xFFFFCC80))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.HourglassTop,
                                contentDescription = null,
                                tint = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100),
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = if (!formattedPointDate.isNullOrBlank()) "Будет выставлена: $formattedPointDate" else "Временная отметка (точка)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Пока оценка не выставлена окончательно, есть возможность сдать работу или улучшить оценку.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Teacher comment if present
                val commentText = detailedMark?.comment ?: lesson.markComment
                if (!commentText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Comment,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            LinkifiedText(
                                text = commentText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Date and time
                Spacer(modifier = Modifier.height(12.dp))
                val rawCreatedAt = detailedMark?.createdAt ?: lesson.markCreatedAt ?: lesson.date
                val formattedDate = ru.mesh.expressive.util.DateUtils.formatRelativeDateTime(rawCreatedAt)
                if (formattedDate.isNotBlank()) {
                    Surface(
                        shape = ExpressiveSheetCardShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.AccessTime,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Дата выставления: $formattedDate",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // 1-tap AI breakdown for low marks (<= 3)
                // Прикрепленные учителем сканы/фото работы («Результаты»)
                val resultFiles = detailedMark?.allResultFiles.orEmpty()
                if (resultFiles.isNotEmpty()) {
                    val context = LocalContext.current
                    var previewImageUrl by remember { mutableStateOf<String?>(null) }

                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        shape = ExpressiveSheetCardShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Результаты",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(resultFiles.size) { index ->
                                    val file = resultFiles[index]
                                    val url = file.fileUrl.orEmpty()
                                    val ext = (file.type ?: url.substringAfterLast('.', "")).lowercase()
                                    val displayFileName = file.fileName?.takeIf { it.isNotBlank() }
                                        ?: "Файл ${file.ordinal ?: (index + 1)}${if (ext.isNotBlank()) ".$ext" else ""}"
                                    val isImage = ext in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp") ||
                                        url.contains(".jpg", ignoreCase = true) ||
                                        url.contains(".jpeg", ignoreCase = true) ||
                                        url.contains(".png", ignoreCase = true) ||
                                        url.contains(".webp", ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .size(width = 144.dp, height = 104.dp)
                                            .clip(ExpressiveSheetInnerShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                            .clickable {
                                                if (isImage) {
                                                    previewImageUrl = url
                                                } else {
                                                    viewModel.openAttachment(context, url, displayFileName)
                                                }
                                            }
                                    ) {
                                        if (isImage) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(url)
                                                    .crossfade(true)
                                                    .build(),
                                                contentDescription = displayFileName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(10.dp),
                                                verticalArrangement = Arrangement.Center,
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Icon(
                                                    Icons.Rounded.InsertDriveFile,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = displayFileName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 2,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.62f),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(8.dp)
                                                .size(28.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = if (isImage) Icons.Rounded.ZoomIn else Icons.Rounded.OpenInNew,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (previewImageUrl != null) {
                        var zoomScale by remember(previewImageUrl) { mutableFloatStateOf(1f) }
                        var zoomOffset by remember(previewImageUrl) { mutableStateOf(Offset.Zero) }
                        Dialog(
                            onDismissRequest = { previewImageUrl = null },
                            properties = DialogProperties(usePlatformDefaultWidth = false)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.94f))
                                    .pointerInput(previewImageUrl) {
                                        detectTransformGestures { _, pan, zoom, _ ->
                                            val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                            zoomScale = newScale
                                            zoomOffset = if (newScale > 1f) zoomOffset + pan else Offset.Zero
                                        }
                                    }
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(previewImageUrl)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = "Скан работы",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = zoomScale
                                            scaleY = zoomScale
                                            translationX = zoomOffset.x
                                            translationY = zoomOffset.y
                                        }
                                )
                                ExpressiveIconButton(
                                    onClick = { previewImageUrl = null },
                                    tooltipText = "Закрыть",
                                    containerColor = Color.Black.copy(alpha = 0.6f),
                                    contentColor = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .statusBarsPadding()
                                        .padding(16.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                                }
                            }
                        }
                    }
                }

                // History of mark corrections (matching original MESH getFlatMarksHistory)
                if (markHistory.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        shape = ExpressiveSheetCardShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.History,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "История изменений",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            markHistory.forEachIndexed { idx, hItem ->
                                val beforeVal = when {
                                    hItem.before?.isPoint == true || hItem.before?.value == "." -> "• Точка"
                                    !hItem.before?.value.isNullOrBlank() -> hItem.before?.value!!
                                    else -> "• Точка"
                                }
                                val afterVal = when {
                                    hItem.after?.isPoint == true || hItem.after?.value == "." -> "• Точка"
                                    !hItem.after?.value.isNullOrBlank() -> hItem.after?.value!!
                                    else -> displayVal
                                }
                                val dateBeforeStr = hItem.before?.createdAt ?: hItem.date ?: ""
                                val dateAfterStr = hItem.after?.createdAt ?: hItem.date ?: ""
                                val formattedDateBefore = if (dateBeforeStr.isNotBlank()) ru.mesh.expressive.util.DateUtils.formatRelativeDateTime(dateBeforeStr) else ""
                                val formattedDateAfter = if (dateAfterStr.isNotBlank()) ru.mesh.expressive.util.DateUtils.formatRelativeDateTime(dateAfterStr) else ""

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    // Before Node
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            shape = PillShape,
                                            color = if (beforeVal.contains("Точка"))
                                                (if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0))
                                            else
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                        ) {
                                            Text(
                                                text = beforeVal,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (beforeVal.contains("Точка"))
                                                    (if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100))
                                                else
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (formattedDateBefore.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = formattedDateBefore,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    // Arrow Connector
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier
                                            .padding(horizontal = 8.dp)
                                            .size(28.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowForward,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }

                                    // After Node
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        val afterNum = afterVal.removeSuffix("*").toIntOrNull()
                                        val (afterBg, afterFg) = when {
                                            afterVal.contains("Точка") -> (if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0)) to (if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100))
                                            (afterNum ?: 0) >= 5 -> (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to (if (isDark) ScoreGreenDark else ScoreGreenLight)
                                            (afterNum ?: 0) == 4 -> (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to (if (isDark) ScoreBlueDark else ScoreBlueLight)
                                            (afterNum ?: 0) == 3 -> (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
                                            else -> (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to (if (isDark) ScoreRedDark else ScoreRedLight)
                                        }
                                        Surface(
                                            shape = PillShape,
                                            color = afterBg
                                        ) {
                                            Text(
                                                text = if (afterVal.contains("Точка") || afterVal.contains("*")) afterVal else "$afterVal*",
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = afterFg
                                            )
                                        }
                                        if (formattedDateAfter.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = formattedDateAfter,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                if (idx < markHistory.size - 1) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Class Results Section (Оценки класса за эту работу)
                val serverDistributions = detailedMark?.classResults?.marksDistributions.orEmpty()
                val fallbackDistributions = remember(serverDistributions, ranks) {
                    if (serverDistributions.isNotEmpty() || ranks.isEmpty()) emptyList()
                    else {
                        val counts = ranks.mapNotNull { r ->
                            val m = if (r.lessonMark in 2..5) r.lessonMark else kotlin.math.round(r.averageMark).toInt()
                            if (m in 2..5) m else null
                        }.groupingBy { it }.eachCount()
                        val total = counts.values.sum().coerceAtLeast(1)
                        counts.entries.sortedByDescending { it.key }.map { (markVal, cnt) ->
                            ru.mesh.expressive.data.model.ClassMarksDistributionDTO(
                                percentageOfStudents = (cnt * 100.0 / total).toInt(),
                                numberOfStudents = cnt,
                                markValue = ru.mesh.expressive.data.model.DistributionMarkValueDTO(five = markVal)
                            )
                        }
                    }
                }
                val distributions = if (serverDistributions.isNotEmpty()) serverDistributions else fallbackDistributions
                val totalStudents = if (serverDistributions.isNotEmpty()) {
                    detailedMark?.classResults?.totalStudents ?: distributions.sumOf { it.numberOfStudents ?: 0 }
                } else {
                    distributions.sumOf { it.numberOfStudents ?: 0 }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (distributions.isNotEmpty()) "Оценки класса за работу" else "Рейтинг класса за урок",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (distributions.isNotEmpty() && totalStudents > 0) {
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = "$totalStudents ${if (totalStudents % 10 == 1 && totalStudents % 100 != 11) "оценка" else "оценок"}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (ranks.isNotEmpty()) {
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = "${ranks.size} уч.",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (isDetailedLoading || isRanksLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (distributions.isNotEmpty()) {
                    // Official class mark distribution (сегментированная группа M3 Expressive)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val sortedDist = distributions.sortedByDescending { it.markValue?.five ?: 0 }
                        sortedDist.forEachIndexed { idx, dist ->
                            val markVal = dist.markValue?.five ?: 0
                            val count = dist.numberOfStudents ?: 0
                            val pct = (dist.percentageOfStudents ?: 0).toFloat()
                            val isMyGrade = myMarkNumeric != null && myMarkNumeric == markVal

                            val (gradeBg, gradeFg) = when (markVal) {
                                5 -> (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to (if (isDark) ScoreGreenDark else ScoreGreenLight)
                                4 -> (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to (if (isDark) ScoreBlueDark else ScoreBlueLight)
                                3 -> (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
                                else -> (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to (if (isDark) ScoreRedDark else ScoreRedLight)
                            }

                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = expressiveSheetSegmentShape(idx, sortedDist.size),
                                color = if (isMyGrade) {
                                    if (isDark) gradeBg.copy(alpha = 0.45f) else gradeBg.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Surface(
                                                shape = CircleShape,
                                                color = gradeBg,
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = "$markVal",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = gradeFg
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = "$count ${if (count % 10 == 1 && count % 100 != 11) "ученик" else if (count % 10 in 2..4 && (count % 100 !in 12..14)) "ученика" else "учеников"}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            if (isMyGrade) {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Surface(
                                                    shape = PillShape,
                                                    color = gradeFg
                                                ) {
                                                    Text(
                                                        text = "Ваша оценка",
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (isDark) Color(0xFF1B1B1F) else Color.White
                                                    )
                                                }
                                            }
                                        }

                                        Text(
                                            text = "${pct.toInt()}%",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = gradeFg
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    LinearProgressIndicator(
                                        progress = { (pct / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(CircleShape),
                                        color = gradeFg,
                                        trackColor = if (isDark) Color(0xFF2B2930) else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else if (ranks.isNotEmpty()) {
                    // Fallback to classmates academic ranking without fake lesson marks
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ranks.forEachIndexed { idx, item ->
                            val isMe = item.isCurrentUser
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = expressiveSheetSegmentShape(idx, ranks.size),
                                color = if (isMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (isMe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "${item.rankPlace}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isMe) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                text = item.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isMe) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isMe) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                            )
                                            if (item.gamificationId.isNotBlank()) {
                                                Text(
                                                    text = item.gamificationId,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontSize = 10.sp,
                                                    color = if (isMe) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                                )
                                            }
                                        }
                                    }
                                    if (item.averageMark > 0.0) {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Text(
                                                text = "ср. ${String.format(java.util.Locale.US, "%.2f", item.averageMark)}",
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ExpressiveSheetCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Text(
                            text = "Оценки других учеников класса за эту работу ещё не выставлены",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Mathematical Class Work Marks Inference (Overnight-Rating Aware)
                val workDateIso = remember(detailedMark, lesson) {
                    (detailedMark?.createdAt ?: lesson.markCreatedAt ?: detailedMark?.date ?: lesson.date)
                        .substringBefore("T")
                        .trim()
                }
                val resolvedWorkWeight = remember(weightVal) {
                    kotlin.math.round(weightVal).toInt().coerceAtLeast(1)
                }
                val inferenceKey = remember(lesson.id, lesson.markId, detailedMark?.id, workDateIso) {
                    "${lesson.id}_${lesson.markId}_${detailedMark?.id}_$workDateIso"
                }
                var inferenceExpanded by remember(inferenceKey) { mutableStateOf(false) }
                var isInferenceLoading by remember(inferenceKey) { mutableStateOf(false) }
                var inferenceResult by remember(inferenceKey) { mutableStateOf<ClassWorkInferenceResult?>(null) }
                val inferenceScope = rememberCoroutineScope()

                fun runClassWorkInference() {
                    if (isInferenceLoading) return
                    inferenceScope.launch {
                        isInferenceLoading = true
                        inferenceResult = runCatching {
                            viewModel.fetchClassWorkMarksInference(
                                subjectId = lesson.subjectId,
                                workDate = workDateIso,
                                workWeight = resolvedWorkWeight,
                                classResults = detailedMark?.classResults,
                                myMark = myMarkNumeric
                            )
                        }.getOrElse {
                            ClassWorkInferenceResult(
                                status = ClassWorkInferenceStatus.INSUFFICIENT_DATA,
                                statusMessage = "Не удалось загрузить данные рейтинга для расчёта",
                                dateBefore = workDateIso,
                                dateAfter = "",
                                workWeight = resolvedWorkWeight,
                                entries = emptyList(),
                                histogram = emptyMap()
                            )
                        }
                        isInferenceLoading = false
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                FilledTonalButton(
                    onClick = {
                        if (!inferenceExpanded) {
                            inferenceExpanded = true
                            if (inferenceResult == null) {
                                runClassWorkInference()
                            }
                        } else {
                            inferenceExpanded = false
                        }
                    },
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Calculate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Оценки класса за работу (расчёт)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = if (inferenceExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }

                AnimatedVisibility(visible = inferenceExpanded) {
                    ClassWorkMarksInferenceSection(
                        isLoading = isInferenceLoading,
                        result = inferenceResult,
                        isDark = isDark,
                        onRetry = { runClassWorkInference() }
                    )
                }
            }
        }
    }
}

@Composable
private fun ClassWorkMarksInferenceSection(
    isLoading: Boolean,
    result: ClassWorkInferenceResult?,
    isDark: Boolean,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when {
            isLoading -> {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Сравниваем рейтинг класса до и после выставления работы…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            result == null -> Unit

            result.status == ClassWorkInferenceStatus.AWAITING_OVERNIGHT_UPDATE -> {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = if (isDark) Color(0xFF2C2218) else Color(0xFFFFF3E0),
                    border = BorderStroke(
                        1.dp,
                        if (isDark) Color(0xFFFB843D).copy(alpha = 0.45f) else Color(0xFFFFCC80)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NightsStay,
                            contentDescription = null,
                            tint = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100),
                            modifier = Modifier
                                .size(24.dp)
                                .padding(top = 2.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Ожидаем ночное обновление МЭШ",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isDark) Color(0xFFFFB74D) else Color(0xFFE65100)
                            )
                            Text(
                                text = result.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            result.status == ClassWorkInferenceStatus.INSUFFICIENT_DATA || result.entries.isEmpty() -> {
                Surface(
                    shape = ExpressiveSheetCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = result.statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = onRetry,
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Повторить расчёт")
                        }
                    }
                }
            }

            else -> {
                // Header strip: compared dates & weight
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            text = if (result.hasStaggeredGrading) {
                                "${result.dateBefore} → ${result.dateAfter}+"
                            } else {
                                "${result.dateBefore} → ${result.dateAfter}"
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            text = "Вес ×${result.workWeight}",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Multi-table evidence chips & strict histogram reconciliation counter
                val assignedByMark = remember(result.entries) {
                    result.entries.mapNotNull { it.inferredMark }.groupingBy { it }.eachCount()
                }
                val histCheckText = remember(result.histogram, assignedByMark) {
                    if (result.histogram.isEmpty()) ""
                    else listOf(5, 4, 3, 2)
                        .filter { (result.histogram[it] ?: 0) > 0 }
                        .joinToString(" · ") { m ->
                            val got = assignedByMark[m] ?: 0
                            val total = result.histogram[m] ?: 0
                            "$m: $got/$total"
                        }
                }
                val summaryChips = remember(result.evidenceTables, result.hasStaggeredGrading, histCheckText) {
                    buildList {
                        if (histCheckText.isNotBlank()) add(histCheckText to true)
                        result.evidenceTables.forEach { ev -> add(ev to false) }
                        if (result.hasStaggeredGrading) add("Несколько дней" to false)
                    }
                }
                if (summaryChips.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(summaryChips) { (chipText, isPrimaryChip) ->
                            Surface(
                                shape = PillShape,
                                color = if (isPrimaryChip) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            ) {
                                Text(
                                    text = chipText,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    fontWeight = if (isPrimaryChip) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isPrimaryChip) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }

                // Classmate inferred marks list
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    result.entries.forEachIndexed { idx, entry ->
                        InferredClassmateWorkRow(
                            entry = entry,
                            index = idx,
                            totalCount = result.entries.size,
                            isDark = isDark
                        )
                    }
                }

                // Short transparent disclaimer note
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(15.dp)
                                .padding(top = 2.dp)
                        )
                        Text(
                            text = "Глобальный математический расчёт по многодневной истории рейтинга, общему рейтингу (Месяц/Год) и гистограмме МЭШ. Число назначенных оценок строго не превышает гистограмму класса.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InferredClassmateWorkRow(
    entry: InferredClassmateWorkMark,
    index: Int,
    totalCount: Int,
    isDark: Boolean
) {
    val isMe = entry.isCurrentUser
    val (pillBg, pillFg) = when (entry.inferredMark) {
        5 -> (if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight) to (if (isDark) ScoreGreenDark else ScoreGreenLight)
        4 -> (if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight) to (if (isDark) ScoreBlueDark else ScoreBlueLight)
        3 -> (if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight) to (if (isDark) ScoreOrangeDark else ScoreOrangeLight)
        2 -> (if (isDark) ScoreRedContainerDark else ScoreRedContainerLight) to (if (isDark) ScoreRedDark else ScoreRedLight)
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val (confLabel, confBg, confFg) = when (entry.confidence) {
        InferenceConfidence.EXACT -> Triple(
            "Точно",
            if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight,
            if (isDark) ScoreGreenDark else ScoreGreenLight
        )
        InferenceConfidence.HIGH -> Triple(
            "Высокая",
            if (isDark) ScoreBlueContainerDark else ScoreBlueContainerLight,
            if (isDark) ScoreBlueDark else ScoreBlueLight
        )
        InferenceConfidence.LIKELY -> Triple(
            "Вероятно",
            if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight,
            if (isDark) ScoreOrangeDark else ScoreOrangeLight
        )
        InferenceConfidence.UNCHANGED_APPROX -> Triple(
            "≈",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        InferenceConfidence.UNKNOWN -> Triple(
            "Без сдвига",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
        )
    }

    val deltaColor = when {
        entry.delta >= 0.005 -> if (isDark) ScoreGreenDark else ScoreGreenLight
        entry.delta <= -0.005 -> if (isDark) ScoreRedDark else ScoreRedLight
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val deltaText = when {
        entry.delta >= 0.005 -> String.format(java.util.Locale.US, "+%.2f", entry.delta)
        entry.delta <= -0.005 -> String.format(java.util.Locale.US, "%.2f", entry.delta)
        else -> "0.00"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = expressiveSheetSegmentShape(index, totalCount),
        color = if (isMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = pillBg,
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = entry.inferredMark?.toString() ?: "?",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = pillFg
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isMe) FontWeight.Bold else FontWeight.Medium,
                    color = if (isMe) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val avgLine = if (entry.avgBefore > 0.0) {
                        "${String.format(java.util.Locale.US, "%.2f", entry.avgBefore)} → ${String.format(java.util.Locale.US, "%.2f", entry.avgAfter)}"
                    } else if (entry.avgAfter > 0.0) {
                        "— → ${String.format(java.util.Locale.US, "%.2f", entry.avgAfter)}"
                    } else {
                        "—"
                    }
                    Text(
                        text = avgLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isMe) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (entry.avgBefore > 0.0 && kotlin.math.abs(entry.delta) >= 0.005) {
                        Text(
                            text = "($deltaText)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = deltaColor
                        )
                    }
                }
                if (entry.note.isNotBlank()) {
                    Text(
                        text = entry.note,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = if (isMe) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                shape = PillShape,
                color = confBg
            ) {
                Text(
                    text = confLabel,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = confFg,
                    maxLines = 1
                )
            }
        }
    }
}

private fun isZeroScoreText(scoreText: String?): Boolean {
    val trimmed = scoreText?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    val match = Regex("""^(\d+(?:[.,]\d+)?)\s*(?:/|из)\s*(\d+(?:[.,]\d+)?)$""", RegexOption.IGNORE_CASE)
        .find(trimmed)
    if (match != null) {
        val score = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return false
        val maxScore = match.groupValues[2].replace(',', '.').toDoubleOrNull() ?: return false
        return maxScore > 0.0 && score == 0.0
    }
    val pctMatch = Regex("""^(\d+(?:[.,]\d+)?)\s*%$""").find(trimmed)
    if (pctMatch != null) {
        val pct = pctMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return false
        return pct == 0.0
    }
    return false
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DigitalTestMaterialRow(
    testMat: ru.mesh.expressive.data.model.LessonMaterialItem,
    onOpen: (String) -> Unit,
    onOpenResults: ((String) -> Unit)? = null
) {
    val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current
    val hasCompletionStatus = testMat.isDone || testMat.needsReview
    val targetUrl = testMat.url?.takeIf { it.isNotBlank() }
    val openResultsAction: (String) -> Unit = onOpenResults ?: onOpen

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Text(
            text = testMat.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = testMat.typeName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            if (testMat.isDone) {
                val isZeroScore = isZeroScoreText(testMat.resultScoreText)
                val badgeBg = if (isZeroScore) {
                    if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                } else {
                    if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight
                }
                val badgeFg = if (isZeroScore) {
                    if (isDark) ScoreOrangeDark else ScoreOrangeLight
                } else {
                    if (isDark) ScoreGreenDark else ScoreGreenLight
                }
                val badgeIcon = if (isZeroScore) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle
                val statusLabel = if (!testMat.resultScoreText.isNullOrBlank()) {
                    "Выполнено • ${testMat.resultScoreText}"
                } else {
                    "Выполнено"
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .then(
                            if (targetUrl != null) Modifier.clickable { openResultsAction(targetUrl) }
                            else Modifier
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            } else if (testMat.needsReview) {
                val orangeBg = if (isDark) ScoreOrangeContainerDark else ScoreOrangeContainerLight
                val orangeFg = if (isDark) ScoreOrangeDark else ScoreOrangeLight
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = orangeBg,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .then(
                            if (targetUrl != null) Modifier.clickable { openResultsAction(targetUrl) }
                            else Modifier
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HourglassTop,
                            contentDescription = null,
                            tint = orangeFg,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "На проверке",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = orangeFg,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            if (testMat.isCached) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cached,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "из кэша",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        if (targetUrl != null) {
            Spacer(modifier = Modifier.height(10.dp))
            if (hasCompletionStatus) {
                // M3 Expressive Connected Button Group (outer corners 12dp, inner joint 4dp, gap 2dp)
                val leftShape = RoundedCornerShape(
                    topStart = 12.dp,
                    bottomStart = 12.dp,
                    topEnd = 4.dp,
                    bottomEnd = 4.dp
                )
                val rightShape = RoundedCornerShape(
                    topStart = 4.dp,
                    bottomStart = 4.dp,
                    topEnd = 12.dp,
                    bottomEnd = 12.dp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    FilledTonalButton(
                        onClick = { openResultsAction(targetUrl) },
                        shape = leftShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Assessment,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Результаты",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = { onOpen(targetUrl) },
                        shape = rightShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Новая попытка",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                // M3 Expressive Square Button (12dp) с новой строчки
                Button(
                    onClick = { onOpen(targetUrl) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Выполнить",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(uiMode = 0x20, showBackground = true, backgroundColor = 0xFF141218)
@Composable
private fun DigitalTestMaterialRowDarkPreview() {
    MeshExpressiveTheme(dynamicColor = false, darkTheme = true) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DigitalTestMaterialRow(
                testMat = ru.mesh.expressive.data.model.LessonMaterialItem(
                    title = "ДЗ 46. Дробно-рациональные уравнения",
                    typeName = "Тест",
                    url = "https://school.mos.ru",
                    isDone = true,
                    resultScoreText = "4/4"
                ),
                onOpen = {}
            )
            DigitalTestMaterialRow(
                testMat = ru.mesh.expressive.data.model.LessonMaterialItem(
                    title = "Пунктуационный анализ",
                    typeName = "Тест",
                    url = "https://school.mos.ru",
                    needsReview = true
                ),
                onOpen = {}
            )
            DigitalTestMaterialRow(
                testMat = ru.mesh.expressive.data.model.LessonMaterialItem(
                    title = "Новый тест по алгебре",
                    typeName = "Кратковременный тест",
                    url = "https://school.mos.ru"
                ),
                onOpen = {}
            )
        }
    }
}
