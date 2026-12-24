package ru.mesh.expressive.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SensorsOff
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.feature.schoolmap.BarometerState
import ru.mesh.expressive.feature.schoolmap.IndoorPdrState
import ru.mesh.expressive.feature.schoolmap.MapPoint2D
import ru.mesh.expressive.feature.schoolmap.PdrNavigationMode
import ru.mesh.expressive.feature.schoolmap.SchoolBarometerFloorDetector
import ru.mesh.expressive.feature.schoolmap.SchoolFloorPlan
import ru.mesh.expressive.feature.schoolmap.SchoolIndoorPdrController
import ru.mesh.expressive.feature.schoolmap.SchoolMapConfig
import ru.mesh.expressive.feature.schoolmap.SchoolMapPathfinder
import ru.mesh.expressive.feature.schoolmap.SchoolMapStore
import ru.mesh.expressive.feature.schoolmap.SchoolMapWizardParams
import ru.mesh.expressive.feature.schoolmap.SchoolRoom
import ru.mesh.expressive.feature.schoolmap.SchoolRoomType
import ru.mesh.expressive.feature.schoolmap.SchoolRoute
import ru.mesh.expressive.feature.schoolmap.SchoolStair
import ru.mesh.expressive.feature.schoolmap.buildSchoolMapAiPrompt
import ru.mesh.expressive.feature.schoolmap.createDemoIrregularSchoolMap
import ru.mesh.expressive.feature.schoolmap.parseSchoolMapJson
import ru.mesh.expressive.feature.schoolmap.shortestAngleDeltaDeg
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.ExpressiveHeroShape
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import java.time.LocalTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private data class ScheduleLessonContext(
    val currentLesson: LessonScheduleItem?,
    val nextLesson: LessonScheduleItem?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolMapScreen(
    viewModel: MeshMainViewModel,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scheduleToday by viewModel.scheduleToday.collectAsState()
    val scheduleTomorrow by viewModel.scheduleTomorrow.collectAsState()
    val studentProfile by viewModel.studentProfile.collectAsState()
    val storedMap by SchoolMapStore.mapState.collectAsState()

    LaunchedEffect(context) {
        SchoolMapStore.load(context)
    }

    val mapConfig = storedMap

    // Барометрический детектор этажа (безопасно отключается, если датчика нет)
    val barometerDetector = remember(context) {
        SchoolBarometerFloorDetector(
            context = context,
            initialCalibration = SchoolMapStore.loadCalibration(context),
        )
    }
    val barometerState by barometerDetector.state.collectAsState()
    var autoFollowBarometer by remember { mutableStateOf(true) }

    DisposableEffect(barometerDetector, mapConfig) {
        val floors = mapConfig?.availableFloors().orEmpty().ifEmpty { listOf(1, 2, 3) }
        val floorH = mapConfig?.floorHeightMeters ?: 3.5f
        barometerDetector.start(floorHeightMeters = floorH, availableFloors = floors)
        onDispose {
            barometerDetector.stop()
        }
    }

    // Движок внутренней навигации (Pedestrian Dead Reckoning: шаги + гироскоп + барометр + Map-Matching)
    val pdrController = remember(context) {
        SchoolIndoorPdrController(
            context = context,
            initialMap = mapConfig ?: createDemoIrregularSchoolMap(),
        )
    }
    val pdrState by pdrController.state.collectAsState()
    var showCompassCalibrator by remember { mutableStateOf(false) }

    DisposableEffect(pdrController) {
        onDispose {
            pdrController.stop()
        }
    }

    var selectedFloor by remember { mutableIntStateOf(1) }
    var inspectedRoomId by remember { mutableStateOf<String?>(null) }
    var fromRoomId by remember { mutableStateOf<String?>(null) }
    var toRoomId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showAiWizardSheet by remember { mutableStateOf(false) }

    // Корректируем выбранный этаж и обновляем конфиг PDR при смене карты
    LaunchedEffect(mapConfig) {
        val available = mapConfig?.availableFloors().orEmpty()
        if (available.isNotEmpty() && selectedFloor !in available) {
            selectedFloor = available.first()
        }
        if (mapConfig != null) {
            pdrController.updateMapConfig(mapConfig)
            if (fromRoomId?.let { mapConfig.roomById(it) } == null) fromRoomId = null
            if (toRoomId?.let { mapConfig.roomById(it) } == null) toRoomId = null
            if (inspectedRoomId?.let { mapConfig.roomById(it) } == null) inspectedRoomId = null
        } else {
            pdrController.stop()
        }
    }

    // Автоматическое переключение этажа по барометру + привязка PDR к ближайшей лестнице при реальной смене этажа
    var lastObservedBaroFloor by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(barometerState.estimatedFloor, autoFollowBarometer, mapConfig) {
        val est = barometerState.estimatedFloor
        if (est != null && mapConfig != null && est in mapConfig.availableFloors()) {
            val floorChanged = lastObservedBaroFloor != null && lastObservedBaroFloor != est
            lastObservedBaroFloor = est
            if (pdrState.isTracking && floorChanged) {
                pdrController.onExternalBarometerFloor(est)
            }
            if (autoFollowBarometer) {
                selectedFloor = est
            }
        }
    }

    val scheduleContext = remember(scheduleToday, scheduleTomorrow) {
        resolveCurrentAndNextLessons(scheduleToday, scheduleTomorrow)
    }

    val currentLessonRoom = remember(mapConfig, scheduleContext.currentLesson) {
        val map = mapConfig ?: return@remember null
        val roomText = scheduleContext.currentLesson?.room.orEmpty()
        if (roomText.isBlank()) null else SchoolMapPathfinder.findRoomByScheduleText(map, roomText)
    }

    val nextLessonRoom = remember(mapConfig, scheduleContext.nextLesson) {
        val map = mapConfig ?: return@remember null
        val roomText = scheduleContext.nextLesson?.room.orEmpty()
        if (roomText.isBlank()) null else SchoolMapPathfinder.findRoomByScheduleText(map, roomText)
    }

    val activeRoute: SchoolRoute? = remember(mapConfig, fromRoomId, toRoomId) {
        val map = mapConfig ?: return@remember null
        val from = fromRoomId ?: return@remember null
        val to = toRoomId ?: return@remember null
        SchoolMapPathfinder.findRoute(map, from, to)
    }

    val searchMatches = remember(mapConfig, searchQuery) {
        val map = mapConfig ?: return@remember emptyList()
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) return@remember emptyList()
        map.allRooms()
            .filter { room ->
                room.number.lowercase(Locale.ROOT).contains(q) ||
                    room.label.lowercase(Locale.ROOT).contains(q) ||
                    room.type.displayName.lowercase(Locale.ROOT).contains(q)
            }
            .sortedWith(
                compareBy<SchoolRoom>(
                    { !it.number.equals(q, ignoreCase = true) },
                    { !it.number.startsWith(q, ignoreCase = true) },
                    { it.floor },
                    { it.number },
                )
            )
            .take(8)
    }

    fun pickDefaultStartRoom(map: SchoolMapConfig, excludeId: String?): SchoolRoom? {
        if (currentLessonRoom != null && currentLessonRoom.id != excludeId) {
            return currentLessonRoom
        }
        val baroFloor = barometerState.estimatedFloor
        if (baroFloor != null) {
            map.floorByNumber(baroFloor)?.rooms
                ?.firstOrNull { it.id != excludeId }
                ?.let { return it }
        }
        map.allRooms().firstOrNull { it.type == SchoolRoomType.EXIT && it.id != excludeId }?.let { return it }
        map.floorByNumber(selectedFloor)?.rooms?.firstOrNull { it.id != excludeId }?.let { return it }
        return map.allRooms().firstOrNull { it.id != excludeId }
    }

    fun anchorPdrAtRoom(map: SchoolMapConfig, room: SchoolRoom, resetStats: Boolean = true) {
        val routePts = activeRoute?.segmentsByFloor?.get(room.floor).orEmpty()
        val nextPt = routePts.firstOrNull { pt ->
            hypot(pt.x - room.center.x, pt.y - room.center.y) > 1.5f
        }
        pdrController.setStartAtRoom(
            room = room,
            preferredNextPoint = nextPt,
            snapToCorridor = true,
            resetStats = resetStats,
        )
    }

    fun toggleLivePdrNavigation() {
        val map = mapConfig ?: return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (pdrState.isTracking) {
            pdrController.stop()
            Toast.makeText(context, "Живая навигация остановлена", Toast.LENGTH_SHORT).show()
            return
        }
        val startRoom = fromRoomId?.let { map.roomById(it) }
            ?: inspectedRoomId?.let { map.roomById(it) }
            ?: pickDefaultStartRoom(map, excludeId = toRoomId)
        if (startRoom != null) {
            anchorPdrAtRoom(map, startRoom, resetStats = true)
            selectedFloor = startRoom.floor
        }
        pdrController.start()
        val mode = pdrController.state.value.capabilities.mode
        val msg = when (mode) {
            PdrNavigationMode.FULL_PDR ->
                "Живая навигация запущена: шаги + гироскоп" + if (pdrController.state.value.capabilities.hasBarometer) " + барометр" else ""
            PdrNavigationMode.STEPS_ONLY ->
                "Запущен шагомер (гироскоп не найден — задайте курс вручную)"
            PdrNavigationMode.BAROMETER_ONLY ->
                "Нет шагомера/гироскопа — работает автоопределение этажа по барометру"
            PdrNavigationMode.MANUAL_ONLY ->
                "Датчики движения не найдены — выбирайте стартовый кабинет вручную"
        }
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }

    fun routeToNextLesson() {
        val map = mapConfig ?: return
        val target = nextLessonRoom
        if (target == null) {
            val rawRoom = scheduleContext.nextLesson?.room.orEmpty()
            val msg = when {
                scheduleContext.nextLesson == null -> "В расписании на сегодня и завтра нет ближайших уроков."
                rawRoom.isBlank() -> "У следующего урока («${scheduleContext.nextLesson.subject}») не указан кабинет."
                else -> "Кабинет «$rawRoom» не найден на текущей карте школы."
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            return
        }
        val start = fromRoomId?.let { map.roomById(it) }
            ?.takeIf { it.id != target.id }
            ?: pickDefaultStartRoom(map, excludeId = target.id)
        if (start == null) {
            selectedFloor = target.floor
            inspectedRoomId = target.id
            Toast.makeText(context, "Показан кабинет ${target.displayTitle}", Toast.LENGTH_SHORT).show()
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        fromRoomId = start.id
        toRoomId = target.id
        inspectedRoomId = target.id
        selectedFloor = start.floor
        val nextRoute = SchoolMapPathfinder.findRoute(map, start.id, target.id)
        val firstStepPoint = nextRoute?.segmentsByFloor?.get(start.floor)?.drop(1)?.firstOrNull()
        pdrController.setStartAtRoom(
            room = start,
            preferredNextPoint = firstStepPoint,
            snapToCorridor = true,
            resetStats = !pdrState.isTracking,
        )
    }

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp, bottom = 104.dp + navBarBottom),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (mapConfig == null || mapConfig.floors.isEmpty()) {
            SchoolMapEmptyStateCard(
                onLoadDemo = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val demo = createDemoIrregularSchoolMap()
                    SchoolMapStore.save(context, demo)
                    selectedFloor = demo.availableFloors().firstOrNull() ?: 1
                    Toast.makeText(context, "Загружена демо-карта (3 этажа)", Toast.LENGTH_SHORT).show()
                },
                onOpenAiWizard = { showAiWizardSheet = true },
            )
        } else {
            val activeFloorPlan = mapConfig.floorByNumber(selectedFloor) ?: mapConfig.floors.first()

            // Шапка карты школы
            Card(
                shape = ExpressiveCardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.School,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mapConfig.schoolName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${mapConfig.floors.size} эт. · ${mapConfig.allRooms().size} помещений · ${mapConfig.stairs.size} лестн.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(
                        onClick = { showAiWizardSheet = true },
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ИИ-карта", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Живой бейдж барометра + 1-тап калибровка (или режим без датчика)
            BarometerStatusBar(
                state = barometerState,
                selectedFloor = selectedFloor,
                autoFollow = autoFollowBarometer,
                onToggleAutoFollow = { autoFollowBarometer = it },
                onCalibrateHere = {
                    val cal = barometerDetector.calibrateCurrentFloor(selectedFloor)
                    if (cal != null) {
                        SchoolMapStore.saveCalibration(context, cal)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        Toast.makeText(
                            context,
                            "Барометр откалиброван: $selectedFloor этаж (${String.format(Locale.US, "%.1f", cal.refPressureHpa)} гПа)",
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        Toast.makeText(context, "Ждём первое измерение барометра…", Toast.LENGTH_SHORT).show()
                    }
                },
            )

            // Переключатель этажей
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                mapConfig.floors.forEach { floorPlan ->
                    val isSelected = floorPlan.floor == activeFloorPlan.floor
                    val hasRouteHere = activeRoute?.segmentsByFloor?.containsKey(floorPlan.floor) == true
                    val isBaroFloor = barometerState.estimatedFloor == floorPlan.floor
                    val isNextLessonFloor = nextLessonRoom?.floor == floorPlan.floor
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedFloor = floorPlan.floor
                        },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = "${floorPlan.floor} эт.",
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                )
                                if (hasRouteHere) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                }
                                if (isNextLessonFloor) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.tertiary)
                                    )
                                }
                                if (isBaroFloor) {
                                    Icon(
                                        imageVector = Icons.Rounded.MyLocation,
                                        contentDescription = "По барометру",
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        },
                        shape = PillShape,
                    )
                }
            }

            // Интерактивный Canvas карты этажа (pan + pinch-zoom + tap room + живая синяя точка PDR)
            InteractiveFloorPlanCanvasCard(
                floorPlan = activeFloorPlan,
                stairsOnFloor = mapConfig.stairsOnFloor(activeFloorPlan.floor),
                routeSegment = activeRoute?.segmentsByFloor?.get(activeFloorPlan.floor).orEmpty(),
                routeFloors = activeRoute?.segmentsByFloor?.keys.orEmpty(),
                currentLessonRoomId = currentLessonRoom?.id,
                nextLessonRoomId = nextLessonRoom?.id,
                fromRoomId = fromRoomId,
                toRoomId = toRoomId,
                inspectedRoomId = inspectedRoomId,
                pdrState = pdrState,
                onJumpToPdrFloor = { selectedFloor = pdrState.floor },
                onRoomTapped = { tapped ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    inspectedRoomId = tapped.id
                },
            )

            // Панель живой внутренней навигации (PDR: шаги + гироскоп + барометр + Map-Matching)
            LiveIndoorPdrCard(
                pdrState = pdrState,
                showCompassCalibrator = showCompassCalibrator,
                onToggleLiveNav = ::toggleLivePdrNavigation,
                onToggleCalibrator = { showCompassCalibrator = !showCompassCalibrator },
                onSetNorthOffset = { offset -> pdrController.setNorthOffsetDeg(offset) },
                onAlignHeading = { dirDeg ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    pdrController.calibrateHeadingToMapDirection(dirDeg)
                },
                onJumpToPdrFloor = { selectedFloor = pdrState.floor },
            )

            // Кнопка 1-тап «Маршрут к следующему уроку»
            NextLessonQuickRouteCard(
                currentLesson = scheduleContext.currentLesson,
                nextLesson = scheduleContext.nextLesson,
                nextLessonRoom = nextLessonRoom,
                onBuildRoute = ::routeToNextLesson,
            )

            // Быстрый поиск кабинета
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                singleLine = true,
                placeholder = { Text("Найти кабинет (304, спортзал, столовая)…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                        }
                    }
                },
            )

            AnimatedVisibility(visible = searchMatches.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    searchMatches.forEach { room ->
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedFloor = room.floor
                                inspectedRoomId = room.id
                                searchQuery = ""
                            },
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Place,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = "${room.displayTitle} (${room.floor} эт.)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }

            // Карточка выбранного кабинета (Отсюда / Сюда)
            val inspectedRoom = inspectedRoomId?.let { mapConfig.roomById(it) }
            AnimatedVisibility(visible = inspectedRoom != null) {
                inspectedRoom?.let { room ->
                    Card(
                        shape = ExpressiveCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Place,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = room.displayTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "${room.floor} этаж · ${room.type.displayName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { inspectedRoomId = null }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        fromRoomId = room.id
                                        selectedFloor = room.floor
                                        if (toRoomId == room.id) toRoomId = null
                                        anchorPdrAtRoom(mapConfig, room, resetStats = true)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = PillShape,
                                ) {
                                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Отсюда (А)", maxLines = 1)
                                }
                                Button(
                                    onClick = {
                                        toRoomId = room.id
                                        if (fromRoomId == null || fromRoomId == room.id) {
                                            fromRoomId = pickDefaultStartRoom(mapConfig, excludeId = room.id)?.id
                                        }
                                        fromRoomId?.let { fId ->
                                            mapConfig.roomById(fId)?.let { selectedFloor = it.floor }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = PillShape,
                                ) {
                                    Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Сюда (Б)", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Пошаговые подсказки маршрута снизу
            AnimatedVisibility(visible = activeRoute != null) {
                activeRoute?.let { route ->
                    val fromRoom = fromRoomId?.let { mapConfig.roomById(it) }
                    val toRoom = toRoomId?.let { mapConfig.roomById(it) }
                    RouteGuidanceCard(
                        route = route,
                        fromRoom = fromRoom,
                        toRoom = toRoom,
                        selectedFloor = selectedFloor,
                        onSelectFloor = { selectedFloor = it },
                        onClearRoute = {
                            fromRoomId = null
                            toRoomId = null
                        },
                    )
                }
            }
        }
    }

    if (showAiWizardSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAiWizardSheet = false },
            sheetState = sheetState,
            windowInsets = WindowInsets(0, 0, 0, 0),
            shape = ExpressiveBottomSheetShape,
        ) {
            SchoolMapAiWizardSheetContent(
                initialSchoolName = mapConfig?.schoolName
                    ?.takeIf { it.isNotBlank() }
                    ?: studentProfile.schoolName.ifBlank { "Моя школа" },
                onImportSuccess = { imported ->
                    SchoolMapStore.save(context, imported)
                    selectedFloor = imported.availableFloors().firstOrNull() ?: 1
                    fromRoomId = null
                    toRoomId = null
                    inspectedRoomId = null
                    showAiWizardSheet = false
                    Toast.makeText(
                        context,
                        "Карта «${imported.schoolName}» загружена (${imported.floors.size} эт.)",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
        }
    }
}

@Composable
private fun SchoolMapEmptyStateCard(
    onLoadDemo: () -> Unit,
    onOpenAiWizard: () -> Unit,
) {
    Card(
        shape = ExpressiveHeroShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Map,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Text(
                text = "Интерактивная карта школы",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Многоэтажный план любой сложной формы (Г/П-корпуса, пристройки), навигатор маршрутов между кабинетами, автоопределение этажа по барометру и быстрый маршрут к следующему уроку.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onLoadDemo,
                modifier = Modifier.fillMaxWidth(),
                shape = PillShape,
            ) {
                Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Загрузить демо-карту (3 этажа)", fontWeight = FontWeight.Bold)
            }
            FilledTonalButton(
                onClick = onOpenAiWizard,
                modifier = Modifier.fillMaxWidth(),
                shape = PillShape,
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Создать / загрузить карту через ИИ", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun BarometerStatusBar(
    state: BarometerState,
    selectedFloor: Int,
    autoFollow: Boolean,
    onToggleAutoFollow: (Boolean) -> Unit,
    onCalibrateHere: () -> Unit,
) {
    Surface(
        shape = ExpressiveCardShape,
        color = if (state.hasBarometer) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (state.hasBarometer) Icons.Rounded.Sensors else Icons.Rounded.SensorsOff,
                contentDescription = null,
                tint = if (state.hasBarometer) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                val titleText = when {
                    !state.hasBarometer -> "Режим без датчика"
                    state.estimatedFloor != null && state.smoothedHpa != null -> {
                        val hpaStr = String.format(Locale.US, "%.1f", state.smoothedHpa)
                        "Барометр: ${state.estimatedFloor} эт. ($hpaStr гПа)"
                    }
                    state.smoothedHpa != null -> {
                        val hpaStr = String.format(Locale.US, "%.1f", state.smoothedHpa)
                        "Барометр: $hpaStr гПа · откалибруйте"
                    }
                    else -> "Барометр: ожидание сигнала…"
                }
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (state.hasBarometer) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitleText = when {
                    !state.hasBarometer -> "Старт берётся из текущего урока или выбранного кабинета"
                    state.calibration != null -> {
                        val deltaSign = if (state.altitudeDeltaMeters >= 0f) "+" else ""
                        val deltaStr = String.format(Locale.US, "%s%.1f м", deltaSign, state.altitudeDeltaMeters)
                        "Опора: ${state.calibration.refFloor} эт. · Δh $deltaStr · авто-этаж ${if (autoFollow) "вкл" else "выкл"}"
                    }
                    else -> "Нажмите кнопку справа, чтобы привязать давление к этажу"
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.hasBarometer) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (state.calibration != null) {
                        Surface(
                            onClick = { onToggleAutoFollow(!autoFollow) },
                            shape = PillShape,
                            color = if (autoFollow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = "Авто",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (autoFollow) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = onCalibrateHere,
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "Я на $selectedFloor эт.",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveFloorPlanCanvasCard(
    floorPlan: SchoolFloorPlan,
    stairsOnFloor: List<SchoolStair>,
    routeSegment: List<MapPoint2D>,
    routeFloors: Set<Int>,
    currentLessonRoomId: String?,
    nextLessonRoomId: String?,
    fromRoomId: String?,
    toRoomId: String?,
    inspectedRoomId: String?,
    pdrState: IndoorPdrState,
    onJumpToPdrFloor: () -> Unit,
    onRoomTapped: (SchoolRoom) -> Unit,
) {
    var scale by remember(floorPlan.floor) { mutableFloatStateOf(1f) }
    var panOffset by remember(floorPlan.floor) { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val latestOnRoomTapped by androidx.compose.runtime.rememberUpdatedState(onRoomTapped)

    val animatedLiveX by animateFloatAsState(
        targetValue = pdrState.position.x,
        animationSpec = tween(durationMillis = 220),
        label = "pdrLiveX",
    )
    val animatedLiveY by animateFloatAsState(
        targetValue = pdrState.position.y,
        animationSpec = tween(durationMillis = 220),
        label = "pdrLiveY",
    )
    val showLiveDotOnThisFloor = (pdrState.isTracking || pdrState.isCalibrated) && pdrState.floor == floorPlan.floor
    val liveBlueColor = Color(0xFF2563EB)

    val colorScheme = MaterialTheme.colorScheme
    val outlineFillColor = colorScheme.surfaceContainerHighest
    val outlineStrokeColor = colorScheme.outline
    val corridorColor = colorScheme.primary.copy(alpha = 0.10f)
    val corridorDashColor = colorScheme.primary.copy(alpha = 0.28f)
    val gridColor = colorScheme.outlineVariant.copy(alpha = 0.25f)
    val routeGlowColor = colorScheme.primary.copy(alpha = 0.28f)
    val routeLineColor = colorScheme.primary
    val currentLessonColor = Color(0xFF16A34A)
    val nextLessonColor = Color(0xFFEA580C)
    val startPinColor = colorScheme.primary
    val endPinColor = colorScheme.error
    val textPrimaryArgb = colorScheme.onSurface.toArgb()
    val textSecondaryArgb = colorScheme.onSurfaceVariant.toArgb()
    val stairTintColor = colorScheme.tertiary

    Card(
        shape = ExpressiveHeroShape,
        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(356.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(floorPlan.floor) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(0.85f, 4.0f)
                            scale = newScale
                            val maxPan = (canvasSize.width.coerceAtLeast(300) * 0.65f) * newScale
                            panOffset = Offset(
                                x = (panOffset.x + pan.x).coerceIn(-maxPan, maxPan),
                                y = (panOffset.y + pan.y).coerceIn(-maxPan, maxPan),
                            )
                        }
                    }
                    .pointerInput(floorPlan.floor, floorPlan.rooms) {
                        detectTapGestures { tapOffset ->
                            if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectTapGestures
                            val baseScale = min(canvasSize.width / 100f, canvasSize.height / 100f) * 0.90f
                            val cx = canvasSize.width / 2f
                            val cy = canvasSize.height / 2f
                            val worldX = ((tapOffset.x - cx - panOffset.x) / (baseScale * scale)) + 50f
                            val worldY = ((tapOffset.y - cy - panOffset.y) / (baseScale * scale)) + 50f
                            val tapWorld = MapPoint2D(worldX, worldY)
                            val hit = floorPlan.rooms.firstOrNull { it.containsPoint(tapWorld) }
                            if (hit != null) {
                                latestOnRoomTapped(hit)
                            }
                        }
                    },
            ) {
                val baseScale = min(size.width / 100f, size.height / 100f) * 0.90f
                val effectiveScale = baseScale * scale
                val cx = size.width / 2f
                val cy = size.height / 2f

                fun toScreen(p: MapPoint2D): Offset = Offset(
                    x = cx + (p.x - 50f) * effectiveScale + panOffset.x,
                    y = cy + (p.y - 50f) * effectiveScale + panOffset.y,
                )

                // 1. Фоновая архитектурная сетка
                val step = 10f
                var g = 0f
                while (g <= 100f) {
                    val a = toScreen(MapPoint2D(g, 0f))
                    val b = toScreen(MapPoint2D(g, 100f))
                    drawLine(gridColor, a, b, strokeWidth = 1f)
                    val c = toScreen(MapPoint2D(0f, g))
                    val d = toScreen(MapPoint2D(100f, g))
                    drawLine(gridColor, c, d, strokeWidth = 1f)
                    g += step
                }

                // 2. Сложный многоугольник этажа (outline)
                if (floorPlan.outline.size >= 3) {
                    val outlinePath = Path().apply {
                        val first = toScreen(floorPlan.outline.first())
                        moveTo(first.x, first.y)
                        for (i in 1 until floorPlan.outline.size) {
                            val pt = toScreen(floorPlan.outline[i])
                            lineTo(pt.x, pt.y)
                        }
                        close()
                    }
                    drawPath(path = outlinePath, color = outlineFillColor, style = Fill)
                    drawPath(
                        path = outlinePath,
                        color = outlineStrokeColor,
                        style = Stroke(width = 3.2f * scale.coerceAtMost(1.8f), join = StrokeJoin.Round),
                    )
                }

                // 3. Коридоры
                floorPlan.corridors.forEach { (start, end) ->
                    val s = toScreen(start)
                    val e = toScreen(end)
                    drawLine(
                        color = corridorColor,
                        start = s,
                        end = e,
                        strokeWidth = (6.5f * effectiveScale).coerceIn(10f, 36f),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = corridorDashColor,
                        start = s,
                        end = e,
                        strokeWidth = 2f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)),
                    )
                }

                // 4. Кабинеты (прямоугольные и многоугольные)
                val numberPaint = Paint().apply {
                    isAntiAlias = true
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    color = textPrimaryArgb
                }
                val labelPaint = Paint().apply {
                    isAntiAlias = true
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                    color = textSecondaryArgb
                }

                floorPlan.rooms.forEach { room ->
                    val isCurrent = room.id == currentLessonRoomId
                    val isNext = room.id == nextLessonRoomId
                    val isStart = room.id == fromRoomId
                    val isEnd = room.id == toRoomId
                    val isInspected = room.id == inspectedRoomId

                    val baseFill = roomTypeFillColor(room.type, colorScheme)
                    val fillColor = when {
                        isCurrent -> currentLessonColor.copy(alpha = 0.28f)
                        isNext -> nextLessonColor.copy(alpha = 0.28f)
                        isStart -> startPinColor.copy(alpha = 0.26f)
                        isEnd -> endPinColor.copy(alpha = 0.26f)
                        isInspected -> colorScheme.primaryContainer.copy(alpha = 0.85f)
                        else -> baseFill
                    }
                    val borderColor = when {
                        isCurrent -> currentLessonColor
                        isNext -> nextLessonColor
                        isStart -> startPinColor
                        isEnd -> endPinColor
                        isInspected -> colorScheme.primary
                        else -> colorScheme.outline.copy(alpha = 0.55f)
                    }
                    val borderWidth = if (isCurrent || isNext || isStart || isEnd || isInspected) {
                        3.8f
                    } else {
                        1.6f
                    }

                    if (room.polygon.size >= 3) {
                        val polyPath = Path().apply {
                            val first = toScreen(room.polygon.first())
                            moveTo(first.x, first.y)
                            for (i in 1 until room.polygon.size) {
                                val pt = toScreen(room.polygon[i])
                                lineTo(pt.x, pt.y)
                            }
                            close()
                        }
                        drawPath(polyPath, color = fillColor, style = Fill)
                        drawPath(polyPath, color = borderColor, style = Stroke(width = borderWidth, join = StrokeJoin.Round))
                    } else {
                        val topLeft = toScreen(MapPoint2D(room.x, room.y))
                        val rectW = room.w * effectiveScale
                        val rectH = room.h * effectiveScale
                        val corner = (4f * scale).coerceIn(4f, 14f)
                        drawRoundRect(
                            color = fillColor,
                            topLeft = topLeft,
                            size = Size(rectW, rectH),
                            cornerRadius = CornerRadius(corner, corner),
                        )
                        drawRoundRect(
                            color = borderColor,
                            topLeft = topLeft,
                            size = Size(rectW, rectH),
                            cornerRadius = CornerRadius(corner, corner),
                            style = Stroke(width = borderWidth),
                        )
                    }

                    // Подпись кабинета
                    val centerScreen = toScreen(room.center)
                    val roomWidthPx = room.w * effectiveScale
                    val roomHeightPx = room.h * effectiveScale
                    val titleText = room.shortCaption
                    numberPaint.textSize = (effectiveScale * 3.1f).coerceIn(16f, 36f)
                    val showSubLabel = room.number.isNotBlank() &&
                        room.label.isNotBlank() &&
                        roomHeightPx >= 42f &&
                        roomWidthPx >= 38f
                    val titleY = if (showSubLabel) {
                        centerScreen.y - numberPaint.textSize * 0.12f
                    } else {
                        centerScreen.y + numberPaint.textSize * 0.35f
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        titleText.take(10),
                        centerScreen.x,
                        titleY,
                        numberPaint,
                    )
                    if (showSubLabel) {
                        labelPaint.textSize = (effectiveScale * 2.0f).coerceIn(12f, 22f)
                        val maxChars = (roomWidthPx / (labelPaint.textSize * 0.56f)).roundToInt().coerceIn(4, 14)
                        val shortSub = if (room.label.length > maxChars) {
                            room.label.take((maxChars - 1).coerceAtLeast(3)) + "…"
                        } else {
                            room.label
                        }
                        drawContext.canvas.nativeCanvas.drawText(
                            shortSub,
                            centerScreen.x,
                            centerScreen.y + labelPaint.textSize * 1.15f,
                            labelPaint,
                        )
                    }
                }

                // 5. Лестницы
                stairsOnFloor.forEach { stair ->
                    val pos = toScreen(stair.position)
                    val r = (effectiveScale * 3.0f).coerceIn(12f, 24f)
                    drawCircle(color = stairTintColor.copy(alpha = 0.22f), radius = r * 1.3f, center = pos)
                    drawCircle(color = stairTintColor, radius = r, center = pos)
                    // Ступеньки внутри круга
                    val stepPath = Path().apply {
                        moveTo(pos.x - r * 0.45f, pos.y + r * 0.35f)
                        lineTo(pos.x - r * 0.15f, pos.y + r * 0.35f)
                        lineTo(pos.x - r * 0.15f, pos.y + r * 0.05f)
                        lineTo(pos.x + r * 0.15f, pos.y + r * 0.05f)
                        lineTo(pos.x + r * 0.15f, pos.y - r * 0.25f)
                        lineTo(pos.x + r * 0.45f, pos.y - r * 0.25f)
                    }
                    drawPath(
                        path = stepPath,
                        color = Color.White,
                        style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                // 6. Линия маршрута на текущем этаже
                if (routeSegment.size >= 2) {
                    val routePath = Path().apply {
                        val first = toScreen(routeSegment.first())
                        moveTo(first.x, first.y)
                        for (i in 1 until routeSegment.size) {
                            val pt = toScreen(routeSegment[i])
                            lineTo(pt.x, pt.y)
                        }
                    }
                    drawPath(
                        path = routePath,
                        color = routeGlowColor,
                        style = Stroke(width = 14f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawPath(
                        path = routePath,
                        color = routeLineColor,
                        style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    val firstPt = toScreen(routeSegment.first())
                    val lastPt = toScreen(routeSegment.last())
                    drawRouteEndpointMarker(firstPt, startPinColor)
                    drawRouteEndpointMarker(lastPt, endPinColor)
                } else if (routeSegment.size == 1) {
                    val pt = toScreen(routeSegment.first())
                    drawRouteEndpointMarker(pt, startPinColor)
                }

                // 7. Живая синяя точка PDR + конус направления (headingDeg) + след шагов
                if (showLiveDotOnThisFloor) {
                    if (pdrState.trail.size >= 2) {
                        val trailPath = Path().apply {
                            val first = toScreen(pdrState.trail.first())
                            moveTo(first.x, first.y)
                            for (i in 1 until pdrState.trail.size) {
                                val pt = toScreen(pdrState.trail[i])
                                lineTo(pt.x, pt.y)
                            }
                        }
                        drawPath(
                            path = trailPath,
                            color = liveBlueColor.copy(alpha = 0.42f),
                            style = Stroke(
                                width = 4.2f,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                            ),
                        )
                    }

                    val dotScreen = toScreen(MapPoint2D(animatedLiveX, animatedLiveY))
                    val coneRadius = (effectiveScale * 11.5f).coerceIn(40f, 92f)
                    val sweepDeg = 58f
                    val startAngleDeg = (pdrState.headingDeg - 90f) - sweepDeg / 2f

                    // Конус направления взгляда (headingDeg)
                    drawArc(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                liveBlueColor.copy(alpha = if (pdrState.isTracking) 0.46f else 0.26f),
                                liveBlueColor.copy(alpha = if (pdrState.isTracking) 0.14f else 0.06f),
                                Color.Transparent,
                            ),
                            center = dotScreen,
                            radius = coneRadius,
                        ),
                        startAngle = startAngleDeg,
                        sweepAngle = sweepDeg,
                        useCenter = true,
                        topLeft = Offset(dotScreen.x - coneRadius, dotScreen.y - coneRadius),
                        size = Size(coneRadius * 2f, coneRadius * 2f),
                    )

                    // Ореол текущей точности / накопленного дрейфа
                    val haloRadius = (18f + pdrState.estimatedDriftUnits * effectiveScale * 0.55f).coerceIn(18f, 44f)
                    drawCircle(
                        color = liveBlueColor.copy(alpha = 0.16f),
                        radius = haloRadius,
                        center = dotScreen,
                    )

                    // Живая синяя точка пользователя
                    drawCircle(color = Color.White, radius = 12.5f, center = dotScreen)
                    drawCircle(color = liveBlueColor, radius = 8.5f, center = dotScreen)
                }
            }

            // Плашка текущего этажа (верхний левый угол)
            Surface(
                shape = PillShape,
                color = colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = colorScheme.primary,
                    )
                    Text(
                        text = floorPlan.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (routeFloors.size > 1 && floorPlan.floor in routeFloors) {
                        Text(
                            text = "· маршрут",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Живой бейдж PDR в правом верхнем углу карты (если активна живая навигация)
            if (pdrState.isTracking) {
                val onDifferentFloor = pdrState.floor != floorPlan.floor
                Surface(
                    onClick = onJumpToPdrFloor,
                    shape = PillShape,
                    color = if (onDifferentFloor) {
                        liveBlueColor
                    } else {
                        colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (onDifferentFloor) Color.White else liveBlueColor),
                        )
                        Text(
                            text = if (onDifferentFloor) {
                                "Вы на ${pdrState.floor} эт."
                            } else {
                                "${pdrState.stepCount} ш. · ${pdrState.headingDeg.roundToInt()}°"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (onDifferentFloor) Color.White else colorScheme.onSurface,
                        )
                    }
                }
            }

            // Кнопки масштаба (нижний правый угол)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalIconButton(
                    onClick = { scale = (scale * 1.28f).coerceAtMost(4.0f) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Увеличить", modifier = Modifier.size(18.dp))
                }
                FilledTonalIconButton(
                    onClick = { scale = (scale / 1.28f).coerceAtLeast(0.85f) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Уменьшить", modifier = Modifier.size(18.dp))
                }
                FilledTonalIconButton(
                    onClick = {
                        scale = 1f
                        panOffset = Offset.Zero
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "Сбросить вид", modifier = Modifier.size(16.dp))
                }
            }

            // Компактная легенда (нижний левый угол)
            Surface(
                shape = PillShape,
                color = colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LegendDotItem(color = currentLessonColor, label = "Сейчас")
                    LegendDotItem(color = nextLessonColor, label = "След.")
                    LegendDotItem(color = stairTintColor, label = "Лестн.")
                    if (showLiveDotOnThisFloor) {
                        LegendDotItem(color = liveBlueColor, label = "Вы")
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawRouteEndpointMarker(center: Offset, color: Color) {
    drawCircle(color = Color.White, radius = 11f, center = center)
    drawCircle(color = color, radius = 7.5f, center = center)
}

@Composable
private fun LegendDotItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun roomTypeFillColor(
    type: SchoolRoomType,
    colorScheme: androidx.compose.material3.ColorScheme,
): Color = when (type) {
    SchoolRoomType.CLASSROOM -> colorScheme.surface
    SchoolRoomType.GYM -> Color(0xFF10B981).copy(alpha = 0.16f)
    SchoolRoomType.CANTEEN -> Color(0xFFF59E0B).copy(alpha = 0.18f)
    SchoolRoomType.WC -> Color(0xFF0EA5E9).copy(alpha = 0.16f)
    SchoolRoomType.LIBRARY -> Color(0xFF8B5CF6).copy(alpha = 0.16f)
    SchoolRoomType.EXIT -> Color(0xFF22C55E).copy(alpha = 0.22f)
    SchoolRoomType.STAIRS -> colorScheme.tertiaryContainer.copy(alpha = 0.55f)
    SchoolRoomType.OTHER -> Color(0xFFEC4899).copy(alpha = 0.14f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LiveIndoorPdrCard(
    pdrState: IndoorPdrState,
    showCompassCalibrator: Boolean,
    onToggleLiveNav: () -> Unit,
    onToggleCalibrator: () -> Unit,
    onSetNorthOffset: (Float) -> Unit,
    onAlignHeading: (Float) -> Unit,
    onJumpToPdrFloor: () -> Unit,
) {
    val liveBlue = Color(0xFF2563EB)
    val caps = pdrState.capabilities

    Card(
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (pdrState.isTracking) {
                liveBlue.copy(alpha = 0.11f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        border = if (pdrState.isTracking) {
            BorderStroke(1.2.dp, liveBlue.copy(alpha = 0.45f))
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (pdrState.isTracking) liveBlue else MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Explore,
                            contentDescription = null,
                            tint = if (pdrState.isTracking) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (pdrState.isTracking) {
                            "Живая навигация активна"
                        } else {
                            "Внутренняя навигация (PDR)"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = caps.summaryLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (pdrState.isTracking || pdrState.isCalibrated) {
                    FilledTonalIconButton(
                        onClick = onToggleCalibrator,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Калибровка компаса карты",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Главная кнопка запуска/остановки живой навигации
            Button(
                onClick = onToggleLiveNav,
                modifier = Modifier.fillMaxWidth(),
                shape = PillShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (pdrState.isTracking) MaterialTheme.colorScheme.error else liveBlue,
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    imageVector = if (pdrState.isTracking) Icons.Rounded.Stop else Icons.Rounded.MyLocation,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (pdrState.isTracking) {
                        "Остановить живую навигацию"
                    } else {
                        "Живая навигация (шаги + гироскоп + барометр)"
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Бейдж: Последний поворот / Шагов / Этаж
            AnimatedVisibility(visible = pdrState.isTracking || pdrState.stepCount > 0 || pdrState.lastTurn != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val turnBadgeText = pdrState.lastTurn?.let { ev ->
                            val snapMark = if (ev.snappedJunction != null) " · дрейф 0" else ""
                            "${ev.type.shortBadge}$snapMark"
                        } ?: "Поворот: прямо"

                        PdrTelemetryBadge(
                            label = "Последний поворот",
                            value = turnBadgeText,
                            accent = if (pdrState.lastTurn != null) liveBlue else MaterialTheme.colorScheme.secondary,
                        )
                        PdrTelemetryBadge(
                            label = "Шагов",
                            value = "${pdrState.stepCount} (${String.format(Locale.US, "%.0f", pdrState.distanceMeters)} м)",
                            accent = MaterialTheme.colorScheme.primary,
                        )
                        PdrTelemetryBadge(
                            label = "Этаж",
                            value = "${pdrState.floor} эт." + (pdrState.lastSnappedStair?.let { " · ${it.label}" } ?: ""),
                            accent = MaterialTheme.colorScheme.tertiary,
                            onClick = onJumpToPdrFloor,
                        )
                    }

                    if (pdrState.statusText.isNotBlank()) {
                        Text(
                            text = "${pdrState.statusText} · курс ${pdrState.headingDeg.roundToInt()}°",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Калибровка ориентации карты (northOffsetDeg) в 1 тап или ползунком
            AnimatedVisibility(visible = showCompassCalibrator) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Ориентация карты (поправка: ${pdrState.northOffsetDeg.roundToInt()}° · курс: ${pdrState.headingDeg.roundToInt()}°)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Slider(
                            value = pdrState.northOffsetDeg.coerceIn(0f, 359f),
                            onValueChange = { onSetNorthOffset(it) },
                            valueRange = 0f..359f,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                "↑ Верх" to 0f,
                                "→ Право" to 90f,
                                "↓ Низ" to 180f,
                                "← Лево" to 270f,
                            ).forEach { (caption, deg) ->
                                FilterChip(
                                    selected = abs(shortestAngleDeltaDeg(pdrState.headingDeg, deg)) < 25f,
                                    onClick = { onAlignHeading(deg) },
                                    label = { Text(caption, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    shape = PillShape,
                                    modifier = Modifier.weight(1f),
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
private fun PdrTelemetryBadge(
    label: String,
    value: String,
    accent: Color,
    onClick: (() -> Unit)? = null,
) {
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            color = accent.copy(alpha = 0.12f),
        ) {
            content()
        }
    } else {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = accent.copy(alpha = 0.12f),
        ) {
            content()
        }
    }
}

@Composable
private fun NextLessonQuickRouteCard(
    currentLesson: LessonScheduleItem?,
    nextLesson: LessonScheduleItem?,
    nextLessonRoom: SchoolRoom?,
    onBuildRoute: () -> Unit,
) {
    Card(
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    val subtitle = when {
                        nextLesson != null -> {
                            val roomSuffix = nextLesson.room.takeIf { it.isNotBlank() }?.let { " · каб. $it" }.orEmpty()
                            "Следующий: ${nextLesson.subject} (${nextLesson.startTime})$roomSuffix"
                        }
                        currentLesson != null -> "Сейчас идёт: ${currentLesson.subject} · уроков больше нет"
                        else -> "Расписание на сегодня пока пустое"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (nextLessonRoom != null) {
                        Text(
                            text = "Найден на карте: ${nextLessonRoom.displayTitle} (${nextLessonRoom.floor} этаж)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Button(
                onClick = onBuildRoute,
                modifier = Modifier.fillMaxWidth(),
                shape = PillShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(Icons.Rounded.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Маршрут к следующему уроку", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RouteGuidanceCard(
    route: SchoolRoute,
    fromRoom: SchoolRoom?,
    toRoom: SchoolRoom?,
    selectedFloor: Int,
    onSelectFloor: (Int) -> Unit,
    onClearRoute: () -> Unit,
) {
    Card(
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.DirectionsWalk,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${fromRoom?.shortCaption ?: "Старт"} → ${toRoom?.shortCaption ?: "Финиш"}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    val timeLabel = formatRouteDuration(route.estimatedSeconds)
                    val stairsLabel = if (route.floorChanges == 0) {
                        "без лестниц"
                    } else {
                        "переходов этажей: ${route.floorChanges}"
                    }
                    Text(
                        text = "~$timeLabel · $stairsLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onClearRoute) {
                    Text("Сбросить")
                }
            }

            if (route.segmentsByFloor.size > 1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stairs,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.tertiary,
                    )
                    Text(
                        text = "Этажи маршрута:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    route.segmentsByFloor.keys.forEach { fl ->
                        Surface(
                            onClick = { onSelectFloor(fl) },
                            shape = PillShape,
                            color = if (fl == selectedFloor) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                        ) {
                            Text(
                                text = "$fl эт.",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (fl == selectedFloor) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                route.steps.forEachIndexed { index, stepText ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (index == route.steps.lastIndex) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            modifier = Modifier.size(22.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (index == route.steps.lastIndex) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                } else {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                        Text(
                            text = stepText,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SchoolMapAiWizardSheetContent(
    initialSchoolName: String,
    onImportSuccess: (SchoolMapConfig) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val advSettings = remember(context) { VibeAdvancedSettingsStore.current(context) }

    var schoolName by remember { mutableStateOf(initialSchoolName) }
    var floorCount by remember { mutableIntStateOf(3) }
    var irregularFloors by remember { mutableStateOf(true) }
    var roomNumberingHint by remember { mutableStateOf("101–108, 201–208, 301–312") }
    var floorHeightMeters by remember { mutableFloatStateOf(3.5f) }
    var jsonInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val openJsonFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            errorMessage = "Не удалось прочитать выбранный файл."
        } else {
            jsonInput = text
            errorMessage = null
            parseSchoolMapJson(text)
                .onSuccess { onImportSuccess(it) }
                .onFailure { err -> errorMessage = err.message ?: "Ошибка разбора JSON." }
        }
    }

    fun currentPrompt(): String = buildSchoolMapAiPrompt(
        SchoolMapWizardParams(
            schoolName = schoolName,
            floorCount = floorCount,
            irregularFloors = irregularFloors,
            roomNumberingHint = roomNumberingHint,
            floorHeightMeters = floorHeightMeters,
        )
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Создать / загрузить карту через ИИ",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Настройте параметры, скопируйте промпт и отправьте его с фото плана эвакуации в ИИ. ИИ сначала уточнит сложные детали, а затем выдаст готовый JSON.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = schoolName,
            onValueChange = { schoolName = it },
            label = { Text("Название школы") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Количество этажей: $floorCount",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                (1..6).forEach { count ->
                    FilterChip(
                        selected = floorCount == count,
                        onClick = { floorCount = count },
                        label = { Text("$count") },
                        shape = PillShape,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { irregularFloors = !irregularFloors }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Сложная форма этажей",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Г/П-образная, пристройки, разный размер этажей",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = irregularFloors, onCheckedChange = { irregularFloors = it })
            }
        }

        OutlinedTextField(
            value = roomNumberingHint,
            onValueChange = { roomNumberingHint = it },
            label = { Text("Подсказка по нумерации кабинетов") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Высота этажа (для барометра): ${String.format(Locale.US, "%.1f", floorHeightMeters)} м",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Slider(
                value = floorHeightMeters,
                onValueChange = { floorHeightMeters = (it * 10f).roundToInt() / 10f },
                valueRange = 2.6f..5.0f,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    val prompt = currentPrompt()
                    copyToClipboard(context, "Промпт карты школы", prompt)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    Toast.makeText(context, "Промпт скопирован в буфер", Toast.LENGTH_SHORT).show()
                },
                shape = PillShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Скопировать промпт", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(
                onClick = {
                    val prompt = currentPrompt()
                    copyToClipboard(context, "Промпт карты школы", prompt)
                    val aiUrl = advSettings.resolveExternalAiUrl()
                    val aiName = advSettings.preferredExternalAi.label
                    Toast.makeText(context, "Промпт скопирован — вставьте в $aiName", Toast.LENGTH_LONG).show()
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(aiUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                },
                shape = PillShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Открыть ИИ", maxLines = 1)
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        Text(
            text = "Импорт готового JSON",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )

        OutlinedTextField(
            value = jsonInput,
            onValueChange = {
                jsonInput = it
                errorMessage = null
            },
            label = { Text("Вставьте ответ ИИ или JSON-карту") },
            minLines = 3,
            maxLines = 6,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp),
        )

        if (!errorMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    val clip = readClipboardText(context)
                    if (clip.isBlank()) {
                        errorMessage = "Буфер обмена пуст."
                    } else {
                        jsonInput = clip
                        errorMessage = null
                    }
                },
                shape = PillShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Из буфера", maxLines = 1)
            }
            FilledTonalButton(
                onClick = {
                    openJsonFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                shape = PillShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Файл .json", maxLines = 1)
            }
        }

        Button(
            onClick = {
                parseSchoolMapJson(jsonInput)
                    .onSuccess { onImportSuccess(it) }
                    .onFailure { err -> errorMessage = err.message ?: "Некорректный JSON карты школы." }
            },
            enabled = jsonInput.isNotBlank(),
            shape = PillShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Импортировать JSON-карту", fontWeight = FontWeight.Bold)
        }

        OutlinedButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onImportSuccess(createDemoIrregularSchoolMap())
            },
            shape = PillShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Загрузить демо-карту (3 этажа)")
        }
    }
}

private fun resolveCurrentAndNextLessons(
    todayLessons: List<LessonScheduleItem>,
    tomorrowLessons: List<LessonScheduleItem>,
): ScheduleLessonContext {
    val activeToday = todayLessons
        .filter { !it.isCanceled }
        .sortedWith(compareBy<LessonScheduleItem>({ parseTimeOrNull(it.startTime) ?: LocalTime.MAX }, { it.lessonNumber }))
    val now = LocalTime.now()

    val ongoing = activeToday.firstOrNull { lesson ->
        if (lesson.isOngoing) return@firstOrNull true
        val start = parseTimeOrNull(lesson.startTime) ?: return@firstOrNull false
        val end = parseTimeOrNull(lesson.endTime) ?: return@firstOrNull false
        !now.isBefore(start) && !now.isAfter(end)
    }

    val nextToday = if (ongoing != null) {
        val idx = activeToday.indexOf(ongoing)
        activeToday.drop(idx + 1).firstOrNull()
    } else {
        activeToday.firstOrNull { lesson ->
            val start = parseTimeOrNull(lesson.startTime)
            start != null && start.isAfter(now)
        }
    }

    val nextFallback = nextToday ?: tomorrowLessons
        .filter { !it.isCanceled }
        .sortedWith(compareBy<LessonScheduleItem>({ parseTimeOrNull(it.startTime) ?: LocalTime.MAX }, { it.lessonNumber }))
        .firstOrNull()

    return ScheduleLessonContext(
        currentLesson = ongoing,
        nextLesson = nextFallback,
    )
}

private fun parseTimeOrNull(raw: String): LocalTime? {
    val clean = raw.trim()
    if (clean.isBlank()) return null
    val parts = clean.split(":")
    if (parts.size < 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].take(2).toIntOrNull() ?: return null
    return runCatching { LocalTime.of(h, m) }.getOrNull()
}

private fun formatRouteDuration(seconds: Int): String {
    if (seconds <= 0) return "0 сек"
    if (seconds < 60) return "$seconds сек"
    val mins = seconds / 60
    val rem = seconds % 60
    return if (rem == 0) "$mins мин" else "$mins мин $rem сек"
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

private fun readClipboardText(context: Context): String {
    return runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cm?.primaryClip
        if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        } else {
            ""
        }
    }.getOrDefault("")
}
