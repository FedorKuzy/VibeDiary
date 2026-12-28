package ru.mesh.expressive.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.local.ExternalAiTarget
import ru.mesh.expressive.data.local.ScheduleNotifyDeliveryMode
import ru.mesh.expressive.data.local.SubjectReplacementIgnoreRule
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.PrivacyMaskCategory
import ru.mesh.expressive.data.notifications.EveningBackpackReminderManager
import ru.mesh.expressive.data.notifications.HotPointsReminderManager
import ru.mesh.expressive.ui.components.gyroParallax3D
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import ru.mesh.expressive.util.ProfileNameFormatter
import ru.mesh.expressive.util.ScheduleChangeNotificationHelper
import ru.mesh.expressive.util.ThemePresetShareCodec
import ru.mesh.expressive.util.decodeThemeCode
import ru.mesh.expressive.util.encodeThemeCode
import ru.mesh.expressive.widget.CustomDashboardWidgetProvider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Subject
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.mesh.expressive.ui.components.Button
import ru.mesh.expressive.ui.components.FilledTonalButton
import ru.mesh.expressive.ui.components.OutlinedButton
import ru.mesh.expressive.ui.components.TextButton
import ru.mesh.expressive.ui.components.IconButton
import ru.mesh.expressive.ui.components.*
import ru.mesh.expressive.ui.components.searchHighlight
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MainTab
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    viewModel: MeshMainViewModel,
    isMonetEnabled: Boolean,
    onToggleMonet: (Boolean) -> Unit,
    onNavigateToAuth: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val profile by viewModel.studentProfile.collectAsState()
    val isCompactSchedule by viewModel.isCompactSchedule.collectAsState()
    val showWeightedGpa by viewModel.showWeightedGpa.collectAsState()
    val hideCompletedQuests by viewModel.hideCompletedQuests.collectAsState()
    val enableSpringPhysics by viewModel.enableSpringPhysics.collectAsState()
    val hideEmptyScheduleDays by viewModel.hideEmptyScheduleDays.collectAsState()
    val hideExtraActivities by viewModel.hideExtraActivities.collectAsState()
    val gpaTargetScore by viewModel.gpaTargetScore.collectAsState()
    val autoRefreshMinutes by viewModel.autoRefreshMinutes.collectAsState()
    val gamification by viewModel.gamificationProfile.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val isAmoledDark by viewModel.isAmoledDark.collectAsState()
    val studyPeriodMode by viewModel.studyPeriodMode.collectAsState()
    val startTab by viewModel.startTab.collectAsState()
    val homeworkTabsOrder by viewModel.homeworkTabsOrder.collectAsState()
    val homeworkDefaultTab by viewModel.homeworkDefaultTab.collectAsState()
    val customDisplayName by viewModel.customDisplayName.collectAsState()
    val privacyMode by viewModel.privacyMode.collectAsState()
    val hapticFeedbackEnabled by viewModel.hapticFeedbackEnabled.collectAsState()
    val hideCompletedHomework by viewModel.hideCompletedHomework.collectAsState()
    val bypassVpnForNetwork by viewModel.bypassVpnForNetwork.collectAsState()
    val notifyConfig by viewModel.marksNotifyConfig.collectAsState()
    val dockStyle by viewModel.dockStyle.collectAsState()
    val dockRightAction by viewModel.dockRightAction.collectAsState()
    val menuStyle by viewModel.menuStyle.collectAsState()
    val searchPlacement by viewModel.searchPlacement.collectAsState()
    val eventsFeedPlacement by viewModel.eventsFeedPlacement.collectAsState()
    val accentPresetId by viewModel.accentPresetId.collectAsState()
    val appFontId by viewModel.appFontId.collectAsState()
    val appFontScale by viewModel.appFontScale.collectAsState()
    val appFontWeightDelta by viewModel.appFontWeightDelta.collectAsState()
    val childrenList by viewModel.childrenList.collectAsState()
    val isParentAccount by viewModel.isParentAccount.collectAsState()
    val customAccentArgb by viewModel.customAccentArgb.collectAsState()
    val wallpaperAccentArgb by viewModel.wallpaperAccentArgb.collectAsState()
    val themeReveal = ru.mesh.expressive.ui.components.LocalThemeReveal.current
    val wallpaperPath by viewModel.wallpaperPath.collectAsState()
    val wallpaperDim by viewModel.wallpaperDim.collectAsState()
    val wallpaperBlur by viewModel.wallpaperBlur.collectAsState()
    val isTranslucentCards by viewModel.isTranslucentCards.collectAsState()
    val cardOpacity by viewModel.cardOpacity.collectAsState()
    val dockOpacity by viewModel.dockOpacity.collectAsState()
    val dockTabs by viewModel.dockTabs.collectAsState()
    val drawerVisibleTabs by viewModel.drawerVisibleTabs.collectAsState()
    val isCollegeRegion by viewModel.isCollegeRegion.collectAsState()
    val customClubs by viewModel.customClubs.collectAsState()
    val isAntiStressMode by viewModel.isAntiStressMode.collectAsState()
    val cardCornerScale by viewModel.cardCornerScale.collectAsState()
    val liveLessonStatusEnabled by viewModel.liveLessonStatusEnabled.collectAsState()
    val mealsLowBalanceThresholdRub by viewModel.mealsLowBalanceThresholdRub.collectAsState()
    val mealsDailyLimitRub by viewModel.mealsDailyLimitRub.collectAsState()
    val promotionDiag by ru.mesh.expressive.util.FocusTimerManager.lastPromotionDiagnostics.collectAsState()
    val subjectSummaries by viewModel.subjectSummaries.collectAsState()
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val scheduleTomorrow by viewModel.scheduleTomorrow.collectAsState()
    val homeworkList by viewModel.homeworkList.collectAsState()
    val roundingLimits by viewModel.roundingLimits.collectAsState()
    val activeGpa by viewModel.activeGpa.collectAsState()
    val periodsSchedules by viewModel.periodsSchedules.collectAsState()
    val corePeriods by viewModel.corePeriods.collectAsState()
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()

    LaunchedEffect(Unit) {
        VibeAdvancedSettingsStore.load(context)
    }

    var preLessonAlertConfig by remember {
        mutableStateOf(ru.mesh.expressive.util.PreLessonAlertManager.load(context))
    }
    var showCustomWidgetStudio by remember { mutableStateOf(false) }

    var pendingAdvNotifAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val advNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingAdvNotifAction
        pendingAdvNotifAction = null
        if (granted) {
            action?.invoke()
        } else {
            Toast.makeText(context, "Разрешение на уведомления не выдано", Toast.LENGTH_SHORT).show()
        }
    }

    fun ensureAdvNotifPermission(onGranted: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            !ru.mesh.expressive.util.MarksNotificationManager.hasNotificationPermission(context)
        ) {
            pendingAdvNotifAction = onGranted
            advNotifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onGranted()
        }
    }

    fun syncEveningBackpackReminder(updated: VibeAdvancedSettings) {
        if (!updated.eveningBackpackEnabled) {
            EveningBackpackReminderManager.cancel(context)
            return
        }
        val todayIso = java.time.LocalDate.now().toString()
        val tomorrowIso = java.time.LocalDate.now().plusDays(1).toString()
        val tomorrowLessons = weekSchedule[tomorrowIso]?.takeIf { it.isNotEmpty() } ?: scheduleTomorrow
        val nextSchoolDay = computeNextSchoolDayInfo()
        val tomorrowHw = homeworkList.filter { it.matchesNextSchoolDay(nextSchoolDay) }
        val predicted = EveningBackpackReminderManager.buildPredictedTestsSummary(
            subjects = subjectSummaries,
            homeworks = homeworkList,
            tomorrowLessons = tomorrowLessons,
            todayIso = todayIso,
        )
        EveningBackpackReminderManager.scheduleFromSettings(
            context = context,
            tomorrowLessons = tomorrowLessons,
            tomorrowHomework = tomorrowHw,
            predictedTestsSummary = predicted,
        )
    }

    fun syncHotPointsReminder(updated: VibeAdvancedSettings) {
        if (!updated.hotPointsReminderEnabled) {
            HotPointsReminderManager.cancel(context)
            return
        }
        if (subjectSummaries.isNotEmpty()) {
            HotPointsReminderManager.schedule(context, subjectSummaries)
        } else {
            HotPointsReminderManager.rescheduleFromCache(context)
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = ru.mesh.expressive.util.VibeBackupManager.exportJson(context, viewModel.sessionManager)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось открыть файл для записи")
            }.onSuccess {
                Toast.makeText(context, "Бэкап сохранён в 1 файл", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, "Ошибка бэкапа: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Не удалось прочитать файл")
                ru.mesh.expressive.util.VibeBackupManager.importJson(context, json, viewModel.sessionManager).getOrThrow()
            }.onSuccess { summary ->
                preLessonAlertConfig = ru.mesh.expressive.util.PreLessonAlertManager.load(context)
                Toast.makeText(
                    context,
                    "Восстановлено: заметок ${summary.subjectNotesCount}, уроков ${summary.lessonNotesCount}, меню ${summary.mealsHistoryDays} дн.",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(context, "Ошибка восстановления: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.updateMarksNotifyConfig(context) { it.copy(enabled = true) }
        } else {
            Toast.makeText(context, "Разрешение на уведомления не выдано", Toast.LENGTH_SHORT).show()
        }
    }

    var showTokenDialog by remember { mutableStateOf(false) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var showResetAdvSettingsDialog by remember { mutableStateOf(false) }
    var showClassInfoDialog by remember { mutableStateOf(false) }
    var showAvatarDialog by remember { mutableStateOf(false) }
    var isAvatarLoading by remember { mutableStateOf(false) }
    var pendingWallpaperUri by remember { mutableStateOf<Uri?>(null) }
    var showDockTabsDialog by remember { mutableStateOf(false) }
    var showDrawerVisibilityDialog by remember { mutableStateOf(false) }
    var showAppFontDialog by remember { mutableStateOf(false) }
    var showGpaTargetDialog by remember { mutableStateOf(false) }
    var showCustomClubDialog by remember { mutableStateOf(false) }
    var editingClub by remember { mutableStateOf<ru.mesh.expressive.data.model.CustomClubItem?>(null) }
    var showFlashcardsSheet by remember { mutableStateOf(false) }
    var showSafeBackupSheet by remember { mutableStateOf(false) }
    var showThemeStudioSheet by remember { mutableStateOf(false) }
    var showSubjectCustomizationSheet by remember { mutableStateOf(false) }
    var showAiModelCatalogSheet by remember { mutableStateOf(false) }
    var showMckoEmiasHubSheet by remember { mutableStateOf(false) }
    var academicExportReport by remember { mutableStateOf<String?>(null) }

    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pendingWallpaperUri = uri
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null && bytes.isNotEmpty()) {
                    isAvatarLoading = true
                    viewModel.uploadAvatar(bytes, "avatar.jpg") {
                        isAvatarLoading = false
                    }
                }
            } catch (_: Exception) {
                isAvatarLoading = false
            }
        }
    }

    val settingsTabs = remember {
        listOf(
            "GENERAL" to "Общее",
            "APPEARANCE" to "Вид",
            "STUDY" to "Учёба",
            "CDZ" to "ЦДЗ",
            "NOTIFICATIONS" to "Уведомления",
            "WIDGETS" to "Виджеты"
        )
    }
    var selectedSettingsTab by remember { mutableStateOf(settingsTabs.first()) }
    val pendingSettingsTab by viewModel.pendingSettingsTab.collectAsState()
    val pendingSettingsCardKey by viewModel.pendingSettingsCardKey.collectAsState()
    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    var highlightedSettingKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pendingSettingsTab) {
        val rawTarget = pendingSettingsTab ?: return@LaunchedEffect
        val target = if (rawTarget == "AI") "CDZ" else rawTarget
        settingsTabs.find { it.first == target }?.let {
            selectedSettingsTab = it
        }
        viewModel.clearPendingSettingsTab()
    }

    LaunchedEffect(pendingSettingsCardKey, selectedSettingsTab) {
        val key = pendingSettingsCardKey ?: return@LaunchedEffect
        highlightedSettingKey = key
        val scrollIdx = when (key) {
            "cfg_theme", "cfg_wallpaper" -> 1
            "cfg_dock", "cfg_drawer" -> 2
            "cfg_gpa" -> 3
            "cfg_notify" -> 0
            "cfg_updates" -> 3
            else -> 0
        }
        kotlinx.coroutines.delay(80)
        settingsListState.animateScrollToItem(scrollIdx)
        viewModel.clearPendingSettingsCardKey()
    }

    LaunchedEffect(highlightedSettingKey) {
        if (highlightedSettingKey != null) {
            kotlinx.coroutines.delay(1600)
            highlightedSettingKey = null
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                items = settingsTabs,
                selectedItem = selectedSettingsTab,
                onItemSelected = { selectedSettingsTab = it },
                label = { it.second },
                showCheckmark = true,
                scrollable = true
            )
        }

        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            state = settingsListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 104.dp + navBarBottom)
        ) {
        if (selectedSettingsTab.first == "GENERAL") {
        // 1. Account & Profile Card (M3 Expressive Segmented Hero)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 6.dp, bottomEnd = 6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val display = ProfileNameFormatter.resolve(profile)
                        val openPrivacySheet = LocalOpenPrivacyModeSheet.current
                        val settingsHaptic = LocalHapticFeedback.current
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clickable { showAvatarDialog = true }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .align(Alignment.Center)
                                    .clip(CircleShape)
                                    .privacyCategoryBlur(
                                        category = PrivacyMaskCategory.NAME,
                                        shape = CircleShape,
                                        blurRadius = 10.dp
                                    )
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!profile.avatarUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = profile.avatarUrl,
                                        contentDescription = "Аватар",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    val initials = display.initials.ifBlank {
                                        "${profile.firstName.firstOrNull() ?: 'М'}${profile.lastName.firstOrNull() ?: 'Э'}"
                                    }
                                    Text(
                                        text = initials,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                shadowElevation = 2.dp,
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surfaceContainerHigh),
                                modifier = Modifier
                                    .size(22.dp)
                                    .align(Alignment.BottomEnd)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PhotoCamera,
                                        contentDescription = "Сменить аватар",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            val displayName = remember(profile, customDisplayName, viewModel.isLoggedIn) {
                                if (viewModel.isLoggedIn) {
                                    customDisplayName.ifBlank { display.name }
                                } else {
                                    "Демо-режим"
                                }
                            }
                            var showEditNameDialog by remember { mutableStateOf(false) }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = { if (viewModel.isLoggedIn) showEditNameDialog = true },
                                        onDoubleClick = {
                                            settingsHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            openPrivacySheet()
                                        }
                                    )
                            ) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    color = if (viewModel.isLoggedIn && display.isError && customDisplayName.isBlank()) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .privacyCategoryBlur(
                                            category = PrivacyMaskCategory.NAME,
                                            shape = RoundedCornerShape(8.dp),
                                            blurRadius = 10.dp
                                        )
                                )
                                if (viewModel.isLoggedIn) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Изменить имя",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            if (showEditNameDialog) {
                                var nameDraft by remember(customDisplayName) {
                                    mutableStateOf(customDisplayName.ifBlank { display.name })
                                }
                                AlertDialog(
                                    onDismissRequest = { showEditNameDialog = false },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
                                    title = { Text("Изменить имя") },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = nameDraft,
                                                onValueChange = { nameDraft = it },
                                                label = { Text("Отображаемое имя") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Text(
                                                text = "Оставьте пустым или нажмите «Сбросить», чтобы вернуть имя из МЭШ.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    confirmButton = {
                                        Button(
                                            onClick = {
                                                viewModel.setCustomDisplayName(nameDraft)
                                                showEditNameDialog = false
                                            },
                                            shape = PillShape
                                        ) {
                                            Text("Сохранить")
                                        }
                                    },
                                    dismissButton = {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (customDisplayName.isNotBlank()) {
                                                TextButton(
                                                    onClick = {
                                                        viewModel.setCustomDisplayName("")
                                                        showEditNameDialog = false
                                                    }
                                                ) {
                                                    Text("Сбросить")
                                                }
                                            }
                                            TextButton(onClick = { showEditNameDialog = false }) {
                                                Text("Отмена")
                                            }
                                        }
                                    }
                                )
                            }
                            Text(
                                text = if (viewModel.isLoggedIn) "${profile.className} • ${profile.schoolName}" else "Локальные демо-данные",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = if (viewModel.isLoggedIn) {
                                    Modifier.privacyCategoryBlur(
                                        category = PrivacyMaskCategory.SCHOOL,
                                        shape = RoundedCornerShape(6.dp),
                                        blurRadius = 9.dp
                                    )
                                } else {
                                    Modifier
                                }
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        ru.mesh.expressive.ui.components.ExpressiveIconButton(
                            tooltipText = if (viewModel.isLoggedIn) "Выйти из аккаунта" else "Войти",
                            onClick = {
                                if (viewModel.isLoggedIn) {
                                    viewModel.logout()
                                } else {
                                    onNavigateToAuth()
                                }
                            },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = if (viewModel.isLoggedIn) Icons.AutoMirrored.Rounded.Logout else Icons.AutoMirrored.Rounded.Login,
                                contentDescription = if (viewModel.isLoggedIn) "Выйти" else "Войти",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Нижний сегмент: быстрые действия профиля в стиле M3 Connected Group
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Surface(
                        onClick = { showAvatarDialog = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(
                            topStart = 6.dp,
                            topEnd = 6.dp,
                            bottomStart = 24.dp,
                            bottomEnd = if (viewModel.isLoggedIn) 6.dp else 24.dp
                        ),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Аватар", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }

                    if (viewModel.isLoggedIn) {
                        Surface(
                            onClick = { showClassInfoDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Класс", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }

                        Surface(
                            onClick = { showTokenDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 6.dp, bottomEnd = 24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Токен", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        item {
            val openPrivacySheet = LocalOpenPrivacyModeSheet.current
            ExpressiveSegmentedCard(index = 0, count = 1) {
                SettingsActionRow(
                    icon = if (privacyMode.isEnabled) Icons.Rounded.VisibilityOff else Icons.Rounded.Shield,
                    title = "Режим скрытия личных данных",
                    subtitle = if (privacyMode.isEnabled) {
                        "Активен · скрыто категорий: ${privacyMode.selectedCategoryCount}"
                    } else {
                        "Размытие имени, школы, уроков, ДЗ и оценок для скриншотов"
                    },
                    accentIcon = privacyMode.isEnabled,
                    onClick = openPrivacySheet
                )
            }
        }

        if (viewModel.isLoggedIn && (isParentAccount || childrenList.size > 1) && childrenList.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SettingsSectionHeader("Дети (${childrenList.size})")
                    childrenList.forEachIndexed { idx, child ->
                        val isActive = child.id == profile.id
                        ExpressiveSegmentedCard(index = idx, count = childrenList.size) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (!isActive) viewModel.selectChild(child.id)
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SettingsIconBadge(
                                    icon = Icons.Rounded.Person,
                                    accent = isActive
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = child.fullName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.privacyCategoryBlur(
                                            category = PrivacyMaskCategory.NAME,
                                            shape = RoundedCornerShape(6.dp),
                                            blurRadius = 9.dp
                                        )
                                    )
                                    val sub = listOf(child.className, child.schoolName)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" • ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.SCHOOL,
                                                shape = RoundedCornerShape(6.dp),
                                                blurRadius = 9.dp
                                            )
                                        )
                                    }
                                }
                                if (isActive) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Выбран",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Умные функции и Конструктор виджетов (VibeAdvancedSettingsStore)
        item(key = "v41_smart_features_and_widget_studio") {
            val availableSubjectsForIgnore = remember(subjectSummaries, scheduleTomorrow, weekSchedule) {
                buildList {
                    subjectSummaries.forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
                    scheduleTomorrow.forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
                    weekSchedule.values.flatten().forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
                }.distinct().sorted()
            }
            SmartFeaturesAndWidgetStudioSection(
                settings = advSettings,
                availableSubjects = availableSubjectsForIgnore,
                onOpenWidgetStudio = { showCustomWidgetStudio = true },
                onQuickPinWidget = { requestPinCustomDashboardWidget(context) },
                onUpdateSettings = { transform ->
                    VibeAdvancedSettingsStore.update(context, transform)
                },
                onUpdateScheduleSettings = { transform ->
                    VibeAdvancedSettingsStore.update(context, transform)
                    ScheduleChangeNotificationHelper.reschedulePendingDigests(context)
                },
                onToggleEveningBackpack = { enable ->
                    if (enable) {
                        ensureAdvNotifPermission {
                            val updated = VibeAdvancedSettingsStore.update(context) {
                                it.copy(eveningBackpackEnabled = true)
                            }
                            syncEveningBackpackReminder(updated)
                            val hhmm = String.format(
                                java.util.Locale.US,
                                "%02d:%02d",
                                updated.eveningBackpackHour,
                                updated.eveningBackpackMinute,
                            )
                            Toast.makeText(
                                context,
                                "Сбор рюкзака включён · напоминание в $hhmm",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    } else {
                        val updated = VibeAdvancedSettingsStore.update(context) {
                            it.copy(eveningBackpackEnabled = false)
                        }
                        syncEveningBackpackReminder(updated)
                        Toast.makeText(context, "Вечерний сбор рюкзака отключён", Toast.LENGTH_SHORT).show()
                    }
                },
                onEveningBackpackTimeChanged = { hour, minute ->
                    val updated = VibeAdvancedSettingsStore.update(context) {
                        it.copy(eveningBackpackHour = hour, eveningBackpackMinute = minute)
                    }
                    syncEveningBackpackReminder(updated)
                },
                onToggleHotPointsReminder = { enable ->
                    if (enable) {
                        ensureAdvNotifPermission {
                            val updated = VibeAdvancedSettingsStore.update(context) {
                                it.copy(hotPointsReminderEnabled = true)
                            }
                            syncHotPointsReminder(updated)
                        }
                    } else {
                        val updated = VibeAdvancedSettingsStore.update(context) {
                            it.copy(hotPointsReminderEnabled = false)
                        }
                        syncHotPointsReminder(updated)
                    }
                },
                onHotPointsScheduleChanged = { daysBefore, hour ->
                    val updated = VibeAdvancedSettingsStore.update(context) {
                        it.copy(hotPointsDaysBefore = daysBefore, hotPointsReminderHour = hour)
                    }
                    syncHotPointsReminder(updated)
                },
            )
        }

        } // end GENERAL top

        if (selectedSettingsTab.first == "APPEARANCE") {
        // Студия тем Aurora (v5.1.0)
        item(key = "v51_aurora_theme_studio") {
            Surface(
                onClick = { showThemeStudioSheet = true },
                shape = ExpressiveHeroShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.36f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingsIconBadge(icon = Icons.Rounded.AutoAwesome, accent = true)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Студия тем Aurora",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "12 готовых палитр в 1 касание + экспорт и импорт кода темы",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AuroraThemePresets.presets.take(8).forEach { preset ->
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.accentArgb))
                                        .border(
                                            width = 1.dp,
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "Открыть студию тем",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Живое превью и стиль плашек оценок (v5.5.0)
        item(key = "v55_mark_badge_studio") {
            val badgeStyle by ru.mesh.expressive.data.local.MarkBadgeStyleStore.state.collectAsState()
            val sampleMarks = remember {
                listOf(
                    ru.mesh.expressive.data.model.MarkItem(id = "p1", subject = "Алгебра", value = 5, rawValue = "5", weight = 2.0),
                    ru.mesh.expressive.data.model.MarkItem(id = "p2", subject = "Физика", value = 4, rawValue = "4", weight = 1.0),
                    ru.mesh.expressive.data.model.MarkItem(id = "p3", subject = "История", value = 3, rawValue = "3", weight = 1.0),
                    ru.mesh.expressive.data.model.MarkItem(id = "p4", subject = "Химия", value = 0, rawValue = ".", isPoint = true, pointDate = "2099-12-31")
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Стиль оценок и живое превью")
                ExpressiveSegmentedCard(index = 0, count = 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Мини-превью в реальном времени
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("Алгебра", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text("Живое превью стиля", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(
                                        "4.67",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    sampleMarks.forEach { sm ->
                                        ru.mesh.expressive.ui.components.ExpressiveMarkPlaque(
                                            mark = sm,
                                            size = 42.dp,
                                            fontSize = 16.sp
                                        )
                                    }
                                }
                            }
                        }

                        Text("Форма плашек оценок", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ru.mesh.expressive.data.local.MarkBadgeShapeStyle.entries.forEach { shape ->
                                FilterChip(
                                    selected = badgeStyle.shape == shape,
                                    onClick = { ru.mesh.expressive.data.local.MarkBadgeStyleStore.setShape(context, shape) },
                                    label = { Text(shape.title) },
                                    shape = PillShape
                                )
                            }
                        }

                        Text("Палитра оценок", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ru.mesh.expressive.data.local.MarkColorPaletteStyle.entries.forEach { pal ->
                                FilterChip(
                                    selected = badgeStyle.palette == pal,
                                    onClick = { ru.mesh.expressive.data.local.MarkBadgeStyleStore.setPalette(context, pal) },
                                    label = { Text(pal.title) },
                                    shape = PillShape
                                )
                            }
                        }

                        SettingsToggleRow(
                            icon = Icons.Rounded.BorderAll,
                            title = "Тонкая обводка плашек",
                            subtitle = "Добавляет аккуратный контур вокруг оценок в классической палитре",
                            isChecked = badgeStyle.showSubtleBorder,
                            onCheckedChange = { ru.mesh.expressive.data.local.MarkBadgeStyleStore.setShowSubtleBorder(context, it) }
                        )
                        SettingsToggleRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Голографический блик на пятёрках",
                            subtitle = "Мягкий перелив света по плашкам с оценкой «5»",
                            isChecked = badgeStyle.shimmerOnFives,
                            onCheckedChange = { ru.mesh.expressive.data.local.MarkBadgeStyleStore.setShimmerOnFives(context, it) }
                        )
                        SettingsToggleRow(
                            icon = Icons.Rounded.Flare,
                            title = "Живая пульсация активных точек",
                            subtitle = "Мягкое дыхание янтарных точек, чтобы не забыть закрыть долг",
                            isChecked = badgeStyle.pulseOnPoints,
                            onCheckedChange = { ru.mesh.expressive.data.local.MarkBadgeStyleStore.setPulseOnPoints(context, it) }
                        )

                        val motionStyle by ru.mesh.expressive.data.local.UiMotionStyleStore.state.collectAsState()
                        val spoilerAnimState by ru.mesh.expressive.data.local.MarkSpoilerStore.state.collectAsState()
                        var sandboxHidden by remember { mutableStateOf(true) }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        Text("Характер анимаций всего приложения", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ru.mesh.expressive.data.local.MotionPersonality.entries.forEach { mp ->
                                FilterChip(
                                    selected = motionStyle.personality == mp,
                                    onClick = { ru.mesh.expressive.data.local.UiMotionStyleStore.setPersonality(context, mp) },
                                    label = { Text(mp.title) },
                                    shape = PillShape
                                )
                            }
                        }

                        // Интерактивная песочница 9 анимаций раскрытия оценок
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Песочница анимации: ${spoilerAnimState.animation.title}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        if (sandboxHidden) "Нажми на плашку справа, чтобы проверить" else "Нажми «Сброс», чтобы проиграть ещё раз",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!sandboxHidden) {
                                    TextButton(onClick = { sandboxHidden = true }) {
                                        Text("Сброс")
                                    }
                                }
                                ru.mesh.expressive.ui.components.MarkSpoilerWrapper(
                                    hidden = sandboxHidden,
                                    animation = spoilerAnimState.animation,
                                    markValue = 5,
                                    badgeSize = 44.dp,
                                    onReveal = { sandboxHidden = false }
                                ) {
                                    ru.mesh.expressive.ui.components.ExpressiveMarkPlaque(
                                        mark = sampleMarks.first(),
                                        size = 44.dp,
                                        fontSize = 16.sp
                                    )
                                }
                            }
                        }

                        SettingsToggleRow(
                            icon = Icons.Rounded.TrackChanges,
                            title = "Снайпер оценок (+1×5 → 5)",
                            subtitle = "Мини-бейдж на каждом предмете: сколько пятёрок до следующего балла или риск падения",
                            isChecked = motionStyle.showMarkSniperBadges,
                            onCheckedChange = { ru.mesh.expressive.data.local.UiMotionStyleStore.setShowMarkSniperBadges(context, it) }
                        )
                        SettingsToggleRow(
                            icon = Icons.Rounded.ViewAgenda,
                            title = "Сливать сдвоенные уроки (пары)",
                            subtitle = "Объединяет два одинаковых урока подряд в одну карточку в расписании",
                            isChecked = motionStyle.mergeDoubleLessons,
                            onCheckedChange = { ru.mesh.expressive.data.local.UiMotionStyleStore.setMergeDoubleLessons(context, it) }
                        )

                        // ==================== v5.8.0: Визуальный движок, Гироскоп 3D и Кастомизация ====================
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        val visualCfg by ru.mesh.expressive.data.local.VisualCustomizationStore.state.collectAsState()
                        val previewGyroTilt by ru.mesh.expressive.ui.components.rememberGyroscopeTilt(enabled = visualCfg.gyroTiltEnabled)
                        val settingsView = androidx.compose.ui.platform.LocalView.current
                        val settingsHapticsOn = ru.mesh.expressive.ui.components.LocalHapticFeedbackEnabled.current

                        Text(
                            text = "Гироскоп 3D и Визуальный движок",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        var showDesignStudioHub by remember { mutableStateOf(false) }
                        Surface(
                            onClick = { showDesignStudioHub = true },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Открыть Дизайн-студию Vibe",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = "8 материалов • 5 живых фонов • 3D-трасса • Bento 2D",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                        if (showDesignStudioHub) {
                            ru.mesh.expressive.ui.components.DesignStudioHubSheet(
                                onOpenThemePresets = { showThemeStudioSheet = true },
                                onDismiss = { showDesignStudioHub = false }
                            )
                        }

                        // Живая 3D-карточка предпросмотра (реагирует на наклон телефона прямо здесь!)
                        Surface(
                            shape = RoundedCornerShape(visualCfg.cardCornerRadiusDp.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.82f),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(86.dp)
                                .gyroParallax3D(
                                    tilt = previewGyroTilt,
                                    enabled = visualCfg.gyroTiltEnabled,
                                    intensity = visualCfg.gyroIntensity,
                                    withHoloSheen = visualCfg.gyroHoloSheenEnabled
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "Наклони телефон — 3D-блик",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "Углы ${visualCfg.cardCornerRadiusDp}dp • Интенсивность ${(visualCfg.gyroIntensity * 100).toInt()}%",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                                Text(
                                    text = "5",
                                    style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        SettingsToggleRow(
                            icon = Icons.Rounded.ScreenRotation,
                            title = "3D-параллакс от гироскопа",
                            subtitle = "Живой наклон карточек в Спойлер-рулетке, Vibe Wrapped и предпросмотре",
                            isChecked = visualCfg.gyroTiltEnabled,
                            onCheckedChange = { checked ->
                                ru.mesh.expressive.data.local.VisualCustomizationStore.update(context) { it.copy(gyroTiltEnabled = checked) }
                            }
                        )
                        SettingsToggleRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Голографический блик на «5» от наклона",
                            subtitle = "Радужный световой перелив на пятёрках двигается при наклоне телефона",
                            isChecked = visualCfg.gyroHoloSheenEnabled,
                            onCheckedChange = { checked ->
                                ru.mesh.expressive.data.local.VisualCustomizationStore.update(context) { it.copy(gyroHoloSheenEnabled = checked) }
                            }
                        )
                        if (visualCfg.gyroTiltEnabled) {
                            Column {
                                Text(
                                    text = "Сила 3D-наклона: ${(visualCfg.gyroIntensity * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Slider(
                                    value = visualCfg.gyroIntensity,
                                    onValueChange = { v ->
                                        ru.mesh.expressive.data.local.VisualCustomizationStore.update(context) { it.copy(gyroIntensity = v) }
                                    },
                                    valueRange = 0.2f..1.5f
                                )
                            }
                        }
                        SettingsToggleRow(
                            icon = Icons.Rounded.Vibration,
                            title = "Уникальный вибро-отклик под оценку",
                            subtitle = "Свой тактильный паттерн на 5 (радостный), 4, 3 и 2 (тяжёлый)",
                            isChecked = visualCfg.perGradeHapticsEnabled,
                            onCheckedChange = { checked ->
                                ru.mesh.expressive.data.local.VisualCustomizationStore.update(context) { it.copy(perGradeHapticsEnabled = checked) }
                            }
                        )
                        if (visualCfg.perGradeHapticsEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(5, 4, 3, 2).forEach { g ->
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            ru.mesh.expressive.ui.components.ExpressiveHaptics.gradeImpact(settingsView, g, settingsHapticsOn)
                                        },
                                        label = { Text("Тест «$g»") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        Column {
                            Text(
                                text = "Скругление карточек: ${visualCfg.cardCornerRadiusDp} dp",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = visualCfg.cardCornerRadiusDp.toFloat(),
                                onValueChange = { v ->
                                    ru.mesh.expressive.data.local.VisualCustomizationStore.update(context) { it.copy(cardCornerRadiusDp = v.toInt()) }
                                },
                                valueRange = 10f..28f,
                                steps = 8
                            )
                        }
                        SettingsToggleRow(
                            icon = Icons.Rounded.Bedtime,
                            title = "Авто-AMOLED ночью (21:00–07:00)",
                            subtitle = "Автоматически включает чистый чёрный OLED-фон в вечернее время",
                            isChecked = visualCfg.autoNightAmoledEnabled,
                            onCheckedChange = { checked ->
                                ru.mesh.expressive.data.local.VisualCustomizationStore.update(context) { it.copy(autoNightAmoledEnabled = checked) }
                            }
                        )
                        Text(
                            text = "Кастомный градиент Aurora",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ru.mesh.expressive.data.local.BUILTIN_AURORA_GRADIENTS.forEach { grad ->
                                FilterChip(
                                    selected = visualCfg.customAuroraGradientId == grad.id,
                                    onClick = {
                                        ru.mesh.expressive.data.local.VisualCustomizationStore.update(context) { it.copy(customAuroraGradientId = grad.id) }
                                    },
                                    label = { Text(grad.title) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Section: Внешний вид и интерфейс
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Внешний вид и интерфейс")
                ExpressiveSegmentedCard(index = 0, count = 10) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBadge(icon = Icons.Rounded.DarkMode)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text("Тема оформления", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Светлый, тёмный или системный режим", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val themeOptions = remember {
                        listOf("SYSTEM" to "Системная", "DARK" to "Тёмная", "LIGHT" to "Светлая")
                    }
                    val selectedThemeOption = themeOptions.find { it.first == themeMode } ?: themeOptions.first()
                    ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                        items = themeOptions,
                        selectedItem = selectedThemeOption,
                        onItemSelected = { viewModel.setThemeMode(it.first) },
                        label = { it.second },
                        showCheckmark = true,
                        scrollable = false
                    )
                }
                ExpressiveSegmentedCard(index = 1, count = 10) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Contrast,
                        title = "AMOLED чёрный",
                        subtitle = "Чистый чёрный фон (#000000) для OLED-экранов в тёмной теме",
                        isChecked = isAmoledDark,
                        onCheckedChange = { viewModel.toggleAmoledDark(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 2, count = 10, highlighted = highlightedSettingKey == "cfg_theme") {
                    val accentPresets = remember {
                        PRESET_ACCENTS.map { Triple(it.id, it.name, it.seedColor) }
                    }
                    AccentColorPickerCard(
                        selectedAccentId = accentPresetId,
                        customArgb = customAccentArgb,
                        wallpaperAccentArgb = if (!wallpaperPath.isNullOrBlank()) wallpaperAccentArgb else null,
                        wallpaperPath = wallpaperPath,
                        presets = accentPresets,
                        onSelectAccent = { id, customArgb ->
                            viewModel.setAccentPreset(id, customArgb)
                        }
                    )
                }
                ExpressiveSegmentedCard(index = 3, count = 10, highlighted = highlightedSettingKey == "cfg_wallpaper") {
                    WallpaperSettingsCard(
                        hasWallpaper = !wallpaperPath.isNullOrBlank(),
                        dim = wallpaperDim,
                        blur = wallpaperBlur,
                        translucentCards = isTranslucentCards,
                        cardOpacity = cardOpacity,
                        dockOpacity = dockOpacity,
                        onPickWallpaper = { wallpaperPicker.launch("image/*") },
                        onRemoveWallpaper = {
                            if (themeReveal != null) {
                                themeReveal.reveal(null) { viewModel.setWallpaper(null) }
                            } else {
                                viewModel.setWallpaper(null)
                            }
                        },
                        onDimChange = { viewModel.setWallpaperDim(it) },
                        onBlurChange = { viewModel.setWallpaperBlur(it) },
                        onToggleTranslucent = { viewModel.toggleTranslucentCards(it) },
                        onCardOpacityChange = { viewModel.setCardOpacity(it) },
                        onDockOpacityChange = { viewModel.setDockOpacity(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 4, count = 10) {
                    AppIconPickerCard()
                }
                ExpressiveSegmentedCard(index = 5, count = 10) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.TouchApp,
                        title = "Пружинная физика анимаций",
                        subtitle = "Эффект упругости Material Expressive при нажатиях",
                        isChecked = enableSpringPhysics,
                        onCheckedChange = { viewModel.toggleEnableSpringPhysics(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 6, count = 10) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Vibration,
                        title = "Тактильный отклик (Вибрация)",
                        subtitle = "Мягкий виброотклик при переключении экранов и действий",
                        isChecked = hapticFeedbackEnabled,
                        onCheckedChange = { viewModel.toggleHapticFeedback(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 7, count = 10) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBadge(icon = Icons.Rounded.RoundedCorner, accent = true)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text("Форма карточек", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Скругление углов блоков, карточек и панелей по всему приложению",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    val cornerOptions = remember {
                        listOf(0.6f to "Чёткое", 1.0f to "Expressive", 1.25f to "Мягкое")
                    }
                    val selectedCorner = remember(cardCornerScale) {
                        cornerOptions.minByOrNull { kotlin.math.abs(it.first - cardCornerScale) } ?: cornerOptions[1]
                    }
                    ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                        items = cornerOptions,
                        selectedItem = selectedCorner,
                        onItemSelected = { viewModel.setCardCornerScale(it.first) },
                        label = { it.second },
                        showCheckmark = true,
                        scrollable = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                SnowSettingsCard(
                    viewModel = viewModel,
                    index = 8,
                    count = 10
                )
                ExpressiveSegmentedCard(index = 9, count = 10, highlighted = highlightedSettingKey == "cfg_theme") {
                    val currentFont = remember(appFontId) {
                        ru.mesh.expressive.ui.theme.findFontOption(appFontId)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SettingsActionRow(
                            icon = Icons.Rounded.TextFields,
                            title = "Шрифт приложения",
                            subtitle = "${currentFont.displayName} · ${currentFont.subtitle}",
                            onClick = { showAppFontDialog = true }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Размер шрифта",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${(appFontScale * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            ru.mesh.expressive.ui.components.M3ExpressiveSlider(
                                value = appFontScale.coerceIn(0.85f, 1.25f),
                                onValueChange = { raw ->
                                    val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.85f, 1.25f)
                                    viewModel.setAppFontScale(snapped)
                                },
                                valueRange = 0.85f..1.25f,
                                steps = 7,
                                valueLabel = { "${(it * 100f).roundToInt()}%" }
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val weightLabel = when {
                                appFontWeightDelta <= -50 -> "Тонкий (-100)"
                                appFontWeightDelta < 50 -> "Обычный (0)"
                                appFontWeightDelta < 150 -> "Средний (+100)"
                                else -> "Жирный (+200)"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Жирность шрифта",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = weightLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            ru.mesh.expressive.ui.components.M3ExpressiveSlider(
                                value = appFontWeightDelta.toFloat().coerceIn(-100f, 200f),
                                onValueChange = { raw ->
                                    val snapped = ((raw / 100f).roundToInt() * 100).coerceIn(-100, 200)
                                    viewModel.setAppFontWeightDelta(snapped)
                                },
                                valueRange = -100f..200f,
                                steps = 2,
                                valueLabel = { v ->
                                    when {
                                        v <= -50f -> "Тонкий"
                                        v < 50f -> "Обычный"
                                        v < 150f -> "Средний"
                                        else -> "Жирный"
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // Section: Навигация и стартовый экран
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Навигация и экран запуска")
                ExpressiveSegmentedCard(index = 0, count = 5, highlighted = highlightedSettingKey == "cfg_dock") {
                    DockStylePickerCard(
                        dockStyle = dockStyle,
                        rightAction = dockRightAction,
                        onSelectDockStyle = { viewModel.setDockStyle(it) },
                        onSelectRightAction = { viewModel.setDockRightAction(it) },
                        searchPlacement = searchPlacement,
                        onSelectSearchPlacement = { viewModel.setSearchPlacement(it) },
                        eventsFeedPlacement = eventsFeedPlacement,
                        onSelectEventsFeedPlacement = { viewModel.setEventsFeedPlacement(it) },
                        menuStyle = menuStyle,
                        onSelectMenuStyle = { viewModel.setMenuStyle(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 1, count = 5) {
                    SettingsActionRow(
                        icon = Icons.Rounded.ViewWeek,
                        title = "Вкладки нижней панели",
                        subtitle = "Выбрано ${dockTabs.size} из 5 разделов, настройка порядка",
                        onClick = { showDockTabsDialog = true }
                    )
                }
                val isTopMenu = menuStyle != "OLD"
                ExpressiveSegmentedCard(index = 2, count = 5, highlighted = highlightedSettingKey == "cfg_drawer") {
                    SettingsActionRow(
                        icon = Icons.AutoMirrored.Rounded.MenuOpen,
                        title = if (isTopMenu) "Разделы верхнего меню" else "Разделы бокового меню",
                        subtitle = if (isTopMenu) {
                            "Видимость и стиль верхнего меню (плитки сверху)"
                        } else {
                            "Видимость и стиль бокового меню"
                        },
                        onClick = { showDrawerVisibilityDialog = true }
                    )
                }
                ExpressiveSegmentedCard(index = 3, count = 5) {
                    SettingsActionRow(
                        icon = Icons.Rounded.DashboardCustomize,
                        title = "Редактор главной",
                        subtitle = "Порядок блоков, удаление и лента последних оценок",
                        onClick = { viewModel.enterDashboardEditMode() }
                    )
                }
                ExpressiveSegmentedCard(index = 4, count = 5) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBadge(icon = Icons.Rounded.Home)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text("Стартовый экран", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Какой раздел открывать первым при входе в приложение", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val startTabOptions = remember {
                        listOf(
                            "DASHBOARD" to "Главная",
                            "SCHEDULE" to "Расписание",
                            "HOMEWORK" to "Задания",
                            "MARKS" to "Оценки"
                        )
                    }
                    val selectedStartTabOption = startTabOptions.find { it.first == startTab } ?: startTabOptions.first()
                    ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                        items = startTabOptions,
                        selectedItem = selectedStartTabOption,
                        onItemSelected = { viewModel.setStartTab(it.first) },
                        label = { it.second },
                        showCheckmark = true,
                        scrollable = true
                    )
                }
            }
        }

        item(key = "v44_full_customization_section") {
            FullVibeCustomizationSection(
                settings = advSettings,
                onUpdate = { transform ->
                    VibeAdvancedSettingsStore.update(context, transform)
                }
            )
        }

        } // end APPEARANCE

        if (selectedSettingsTab.first == "STUDY") {
        // Section: Сервисы и персонализация (v5.1.0)
        item(key = "v51_study_services_hub") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Сервисы и персонализация")
                ExpressiveSegmentedCard(index = 0, count = 3) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Tune,
                        title = "Предметы: названия, эмодзи и скрытие",
                        subtitle = "Иконки, короткие названия, эмодзи и скрытие лишних предметов",
                        accentIcon = true,
                        onClick = { showSubjectCustomizationSheet = true }
                    )
                }
                ExpressiveSegmentedCard(index = 1, count = 3) {
                    SettingsActionRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Библиотека ИИ-моделей (OpenRouter)",
                        subtitle = "Каталог бесплатных и топовых ИИ-моделей с копированием ID",
                        onClick = { showAiModelCatalogSheet = true }
                    )
                }
                ExpressiveSegmentedCard(index = 2, count = 3) {
                    SettingsActionRow(
                        icon = Icons.Rounded.MedicalServices,
                        title = "Диагностики МЦКО и справки ЕМИАС",
                        subtitle = "Независимые диагностики, ГИА и медицинские справки из МЭШ",
                        onClick = { showMckoEmiasHubSheet = true }
                    )
                }
            }
        }

        // Section: Расписание и Домашние задания
        item {
            var showHomeworkTabsDialog by remember { mutableStateOf(false) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Расписание и Задания")
                ExpressiveSegmentedCard(index = 0, count = 5, highlighted = highlightedSettingKey == "cfg_dock") {
                    SettingsToggleRow(
                        icon = Icons.Rounded.ViewAgenda,
                        title = "Компактный вид расписания",
                        subtitle = "Уменьшенные карточки уроков для плотного отображения",
                        isChecked = isCompactSchedule,
                        onCheckedChange = { viewModel.toggleCompactSchedule(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 1, count = 5) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.EventBusy,
                        title = "Скрывать пустые дни",
                        subtitle = "Не показывать в полоске дни без запланированных уроков",
                        isChecked = hideEmptyScheduleDays,
                        onCheckedChange = { viewModel.toggleHideEmptyScheduleDays(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 2, count = 5, highlighted = highlightedSettingKey == "cfg_drawer") {
                    SettingsToggleRow(
                        icon = Icons.Rounded.FilterListOff,
                        title = "Скрывать кружки и внеурочку",
                        subtitle = "Скрыть доп. образование (AE) и внеурочную деятельность (EC)",
                        isChecked = hideExtraActivities,
                        onCheckedChange = { viewModel.toggleHideExtraActivities(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 3, count = 5) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.CheckCircleOutline,
                        title = "Скрывать сделанную домашку",
                        subtitle = "Не показывать уже выполненные домашние задания в списке",
                        isChecked = hideCompletedHomework,
                        onCheckedChange = { viewModel.toggleHideCompletedHomework(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 4, count = 5) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Reorder,
                        title = "Вкладки домашних заданий",
                        subtitle = "Главная: $homeworkDefaultTab · порядок вкладок",
                        onClick = { showHomeworkTabsDialog = true }
                    )
                }
            }
            if (showHomeworkTabsDialog) {
                AlertDialog(
                    onDismissRequest = { showHomeworkTabsDialog = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
                    title = { Text("Вкладки домашних заданий") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "Главная вкладка при открытии ДЗ",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                                items = homeworkTabsOrder,
                                selectedItem = homeworkDefaultTab,
                                onItemSelected = { viewModel.setHomeworkDefaultTab(it) },
                                label = { it },
                                showCheckmark = true,
                                scrollable = true
                            )
                            HorizontalDivider()
                            Text(
                                text = "Порядок вкладок",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                homeworkTabsOrder.forEachIndexed { index, tabName ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${index + 1}. $tabName",
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { viewModel.moveHomeworkTab(index, -1) },
                                                enabled = index > 0,
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ArrowUpward,
                                                    contentDescription = "Выше",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = { viewModel.moveHomeworkTab(index, 1) },
                                                enabled = index < homeworkTabsOrder.lastIndex,
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ArrowDownward,
                                                    contentDescription = "Ниже",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = { showHomeworkTabsDialog = false },
                            shape = PillShape
                        ) {
                            Text("Готово")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.resetHomeworkTabsOrder() }) {
                            Text("Сбросить порядок")
                        }
                    }
                )
            }
        }

        // 3.5. Section: Мои кружки и секции
        item {
            CustomClubsSettingsSection(
                clubs = customClubs,
                onAddClub = {
                    editingClub = null
                    showCustomClubDialog = true
                },
                onEditClub = { club ->
                    editingClub = club
                    showCustomClubDialog = true
                },
                onToggleClub = { id, enabled -> viewModel.toggleCustomClubEnabled(id, enabled) },
                onDeleteClub = { id -> viewModel.deleteCustomClub(id) }
            )
        }

        // 4. Section: Оценки и Успеваемость
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Оценки и Цели успеваемости")
                ExpressiveSegmentedCard(index = 0, count = 4, highlighted = highlightedSettingKey == "cfg_gpa") {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Calculate,
                        title = "Средневзвешенный балл",
                        subtitle = "Учитывать коэффициенты веса контрольных и экзаменов",
                        isChecked = showWeightedGpa,
                        accentIcon = true,
                        onCheckedChange = { viewModel.toggleShowWeightedGpa(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 1, count = 4) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBadge(icon = Icons.Rounded.CalendarMonth)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text("Оценочные периоды", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Автоопределение по данным дневника или ручной выбор", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val periodOptions = remember {
                        listOf(
                            "AUTO" to "Авто",
                            "SEMESTERS" to "Полугодия",
                            "QUARTERS" to "Четверти",
                            "TRIMESTERS" to "Триместры",
                            "MODULES" to "Модули"
                        )
                    }
                    val selectedPair = periodOptions.find { it.first == studyPeriodMode } ?: periodOptions.first()
                    ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                        items = periodOptions,
                        selectedItem = selectedPair,
                        onItemSelected = { viewModel.setStudyPeriodMode(it.first) },
                        label = { it.second },
                        scrollable = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                ExpressiveSegmentedCard(index = 2, count = 4) {
                    GpaTargetScoreContent(
                        gpaTargetScore = gpaTargetScore,
                        onValueChange = { viewModel.setGpaTargetScore(it) },
                        onScoreClick = { showGpaTargetDialog = true }
                    )
                }
                ExpressiveSegmentedCard(index = 3, count = 4) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Spa,
                        title = "Спокойный режим (Антистресс)",
                        subtitle = "Смягчает тревожные красные и оранжевые акценты у оценок, GPA и точек",
                        isChecked = isAntiStressMode,
                        onCheckedChange = { viewModel.toggleAntiStressMode(it) }
                    )
                }
            }
        }

        // 5. Section: Звезды и Автоматизация
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Звезды и Автоматизация")
                ExpressiveSegmentedCard(index = 0, count = 2, highlighted = highlightedSettingKey == "cfg_updates") {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Star,
                        title = "Режим бесконечных звёзд",
                        subtitle = "Разблокирует все визуальные награды и оформление профиля",
                        isChecked = gamification.infiniteStarsOverride,
                        onCheckedChange = { viewModel.toggleInfiniteStars(it) }
                    )
                }
                ExpressiveSegmentedCard(index = 1, count = 2) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.CheckCircleOutline,
                        title = "Скрывать сданные задания",
                        subtitle = "Оставлять в списке только активные задания за звезды",
                        isChecked = hideCompletedQuests,
                        onCheckedChange = { viewModel.toggleHideCompletedQuests(it) }
                    )
                }
            }
        }

        } // end STUDY

        if (selectedSettingsTab.first == "STUDY") {
            item(key = "v54_power_tools_card") {
                val spoilerState by ru.mesh.expressive.data.local.MarkSpoilerStore.state.collectAsState()
                val smV54 = remember { ru.mesh.expressive.data.local.SessionManager(context) }
                var bellOffsetSec by remember { mutableStateOf(smV54.bellOffsetSeconds) }
                var staggeredEnabled by remember { mutableStateOf(smV54.cdzStaggeredInsertEnabled) }
                var staggeredDelaySec by remember { mutableStateOf(smV54.cdzStaggeredDelaySec) }
                var lazyHidden by remember { mutableStateOf(smV54.lazyHiddenBlocksEnabled) }
                var showPanicWebView by remember { mutableStateOf(false) }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SettingsSectionHeader("Vibe-фишки (v5.4)")
                    ExpressiveSegmentedCard(index = 0, count = 5) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingsToggleRow(
                                icon = Icons.Rounded.VisibilityOff,
                                title = "Спойлер-режим оценок",
                                subtitle = "Оценки скрыты до нажатия (5 анимаций раскрытия)",
                                isChecked = spoilerState.enabled,
                                onCheckedChange = {
                                    ru.mesh.expressive.data.local.MarkSpoilerStore.setEnabled(context, it)
                                }
                            )
                            AnimatedVisibility(visible = spoilerState.enabled) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        ru.mesh.expressive.data.local.MarkSpoilerScope.entries.forEach { sc ->
                                            FilterChip(
                                                selected = spoilerState.scope == sc,
                                                onClick = { ru.mesh.expressive.data.local.MarkSpoilerStore.setScope(context, sc) },
                                                label = { Text(sc.title) },
                                                shape = PillShape
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        ru.mesh.expressive.data.local.MarkSpoilerAnimation.entries.forEach { anim ->
                                            FilterChip(
                                                selected = spoilerState.animation == anim,
                                                onClick = { ru.mesh.expressive.data.local.MarkSpoilerStore.setAnimation(context, anim) },
                                                label = { Text(anim.title) },
                                                shape = PillShape
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { ru.mesh.expressive.data.local.MarkSpoilerStore.hideAllAgain(context) },
                                        shape = PillShape,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Скрыть все оценки заново")
                                    }
                                }
                            }
                        }
                    }
                    ExpressiveSegmentedCard(index = 1, count = 5) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Калибровка школьного звонка (Now Bar)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Сдвиг: ${if (bellOffsetSec > 0) "+" else ""}${bellOffsetSec} сек относительно расписания МЭШ",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = bellOffsetSec.toFloat(),
                                onValueChange = { v ->
                                    val snapped = (v / 5f).roundToInt() * 5
                                    bellOffsetSec = snapped.coerceIn(-300, 300)
                                    smV54.bellOffsetSeconds = bellOffsetSec
                                },
                                valueRange = -180f..180f
                            )
                        }
                    }
                    ExpressiveSegmentedCard(index = 2, count = 5) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingsToggleRow(
                                icon = Icons.Rounded.Timer,
                                title = "Поэтапная вставка ответов ЦДЗ",
                                subtitle = "Подставляет ответы по одному вопросу с паузой (натуральнее)",
                                isChecked = staggeredEnabled,
                                onCheckedChange = {
                                    staggeredEnabled = it
                                    smV54.cdzStaggeredInsertEnabled = it
                                }
                            )
                            if (staggeredEnabled) {
                                Text("Пауза между заданиями: ~$staggeredDelaySec сек", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Slider(
                                    value = staggeredDelaySec.toFloat(),
                                    onValueChange = { v ->
                                        staggeredDelaySec = v.roundToInt().coerceIn(1, 20)
                                        smV54.cdzStaggeredDelaySec = staggeredDelaySec
                                    },
                                    valueRange = 1f..20f
                                )
                            }
                        }
                    }
                    ExpressiveSegmentedCard(index = 3, count = 5) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.Bolt,
                            title = "Ленивая загрузка скрытых разделов",
                            subtitle = "Не запрашивает API скрытых блоков (пуши и оценки работают всегда)",
                            isChecked = lazyHidden,
                            onCheckedChange = {
                                lazyHidden = it
                                smV54.lazyHiddenBlocksEnabled = it
                            }
                        )
                    }
                    ExpressiveSegmentedCard(index = 4, count = 5) {
                        SettingsActionRow(
                            icon = Icons.Rounded.OpenInBrowser,
                            title = "Резервный веб-МЭШ (Panic Mode)",
                            subtitle = "Открыть school.mos.ru в приложении, если API временно сломан",
                            onClick = { showPanicWebView = true }
                        )
                    }
                }

                if (showPanicWebView) {
                    ru.mesh.expressive.ui.components.PanicModeWebViewDialog(
                        onDismiss = { showPanicWebView = false }
                    )
                }
            }
        }

        if (selectedSettingsTab.first == "NOTIFICATIONS") {
        // 5.5. Section: Уведомления об оценках
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Уведомления об оценках")
                ExpressiveSegmentedCard(index = 0, count = 2, highlighted = highlightedSettingKey == "cfg_notify") {
                    SettingsToggleRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "Уведомления об оценках",
                        subtitle = "Фоновый мониторинг выставления, исправлений и точек",
                        isChecked = notifyConfig.enabled,
                        accentIcon = true,
                        onCheckedChange = { enable ->
                            if (enable && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                                !ru.mesh.expressive.util.MarksNotificationManager.hasNotificationPermission(context)
                            ) {
                                notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.updateMarksNotifyConfig(context) { it.copy(enabled = enable) }
                            }
                        }
                    )
                }
                ExpressiveSegmentedCard(index = 1, count = 2) {
                    val listenerEnabled = remember {
                        ru.mesh.expressive.service.MeshPushInterceptorService.isListenerEnabled(context)
                    }
                    val lastIntercept = remember {
                        ru.mesh.expressive.service.MeshPushInterceptorService.getLastInterceptSummary(context)
                    }
                    SettingsActionRow(
                        icon = Icons.Rounded.Sync,
                        title = "Подхватывать пуши официального МЭШ",
                        subtitle = if (listenerEnabled) {
                            "Активен ✓" + (lastIntercept?.let { " • $it" } ?: " — мгновенно синхронизирует оценки при пуше МЭШ")
                        } else {
                            "Нажми, чтобы выдать доступ к уведомлениям (мгновенная синхронизация при пуше МЭШ)"
                        },
                        accentIcon = listenerEnabled,
                        onClick = {
                            ru.mesh.expressive.service.MeshPushInterceptorService.openListenerSettings(context)
                        }
                    )
                }
            }
        }

        if (notifyConfig.enabled) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SettingsSectionHeader("События")
                    ExpressiveSegmentedCard(index = 0, count = 8) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.AddTask,
                            title = "Новые оценки",
                            subtitle = "При выставлении новой оценки в журнал",
                            isChecked = notifyConfig.notifyNew,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(notifyNew = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 1, count = 8) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.EditNote,
                            title = "Исправления и изменения",
                            subtitle = "Когда оценка изменена или закрыта точка (2. → 5*)",
                            isChecked = notifyConfig.notifyChanged,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(notifyChanged = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 2, count = 8) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.FiberManualRecord,
                            title = "Выставление точки",
                            subtitle = "Уведомлять о новой точке и дате её сдачи",
                            isChecked = notifyConfig.notifyPoint,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(notifyPoint = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 3, count = 8) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.Alarm,
                            title = "Истекающие точки",
                            subtitle = "Напоминание за 2 дня до дедлайна сдачи",
                            isChecked = notifyConfig.notifyPointExpiring,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(notifyPointExpiring = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 4, count = 8) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.Verified,
                            title = "Итоговые оценки",
                            subtitle = "При выставлении оценки за четверть или год",
                            isChecked = notifyConfig.notifyFinal,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(notifyFinal = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 5, count = 8) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.Cake,
                            title = "Дни рождения одноклассников",
                            subtitle = "Уведомлять в день рождения учеников класса",
                            isChecked = notifyConfig.notifyBirthdays,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(notifyBirthdays = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 6, count = 8) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.CalendarMonth,
                            title = "Изменения в расписании",
                            subtitle = "Отмена, замена урока или перенос кабинета на сегодня и завтра",
                            isChecked = notifyConfig.notifyScheduleChanges,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(notifyScheduleChanges = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 7, count = 8) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.DynamicFeed,
                            title = "Все события МЭШ (полный мониторинг)",
                            subtitle = "ДЗ, посещаемость, Москвёнок, сообщения учителей и любые другие события ленты МЭШ",
                            isChecked = notifyConfig.notifyAllMeshEvents,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(notifyAllMeshEvents = v) } }
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SettingsSectionHeader("Фильтр по баллам")
                    ExpressiveSegmentedCard(index = 0, count = 1, highlighted = highlightedSettingKey == "cfg_notify") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(5, 4, 3, 2).forEach { markVal ->
                                val selected = markVal in notifyConfig.notifyValues
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        viewModel.updateMarksNotifyConfig(context) { cfg ->
                                            val updated = if (selected) cfg.notifyValues - markVal else cfg.notifyValues + markVal
                                            cfg.copy(notifyValues = updated)
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = "$markVal",
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    },
                                    shape = PillShape,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            item {
                val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
                var bgReliability by remember {
                    mutableStateOf(
                        ru.mesh.expressive.util.MarksNotificationManager.checkBackgroundReliability(context)
                    )
                }
                DisposableEffect(lifecycleOwner) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            bgReliability = ru.mesh.expressive.util.MarksNotificationManager.checkBackgroundReliability(context)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                val isFullyUnrestricted = bgReliability.ignoringBatteryOptimizations && bgReliability.canScheduleExactAlarms

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SettingsSectionHeader("Формат и расписание")
                    ExpressiveSegmentedCard(index = 0, count = 6) {
                        SettingsToggleRow(
                            icon = Icons.AutoMirrored.Rounded.Subject,
                            title = "Детали работы и вес",
                            subtitle = "Показывать форму контроля, тему и вес оценки",
                            isChecked = notifyConfig.showDetails,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(showDetails = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 1, count = 6) {
                        SettingsToggleRow(
                            icon = Icons.AutoMirrored.Rounded.TrendingUp,
                            title = "Сдвиг среднего балла",
                            subtitle = "Показывать изменение балла предмета (4.33 → 4.50)",
                            isChecked = notifyConfig.showGpaDelta,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(showGpaDelta = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 2, count = 6) {
                        SettingsToggleRow(
                            icon = Icons.Rounded.NightsStay,
                            title = "Тихие часы (22:00 – 08:00)",
                            subtitle = "Не присылать уведомления ночью",
                            isChecked = notifyConfig.quietHours,
                            onCheckedChange = { v -> viewModel.updateMarksNotifyConfig(context) { it.copy(quietHours = v) } }
                        )
                    }
                    ExpressiveSegmentedCard(index = 3, count = 6) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Быстрые пуши и частота проверки",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            val intervals = remember {
                                listOf(2 to "2 мин", 5 to "5 мин", 10 to "10 мин", 15 to "15 мин", 30 to "30 мин")
                            }
                            val selectedInterval = intervals.find { it.first == notifyConfig.intervalMin }
                                ?: intervals.minByOrNull { kotlin.math.abs(it.first - notifyConfig.intervalMin) }
                                ?: intervals.first()
                            ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                                items = intervals,
                                selectedItem = selectedInterval,
                                onItemSelected = { opt ->
                                    viewModel.updateMarksNotifyConfig(context) { it.copy(intervalMin = opt.first) }
                                },
                                label = { it.second },
                                showCheckmark = false,
                                scrollable = true
                            )
                            Text(
                                text = "Днём (07:30–21:30) проверка работает как быстрые пуши (2–5 мин). Ночью (21:30–07:30) автоматически замедляется до 30 мин для экономии батареи.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    ExpressiveSegmentedCard(index = 4, count = 6) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFullyUnrestricted) Icons.Rounded.VerifiedUser else Icons.Rounded.BatteryAlert,
                                    contentDescription = null,
                                    tint = if (isFullyUnrestricted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isFullyUnrestricted) {
                                            "Фоновая работа без ограничений"
                                        } else {
                                            "Надёжность фоновых пушей"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val batteryText = if (bgReliability.ignoringBatteryOptimizations) {
                                        "Батарея: без ограничений"
                                    } else {
                                        "Батарея: ограничена"
                                    }
                                    val exactText = if (bgReliability.canScheduleExactAlarms) {
                                        "Точные будильники: вкл"
                                    } else {
                                        "Точные будильники: выкл"
                                    }
                                    Text(
                                        text = "$batteryText • $exactText • Watchdog 15 мин",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (!isFullyUnrestricted) {
                                Text(
                                    text = "Чтобы Samsung One UI и Android Doze не усыпляли мониторинг после свайпа приложения, разрешите работу в фоне без ограничений.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!bgReliability.ignoringBatteryOptimizations) {
                                Button(
                                    onClick = {
                                        ru.mesh.expressive.util.MarksNotificationManager.openBatteryOptimizationSettings(context)
                                    },
                                    shape = PillShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Разрешить работу в фоне без ограничений")
                                }
                            }
                            if (!bgReliability.canScheduleExactAlarms && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                                OutlinedButton(
                                    onClick = {
                                        ru.mesh.expressive.util.MarksNotificationManager.openExactAlarmSettings(context)
                                    },
                                    shape = PillShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.AlarmOn, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Разрешить точные будильники")
                                }
                            }
                            val isCheckingNow by viewModel.isCheckingNotificationsNow.collectAsState()
                            val manualCheckStatus by viewModel.notifManualCheckStatus.collectAsState()
                            val lastPollDiag = remember(manualCheckStatus, isCheckingNow) {
                                val sm = ru.mesh.expressive.data.local.SessionManager(context)
                                val ts = sm.marksNotifyLastPollMs
                                val timeStr = if (ts > 0L) {
                                    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(ts))
                                } else null
                                val summary = manualCheckStatus ?: sm.marksNotifyLastPollSummary
                                when {
                                    !summary.isNullOrBlank() && timeStr != null -> "Последняя проверка ($timeStr): $summary"
                                    !summary.isNullOrBlank() -> summary
                                    else -> "Фоновая проверка ещё не запускалась"
                                }
                            }
                            Text(
                                text = lastPollDiag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilledTonalButton(
                                onClick = { viewModel.checkNotificationsAndMarksNow(context) },
                                enabled = !isCheckingNow,
                                shape = PillShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (isCheckingNow) "Проверяем МЭШ..." else "Проверить оценки и пуши сейчас")
                            }
                        }
                    }
                    ExpressiveSegmentedCard(index = 5, count = 6) {
                        FilledTonalButton(
                            onClick = {
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                                    !ru.mesh.expressive.util.MarksNotificationManager.hasNotificationPermission(context)
                                ) {
                                    notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.sendTestMarksNotification(context)
                                    Toast.makeText(context, "Тестовое уведомление отправлено", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = PillShape,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Отправить тестовое уведомление")
                        }
                    }
                }
            }
        }

        item(key = "notif_tab_schedule_replacements_card") {
            val availableSubjectsForIgnore = remember(subjectSummaries, scheduleTomorrow, weekSchedule) {
                buildList {
                    subjectSummaries.forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
                    scheduleTomorrow.forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
                    weekSchedule.values.flatten().forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
                }.distinct().sorted()
            }
            var expandScheduleReplNotifTab by remember { mutableStateOf(false) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Замены уроков и расписание")
                ExpressiveSegmentedCard(index = 0, count = 1) {
                    CollapsibleSmartGroupHeader(
                        icon = Icons.Rounded.EventRepeat,
                        title = "Фильтры замен, исключения и сводка",
                        summary = buildScheduleReplacementSummary(advSettings),
                        expanded = expandScheduleReplNotifTab,
                        onToggle = { expandScheduleReplNotifTab = !expandScheduleReplNotifTab },
                    )
                    AnimatedVisibility(
                        visible = expandScheduleReplNotifTab,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        ScheduleReplacementsSettingsContent(
                            settings = advSettings,
                            availableSubjects = availableSubjectsForIgnore,
                            onUpdateScheduleSettings = { transform ->
                                VibeAdvancedSettingsStore.update(context, transform)
                                ScheduleChangeNotificationHelper.reschedulePendingDigests(context)
                            },
                        )
                    }
                }
            }
        }

        item {
            val canPromoted = remember(notifyConfig.enabled, liveLessonStatusEnabled, promotionDiag) {
                ru.mesh.expressive.util.FocusTimerManager.canPostPromotedLiveUpdates(context)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Статус-бар (Live) и питание")
                ExpressiveSegmentedCard(index = 0, count = 2) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Timer,
                        title = "Отсчёт урока и перемены (Live)",
                        subtitle = "Показывать активный урок или перемену в статус-баре и на экране блокировки",
                        isChecked = liveLessonStatusEnabled,
                        accentIcon = true,
                        onCheckedChange = { enable ->
                            if (enable &&
                                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                                !ru.mesh.expressive.util.MarksNotificationManager.hasNotificationPermission(context)
                            ) {
                                notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.toggleLiveLessonStatus(context, enable)
                            }
                        }
                    )
                    Text(
                        text = if (canPromoted) {
                            "Live-уведомления в статус-баре: разрешены системой"
                        } else {
                            "Live-уведомления: требуется системное разрешение для статус-бара"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (canPromoted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Совет: если таймер скрывается в «Другие уведомления», отключите фильтрацию фоновых уведомлений и разрешите Live-уведомления в системных настройках.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (promotionDiag.isNotBlank()) {
                        Text(
                            text = "Диагностика: $promotionDiag",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                ru.mesh.expressive.util.FocusTimerManager.openNotificationOrPromotionSettings(context)
                            },
                            shape = PillShape,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text("Настройки Live", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = {
                                ru.mesh.expressive.util.FocusTimerManager.start(
                                    context = context,
                                    subject = "Урок / Фокус",
                                    description = "Проверка чипа в статус-баре",
                                    minutes = 5
                                )
                                Toast.makeText(
                                    context,
                                    "Запущен тестовый Live-таймер на 5 мин",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = PillShape,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text("Тест чипа", maxLines = 1)
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            ru.mesh.expressive.service.LessonLiveService.sync(context)
                            Toast.makeText(
                                context,
                                "Статус урока синхронизирован",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        shape = PillShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Обновить статус урока сейчас", maxLines = 1)
                    }
                }
                ExpressiveSegmentedCard(index = 1, count = 2) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBadge(icon = Icons.Rounded.Restaurant, accent = true)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text("Алерты Москвёнка", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Предупреждение при низком балансе карты или превышении дневного лимита трат",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        text = "Порог низкого баланса",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val lowBalanceOpts = remember {
                        listOf(0 to "Выкл", 50 to "50 ₽", 100 to "100 ₽", 200 to "200 ₽")
                    }
                    val selLow = lowBalanceOpts.find { it.first == mealsLowBalanceThresholdRub } ?: lowBalanceOpts[2]
                    ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                        items = lowBalanceOpts,
                        selectedItem = selLow,
                        onItemSelected = { viewModel.setMealsLowBalanceThreshold(it.first) },
                        label = { it.second },
                        showCheckmark = false,
                        scrollable = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Дневной лимит расходов в буфете",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val dailyLimitOpts = remember {
                        listOf(0 to "Выкл", 150 to "150 ₽", 250 to "250 ₽", 400 to "400 ₽")
                    }
                    val selLimit = dailyLimitOpts.find { it.first == mealsDailyLimitRub } ?: dailyLimitOpts[0]
                    ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                        items = dailyLimitOpts,
                        selectedItem = selLimit,
                        onItemSelected = { viewModel.setMealsDailyLimit(it.first) },
                        label = { it.second },
                        showCheckmark = false,
                        scrollable = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Уведомление за 5 минут до урока (гибкие переключатели)
        item {
            val applyPreLessonConfig: (ru.mesh.expressive.util.PreLessonAlertConfig) -> Unit = { updated ->
                preLessonAlertConfig = updated
                ru.mesh.expressive.util.PreLessonAlertManager.save(context, updated)
                if (updated.enabled) {
                    val todayIso = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                        .format(java.util.Date())
                    val todayLessons = weekSchedule[todayIso].orEmpty()
                    ru.mesh.expressive.util.PreLessonAlertManager.scheduleForToday(
                        context = context,
                        lessons = todayLessons,
                        subjectSummaries = subjectSummaries
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Перед уроком")
                ExpressiveSegmentedCard(index = 0, count = 1) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Alarm,
                        title = "Уведомление за 5 минут до урока",
                        subtitle = "По умолчанию только звонок: «Через 5 мин: Предмет»",
                        isChecked = preLessonAlertConfig.enabled,
                        onCheckedChange = { enabled ->
                            applyPreLessonConfig(preLessonAlertConfig.copy(enabled = enabled))
                            Toast.makeText(
                                context,
                                if (enabled) "Уведомления за 5 минут до урока включены" else "Уведомления перед уроком отключены",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Text(
                        text = "Дополнительно в уведомлении",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Кабинет",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        )
                        Switch(
                            checked = preLessonAlertConfig.includeRoom,
                            onCheckedChange = { checked ->
                                applyPreLessonConfig(preLessonAlertConfig.copy(includeRoom = checked))
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ДЗ",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        )
                        Switch(
                            checked = preLessonAlertConfig.includeHomework,
                            onCheckedChange = { checked ->
                                applyPreLessonConfig(preLessonAlertConfig.copy(includeHomework = checked))
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Последние 3 оценки",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        )
                        Switch(
                            checked = preLessonAlertConfig.includeLastMarks,
                            onCheckedChange = { checked ->
                                applyPreLessonConfig(preLessonAlertConfig.copy(includeLastMarks = checked))
                            }
                        )
                    }
                }
            }
        }

        } // end NOTIFICATIONS

        if (selectedSettingsTab.first == "WIDGETS") {
            item(key = "custom_widget_studio_top_card") {
                CustomWidgetStudioHeroCard(
                    settings = advSettings,
                    onOpenStudio = { showCustomWidgetStudio = true },
                    onQuickPin = { requestPinCustomDashboardWidget(context) },
                )
            }
            widgetsSettingsItems(
                context = context,
                sessionManager = viewModel.sessionManager
            )
        } // end WIDGETS

        if (selectedSettingsTab.first == "CDZ") {
            cdzCollageAndExternalAiSettingsItems(
                settings = advSettings,
                onUpdateSettings = { transform ->
                    VibeAdvancedSettingsStore.update(context, transform)
                },
            )
        } // end CDZ

        if (selectedSettingsTab.first == "GENERAL") {
        // 6. Section: Синхронизация
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Синхронизация")
                ExpressiveSegmentedCard(index = 0, count = 1, highlighted = highlightedSettingKey == "cfg_updates") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SettingsIconBadge(icon = Icons.Rounded.Sync)
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text("Период авто-обновления", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Оценки: 2 мин • Остальное: $autoRefreshMinutes мин", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = "$autoRefreshMinutes мин",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = { viewModel.refreshData() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = PillShape,
                        enabled = !isRefreshing
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isRefreshing) "Обновление..." else "Обновить данные сейчас")
                    }

                    val isCheckingGitHubUpdate by viewModel.isCheckingUpdate.collectAsState()
                    OutlinedButton(
                        onClick = {
                            viewModel.checkForUpdatesManual { found, message ->
                                if (!found) {
                                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = PillShape,
                        enabled = !isCheckingGitHubUpdate
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isCheckingGitHubUpdate) "Проверка GitHub..." else "Обновить с GitHub")
                    }
                }
            }
        }

        // 7. Section: Инструменты
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Инструменты")
                ExpressiveSegmentedCard(index = 0, count = 4) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Style,
                        title = "Шпаргалки и флеш-карточки",
                        subtitle = "Офлайн-колоды для повторения и промпты карточек для внешнего ИИ",
                        accentIcon = true,
                        onClick = { showFlashcardsSheet = true }
                    )
                }
                ExpressiveSegmentedCard(index = 1, count = 4) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Summarize,
                        title = "Экспорт сводки успеваемости",
                        subtitle = "Отчёт по предметам, среднему баллу, прогнозам и активным точкам",
                        onClick = {
                            academicExportReport = buildAcademicSummaryReport(
                                isLoggedIn = viewModel.isLoggedIn,
                                profile = profile,
                                subjectSummaries = subjectSummaries,
                                roundingLimits = roundingLimits,
                                activeGpa = activeGpa,
                                showWeightedGpa = showWeightedGpa,
                                studyPeriodMode = studyPeriodMode,
                                periodsSchedules = periodsSchedules,
                                corePeriods = corePeriods
                            )
                        }
                    )
                }
                ExpressiveSegmentedCard(index = 2, count = 4) {
                    SettingsActionRow(
                        icon = Icons.AutoMirrored.Rounded.MergeType,
                        title = "Сейф-бэкап .vibe и слияние рейтингов",
                        subtitle = "Экспорт без токенов и объединение до 300 дней рейтинга с одноклассником",
                        accentIcon = true,
                        onClick = { showSafeBackupSheet = true }
                    )
                }
                ExpressiveSegmentedCard(index = 3, count = 4) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBadge(icon = Icons.Rounded.SaveAlt, accent = true)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "Бэкап и восстановление (1 файл)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Темы, настройки, флеш-карточки, цикл питания и заметки",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                                    .format(java.util.Date())
                                backupExportLauncher.launch("vibe_diary_backup_$stamp.json")
                            },
                            modifier = Modifier.weight(1f),
                            shape = PillShape
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Экспорт", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                backupImportLauncher.launch(arrayOf("application/json", "*/*"))
                            },
                            modifier = Modifier.weight(1f),
                            shape = PillShape
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Импорт", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 8. Section: Помощь
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Помощь")
                ExpressiveSegmentedCard(index = 0, count = 1, highlighted = highlightedSettingKey == "cfg_notify") {
                    SettingsActionRow(
                        icon = Icons.Rounded.School,
                        title = "Обучение и подсказки",
                        subtitle = "Пройти интерактивный гид по приложению заново",
                        onClick = {
                            viewModel.restartOnboardingGuide()
                            viewModel.selectTab(ru.mesh.expressive.ui.viewmodel.MainTab.DASHBOARD)
                            Toast.makeText(context, "Интерактивный гид запущен", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }

        // 8. Section: Система
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("Система")
                ExpressiveSegmentedCard(index = 0, count = 3, highlighted = highlightedSettingKey == "cfg_dock") {
                    SettingsToggleRow(
                        icon = Icons.Rounded.VpnLock,
                        title = "Обход VPN для дневника",
                        subtitle = "Пускать запросы напрямую, чтобы дневник и Госуслуги работали при включённом VPN",
                        isChecked = bypassVpnForNetwork,
                        onCheckedChange = { viewModel.toggleBypassVpn(context, it) }
                    )
                }
                ExpressiveSegmentedCard(
                    index = 1,
                    count = 3,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BugReport,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Логи диагностики",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Ошибки сети и сессии (ФИО скрыто)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        FilledTonalButton(
                            onClick = {
                                val dump = ru.mesh.expressive.util.RegionDiagnosticsLog.dump(viewModel.sessionManager)
                                clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(dump))
                                Toast.makeText(context, "Логи скопированы (ФИО скрыто)", Toast.LENGTH_SHORT).show()
                            },
                            shape = PillShape
                        ) {
                            Text("Скопировать")
                        }
                    }
                }
                ExpressiveSegmentedCard(
                    index = 2,
                    count = 3,
                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.errorContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Сброс данных и сессии",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = "Очищает токен, профиль и кэш",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        OutlinedButton(
                            onClick = { showResetConfirmDialog = true },
                            shape = PillShape,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text("Очистить")
                        }
                    }
                }
            }
        }

        // 9. Section: О приложении VibeДневник
        item(key = "about_vibe_diary_card") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionHeader("О приложении VibeДневник")
                ExpressiveSegmentedCard(
                    index = 0,
                    count = 1,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            SettingsIconBadge(icon = Icons.Rounded.AutoAwesome, accent = true)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "VibeДневник",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Универсальный дневник без рекламы и трекеров",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = "v${ru.mesh.expressive.BuildConfig.VERSION_NAME}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    Text(
                        text = "Поддерживаемые регионы: Москва (МЭШ), Московская область, Татарстан, Калуга и колледжи.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Возможности: офлайн-кэш расписания, оценок, ДЗ и QR • фоновые коллажи 2×2 и JSON для ЦДЗ с внешним ИИ • настраиваемые виджеты, дорожная карта уроков и Live-таймер.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    OutlinedButton(
                        onClick = { showResetAdvSettingsDialog = true },
                        shape = PillShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Сбросить расширенные настройки по умолчанию",
                            maxLines = 2,
                        )
                    }
                }
            }
        }
        } // end GENERAL bottom
    }
    } // end Column

    if (showClassInfoDialog) {
        ru.mesh.expressive.ui.components.StudentInfoSheet(
            profile = profile,
            sessionManager = viewModel.sessionManager,
            onDismiss = { showClassInfoDialog = false }
        )
    }

    pendingWallpaperUri?.let { uri ->
        WallpaperCropDialog(
            imageUri = uri,
            onDismiss = { pendingWallpaperUri = null },
            onCropped = { path ->
                pendingWallpaperUri = null
                if (themeReveal != null) {
                    themeReveal.reveal(null) { viewModel.setWallpaper(path) }
                } else {
                    viewModel.setWallpaper(path)
                }
            }
        )
    }

    if (showAppFontDialog) {
        ru.mesh.expressive.ui.components.FontPickerDialog(
            title = "Шрифт приложения",
            selectedFontId = appFontId,
            fontScale = appFontScale,
            fontWeightDelta = appFontWeightDelta,
            onSelect = { viewModel.setAppFontId(it) },
            onDismiss = { showAppFontDialog = false }
        )
    }

    if (showDockTabsDialog) {
        val isGosuslugiProvider = ru.mesh.expressive.data.remote.RegionRegistry.currentRegion.isGosuslugiProvider
        val allAvailableTabs = remember(isGosuslugiProvider, isCollegeRegion) {
            MainTab.entries.filter {
                it != MainTab.AUTH &&
                    !(it == MainTab.SOFT_SKILLS && isGosuslugiProvider) &&
                    !(it == MainTab.WORKBOOK && isGosuslugiProvider) &&
                    (isCollegeRegion || (it != MainTab.GRADEBOOK && it != MainTab.STUDENT_CARD))
            }
        }
        DockTabsEditorDialog(
            currentTabs = dockTabs,
            allAvailableTabs = allAvailableTabs,
            tabLabel = { mainTabMeta(it).third },
            tabIcon = { mainTabMeta(it).first },
            onSave = { tabs ->
                viewModel.setDockTabs(tabs)
                showDockTabsDialog = false
            },
            onReset = {
                viewModel.resetDockTabs()
                showDockTabsDialog = false
            },
            onDismiss = { showDockTabsDialog = false }
        )
    }

    if (showDrawerVisibilityDialog) {
        val isGosuslugiProvider = ru.mesh.expressive.data.remote.RegionRegistry.currentRegion.isGosuslugiProvider
        val allDrawerTabs = remember(isGosuslugiProvider, isCollegeRegion) {
            buildAllDrawerTabs(
                isCollegeRegion = isCollegeRegion,
                isGosuslugiProvider = isGosuslugiProvider,
                includeMoskvenok = true
            )
        }
        DrawerVisibilityDialog(
            visibleTabs = drawerVisibleTabs,
            allDrawerTabs = allDrawerTabs,
            tabLabel = { mainTabMeta(it).third },
            tabIcon = { mainTabMeta(it).first },
            onToggleTab = { tab, visible ->
                viewModel.toggleDrawerTabVisibility(tab, visible)
            },
            onDismiss = { showDrawerVisibilityDialog = false },
            menuStyle = menuStyle,
            onSelectMenuStyle = { viewModel.setMenuStyle(it) }
        )
    }

    if (showTokenDialog) {
        val token = viewModel.currentAuthToken.orEmpty()
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            icon = { Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp)) },
            title = { Text("Активный токен сессии", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("Используется для прямого доступа к API:", style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (token.length > 80) "${token.take(40)}...${token.takeLast(30)}" else token,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(token))
                        Toast.makeText(context, "Токен скопирован в буфер обмена", Toast.LENGTH_SHORT).show()
                        showTokenDialog = false
                    },
                    shape = PillShape
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Скопировать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTokenDialog = false }) {
                    Text("Закрыть")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
        )
    }

    if (showResetAdvSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showResetAdvSettingsDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
            },
            title = { Text("Сбросить расширенные настройки?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Вернёт значения по умолчанию для умных брифингов, фильтров замен, внешнего ИИ и конструктора виджетов. Аккаунт, оценки и заметки останутся нетронутыми."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetAdvSettingsDialog = false
                        VibeAdvancedSettingsStore.resetToDefaults(context)
                        runCatching { EveningBackpackReminderManager.cancel(context) }
                        runCatching { HotPointsReminderManager.rescheduleFromCache(context) }
                        runCatching { ScheduleChangeNotificationHelper.reschedulePendingDigests(context) }
                        runCatching { MoskvenokQrScheduleStore.schedulePreFetchAlarms(context) }
                        runCatching { CustomDashboardWidgetProvider.requestUpdateAll(context) }
                        Toast.makeText(
                            context,
                            "Расширенные настройки сброшены по умолчанию",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    shape = PillShape,
                ) {
                    Text("Сбросить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetAdvSettingsDialog = false }) {
                    Text("Отмена")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            icon = { Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(32.dp)) },
            title = { Text("Сбросить данные?", fontWeight = FontWeight.Bold) },
            text = { Text("Вы выйдете из аккаунта, а локальные настройки и кэш будут полностью удалены.") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirmDialog = false
                        viewModel.clearCache()
                    },
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Да, сбросить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) {
                    Text("Отмена")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
        )
    }

    if (showGpaTargetDialog) {
        GpaTargetScoreDialog(
            initialScore = gpaTargetScore,
            onConfirm = { newScore ->
                viewModel.setGpaTargetScore(newScore)
                showGpaTargetDialog = false
            },
            onDismiss = { showGpaTargetDialog = false }
        )
    }

    if (showCustomClubDialog) {
        CustomClubEditorDialog(
            existingClub = editingClub,
            onDismiss = {
                showCustomClubDialog = false
                editingClub = null
            },
            onSave = { club ->
                viewModel.saveCustomClub(club)
                showCustomClubDialog = false
                editingClub = null
            }
        )
    }

    if (showAvatarDialog) {
        AlertDialog(
            onDismissRequest = { if (!isAvatarLoading) showAvatarDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Face,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Аватар профиля",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(110.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!profile.avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = profile.avatarUrl,
                                contentDescription = "Аватар",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            val initials = "${profile.firstName.firstOrNull() ?: 'М'}${profile.lastName.firstOrNull() ?: 'Э'}"
                            Text(
                                text = initials,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (isAvatarLoading) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.5f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    modifier = Modifier.size(36.dp),
                                    strokeWidth = 3.dp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    val dialogDisplay = ProfileNameFormatter.resolve(profile)
                    Text(
                        text = dialogDisplay.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (dialogDisplay.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.privacyCategoryBlur(
                            category = PrivacyMaskCategory.NAME,
                            shape = RoundedCornerShape(8.dp),
                            blurRadius = 10.dp
                        )
                    )
                    Text(
                        text = if (profile.className.isNotBlank()) "${profile.className} класс" else "Московская электронная школа",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = if (profile.className.isNotBlank()) {
                            Modifier.privacyCategoryBlur(
                                category = PrivacyMaskCategory.SCHOOL,
                                shape = RoundedCornerShape(6.dp),
                                blurRadius = 8.dp
                            )
                        } else {
                            Modifier
                        }
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Button(
                        onClick = { photoPicker.launch("image/*") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = PillShape,
                        enabled = !isAvatarLoading
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (profile.avatarUrl.isNullOrBlank()) "Загрузить фото" else "Сменить аватарку")
                    }

                    if (!profile.avatarUrl.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                isAvatarLoading = true
                                viewModel.deleteAvatar {
                                    isAvatarLoading = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            enabled = !isAvatarLoading
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Удалить аватарку")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showAvatarDialog = false },
                    enabled = !isAvatarLoading
                ) {
                    Text("Закрыть")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
        )
    }

    if (showFlashcardsSheet) {
        val subjectSuggestions = remember(subjectSummaries) {
            subjectSummaries.map { it.subject }.filter { it.isNotBlank() }.distinct()
        }
        CdzStudyFlashcardsSheet(
            subject = "",
            topicOrHomework = "",
            sessionManager = viewModel.sessionManager,
            onDismiss = { showFlashcardsSheet = false },
            suggestedSubjects = subjectSuggestions
        )
    }

    if (showSafeBackupSheet) {
        VibeBackupSheet(
            sessionManager = viewModel.sessionManager,
            onDismiss = { showSafeBackupSheet = false }
        )
    }

    if (showCustomWidgetStudio) {
        CustomWidgetStudioSheet(
            onDismiss = { showCustomWidgetStudio = false }
        )
    }

    if (showThemeStudioSheet) {
        ThemeStudioSheet(
            viewModel = viewModel,
            onDismiss = { showThemeStudioSheet = false }
        )
    }

    if (showSubjectCustomizationSheet) {
        val allSubjectNames = remember(subjectSummaries, weekSchedule, scheduleTomorrow) {
            buildList {
                subjectSummaries.forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
                scheduleTomorrow.forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
                weekSchedule.values.flatten().forEach { if (it.subject.isNotBlank()) add(it.subject.trim()) }
            }.distinct().sorted()
        }
        SubjectCustomizationSheet(
            allSubjectNames = allSubjectNames,
            onDismiss = { showSubjectCustomizationSheet = false }
        )
    }

    if (showAiModelCatalogSheet) {
        AiModelCatalogSheet(
            onDismiss = { showAiModelCatalogSheet = false }
        )
    }

    if (showMckoEmiasHubSheet) {
        MckoEmiasHubSheet(
            viewModel = viewModel,
            onDismiss = { showMckoEmiasHubSheet = false }
        )
    }

    academicExportReport?.let { reportText ->
        AcademicSummaryExportDialog(
            reportText = reportText,
            onCopy = {
                clipboardManager.setText(AnnotatedString(reportText))
                Toast.makeText(context, "Сводка успеваемости скопирована", Toast.LENGTH_SHORT).show()
            },
            onShare = {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Сводка успеваемости — ${profile.className.ifBlank { "VibeДневник" }}")
                    putExtra(Intent.EXTRA_TEXT, reportText)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(sendIntent, "Поделиться сводкой успеваемости"))
                }.onFailure {
                    Toast.makeText(context, "Не удалось открыть меню отправки", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { academicExportReport = null }
        )
    }
}

private fun buildAcademicSummaryReport(
    isLoggedIn: Boolean,
    profile: ru.mesh.expressive.data.model.StudentProfile,
    subjectSummaries: List<ru.mesh.expressive.data.model.SubjectSummary>,
    roundingLimits: ru.mesh.expressive.data.model.RoundingLimits,
    activeGpa: Double,
    showWeightedGpa: Boolean,
    studyPeriodMode: String,
    periodsSchedules: List<ru.mesh.expressive.data.model.PeriodScheduleItemDTO>,
    corePeriods: List<ru.mesh.expressive.data.model.CorePeriodItemDTO>
): String {
    fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

    val studentName = if (isLoggedIn) {
        listOf(profile.lastName, profile.firstName, profile.middleName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Ученик" }
    } else {
        "Демо-профиль"
    }
    val classLabel = profile.className.ifBlank { "—" }

    val periods = ru.mesh.expressive.util.DateUtils.resolveStudyPeriods(
        periodsSchedules = periodsSchedules,
        subjectSummaries = subjectSummaries,
        periodMode = studyPeriodMode,
        className = profile.className,
        corePeriods = corePeriods
    )
    val currentPeriod = periods.firstOrNull { it.isCurrent }
    val modeName = when (studyPeriodMode) {
        "SEMESTERS" -> "Полугодия"
        "QUARTERS" -> "Четверти"
        "TRIMESTERS" -> "Триместры"
        "MODULES" -> "Модули"
        else -> "Авто"
    }
    val periodLabel = currentPeriod?.title?.takeIf { it.isNotBlank() } ?: "Текущий ($modeName)"

    var count5 = 0
    var count4 = 0
    var count3 = 0
    var count2 = 0
    var totalActivePoints = 0
    var totalExpiredPoints = 0

    val subjectLines = subjectSummaries
        .sortedBy { it.subject }
        .map { subj ->
            val avg = subj.getCurrentPeriodAverage(showWeightedGpa, periodMode = studyPeriodMode).takeIf { it > 0.0 }
                ?: subj.getEffectiveAverage(showWeightedGpa)
            val finalInt = subj.finalMark?.trim()?.toIntOrNull()?.takeIf { it in 2..5 }
            val predicted = finalInt ?: if (avg > 0.0) roundingLimits.resolveFinalMark(avg) else 0
            when (predicted) {
                5 -> count5++
                4 -> count4++
                3 -> count3++
                2 -> count2++
            }

            val pointMarks = subj.marks.filter {
                it.isPoint || !it.pointDate.isNullOrBlank() || it.rawValue.endsWith(".") || it.rawValue == "."
            }
            val activePoints = pointMarks.filter { !it.isPointExpired && it.value !in 2..5 }
            val expiredPointsCount = pointMarks.count { it.isPointExpired && it.value !in 2..5 }
            totalActivePoints += activePoints.size
            totalExpiredPoints += expiredPointsCount

            buildString {
                append("• ${subj.subject}: ")
                when {
                    finalInt != null -> {
                        if (avg > 0.0) append("${fmt(avg)} → ")
                        append("итог «$finalInt»")
                    }
                    avg > 0.0 -> {
                        append("${fmt(avg)} → прогноз «$predicted»")
                        val nextThreshold = ru.mesh.expressive.util.GradeForecastHelper.nextGradeThreshold(predicted, roundingLimits)
                        if (nextThreshold != null && nextThreshold > avg) {
                            val gap = nextThreshold - avg
                            if (gap <= 0.25) {
                                append(" (до «${predicted + 1}» +${fmt(gap)})")
                            }
                        }
                    }
                    else -> append("оценок пока нет")
                }
                if (activePoints.isNotEmpty()) {
                    val dates = activePoints.mapNotNull { m ->
                        m.pointDate?.takeIf { it.isNotBlank() }?.let {
                            ru.mesh.expressive.util.DateUtils.formatPointDate(it)
                        }
                    }.distinct().take(2).joinToString(", ")
                    append(" | точек: ${activePoints.size}")
                    if (dates.isNotBlank()) append(" (до $dates)")
                }
                if (expiredPointsCount > 0) {
                    append(" | просрочено точек: $expiredPointsCount")
                }
            }
        }

    return buildString {
        appendLine("Сводка успеваемости — VibeДневник")
        appendLine("Ученик: $studentName")
        appendLine("Класс: $classLabel" + if (profile.schoolName.isNotBlank()) " • ${profile.schoolName}" else "")
        appendLine("Период: $periodLabel")
        if (activeGpa > 0.0) {
            val gpaMode = if (showWeightedGpa) "взвешенный" else "без весов"
            appendLine("Общий средний балл: ${fmt(activeGpa)} ($gpaMode)")
        }
        appendLine("Пороги округления: «3» от ${fmt(roundingLimits.three)} · «4» от ${fmt(roundingLimits.four)} · «5» от ${fmt(roundingLimits.five)}")
        if (count5 + count4 + count3 + count2 > 0) {
            appendLine("Прогноз итогов: 5×$count5 · 4×$count4 · 3×$count3 · 2×$count2")
        }
        if (totalActivePoints > 0 || totalExpiredPoints > 0) {
            appendLine("Активных точек: $totalActivePoints" + if (totalExpiredPoints > 0) " (просрочено: $totalExpiredPoints)" else "")
        }
        appendLine()
        if (subjectLines.isEmpty()) {
            appendLine("Список предметов пока пуст.")
        } else {
            appendLine("Предметы (${subjectLines.size}):")
            subjectLines.forEach { appendLine(it) }
        }
    }.trim()
}

@Composable
private fun AcademicSummaryExportDialog(
    reportText: String,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Summarize,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = "Сводка успеваемости",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    Text(
                        text = reportText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .padding(12.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
                FilledTonalButton(
                    onClick = onCopy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = PillShape
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Копировать текст")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onShare,
                shape = PillShape
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Поделиться")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    )
}

@Composable
internal fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp)
    )
}

@Composable
internal fun ExpressiveSegmentedCard(
    index: Int,
    count: Int,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .searchHighlight(highlighted, cornerRadius = 18.dp),
        shape = segmentedItemShape(index, count),
        color = containerColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun SettingsIconBadge(
    icon: ImageVector,
    accent: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (accent) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accent) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SnowSettingsCard(
    viewModel: MeshMainViewModel,
    index: Int,
    count: Int
) {
    val isSnowEnabled by viewModel.isSnowEnabled.collectAsState()
    val snowMode by viewModel.snowMode.collectAsState()
    val snowOverCards by viewModel.snowOverCards.collectAsState()
    val snowShape by viewModel.snowShape.collectAsState()
    val snowCustomCount by viewModel.snowCustomCount.collectAsState()
    val snowCustomSpeed by viewModel.snowCustomSpeed.collectAsState()
    val snowCustomWind by viewModel.snowCustomWind.collectAsState()
    val snowCustomSize by viewModel.snowCustomSize.collectAsState()

    ExpressiveSegmentedCard(index = index, count = count) {
        SettingsToggleRow(
            icon = if (snowShape == "RAIN") Icons.Rounded.WaterDrop else Icons.Rounded.AcUnit,
            title = "Снегопад и дождь",
            subtitle = "Атмосферный снег или дождь в оформлении интерфейса",
            isChecked = isSnowEnabled,
            accentIcon = true,
            onCheckedChange = { viewModel.toggleSnowEnabled(it) }
        )
        AnimatedVisibility(
            visible = isSnowEnabled,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val snowOptions = remember {
                    listOf(
                        "HEADER" to "Лёгкий в шапке",
                        "BACKGROUND" to "Снегопад на фоне",
                        "BLIZZARD" to "Метель на фоне",
                        "CUSTOM" to "Свой режим"
                    )
                }
                val selectedSnowOption = snowOptions.find { it.first == snowMode } ?: snowOptions.first()
                ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                    items = snowOptions,
                    selectedItem = selectedSnowOption,
                    onItemSelected = { viewModel.setSnowMode(it.first) },
                    label = { it.second },
                    showCheckmark = true,
                    scrollable = false,
                    vertical = true
                )
                val shapeOptions = remember {
                    listOf(
                        "CIRCLE" to "Кругляшок",
                        "SNOWFLAKE" to "Снежинка",
                        "RAIN" to "Дождь",
                        "SAKURA" to "Сакура",
                        "SPARKLES" to "Искры"
                    )
                }
                val selectedShapeOption = shapeOptions.find { it.first == snowShape } ?: shapeOptions.first()
                ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                    items = shapeOptions,
                    selectedItem = selectedShapeOption,
                    onItemSelected = { viewModel.setSnowShape(it.first) },
                    label = { it.second },
                    icon = {
                        when (it.first) {
                            "SNOWFLAKE" -> Icons.Rounded.AcUnit
                            "RAIN" -> Icons.Rounded.WaterDrop
                            "SAKURA" -> Icons.Rounded.Spa
                            "SPARKLES" -> Icons.Rounded.AutoAwesome
                            else -> Icons.Rounded.Circle
                        }
                    },
                    showCheckmark = true,
                    scrollable = true
                )
                AnimatedVisibility(
                    visible = snowMode == "CUSTOM",
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SnowSliderRow(
                            title = "Количество",
                            valueText = "$snowCustomCount",
                            value = snowCustomCount.toFloat(),
                            valueRange = 10f..150f,
                            valueLabel = { "${it.roundToInt()}" },
                            onValueChange = { viewModel.setSnowCustomCount(it.roundToInt(), persist = false) },
                            onValueChangeFinished = { viewModel.persistSnowCustomSettings() }
                        )
                        SnowSliderRow(
                            title = "Скорость падения",
                            valueText = "${snowCustomSpeed.roundToInt()}",
                            value = snowCustomSpeed,
                            valueRange = 15f..180f,
                            valueLabel = { "${it.roundToInt()}" },
                            onValueChange = { viewModel.setSnowCustomSpeed(it, persist = false) },
                            onValueChangeFinished = { viewModel.persistSnowCustomSettings() }
                        )
                        SnowSliderRow(
                            title = "Ветер",
                            valueText = "${snowCustomWind.roundToInt()}",
                            value = snowCustomWind,
                            valueRange = -100f..100f,
                            valueLabel = { "${it.roundToInt()}" },
                            onValueChange = { viewModel.setSnowCustomWind(it, persist = false) },
                            onValueChangeFinished = { viewModel.persistSnowCustomSettings() }
                        )
                        SnowSliderRow(
                            title = "Размер частиц",
                            valueText = String.format(java.util.Locale.US, "%.1fx", snowCustomSize),
                            value = snowCustomSize,
                            valueRange = 0.5f..2.0f,
                            valueLabel = { String.format(java.util.Locale.US, "%.1fx", it) },
                            onValueChange = { viewModel.setSnowCustomSize((it * 10f).roundToInt() / 10f, persist = false) },
                            onValueChangeFinished = { viewModel.persistSnowCustomSettings() }
                        )
                    }
                }
                AnimatedVisibility(
                    visible = snowMode != "HEADER",
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Layers,
                        title = "Перекрывать карточки",
                        subtitle = "Деликатный полупрозрачный слой поверх интерфейса",
                        isChecked = snowOverCards,
                        onCheckedChange = { viewModel.toggleSnowOverCards(it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SnowSliderRow(
    title: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueLabel: (Float) -> String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        ru.mesh.expressive.ui.components.M3ExpressiveSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            valueLabel = valueLabel
        )
    }
}

@Composable
internal fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isChecked: Boolean,
    accentIcon: Boolean = false,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!isChecked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            SettingsIconBadge(icon = icon, accent = accentIcon)
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        ru.mesh.expressive.ui.components.ExpressiveSwitch(
            checked = isChecked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
internal fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentIcon: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            SettingsIconBadge(icon = icon, accent = accentIcon)
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

private fun segmentedItemShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 20.dp
    val inner = 6.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

@Composable
private fun ExpressiveSegmentedToggleRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    subtitle: String,
    isChecked: Boolean,
    accentIcon: Boolean = false
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = segmentedItemShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (accentIcon) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (accentIcon) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.width(10.dp))
            ru.mesh.expressive.ui.components.ExpressiveSwitch(checked = isChecked, onCheckedChange = {})
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, widthDp = 412, heightDp = 900)
@Composable
fun SettingsRedesignGreenMonetPreview() {
    val greenMonet = darkColorScheme(
        primary = Color(0xFF8CD6A4),
        onPrimary = Color(0xFF00391D),
        primaryContainer = Color(0xFF0A522D),
        onPrimaryContainer = Color(0xFFA7F3BF),
        secondary = Color(0xFFB5CCB9),
        onSecondary = Color(0xFF213527),
        secondaryContainer = Color(0xFF284D37),
        onSecondaryContainer = Color(0xFFC6EBD0),
        background = Color(0xFF111411),
        onBackground = Color(0xFFE1E3DF),
        surface = Color(0xFF111411),
        onSurface = Color(0xFFE1E3DF),
        surfaceVariant = Color(0xFF414942),
        onSurfaceVariant = Color(0xFFC1C9C0),
        surfaceContainerLowest = Color(0xFF0C0F0C),
        surfaceContainerLow = Color(0xFF191D19),
        surfaceContainer = Color(0xFF1D211D),
        surfaceContainerHigh = Color(0xFF272B27),
        surfaceContainerHighest = Color(0xFF323632)
    )
    MaterialTheme(colorScheme = greenMonet) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Настройки",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "ИА",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Иван Алексеев",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "ГБОУ Школа № 315 • 8В",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Внешний вид",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 12.dp, bottom = 6.dp)
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = segmentedItemShape(0, 4),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.DarkMode, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text("Тема оформления", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text("Системная, тёмная или светлая", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            val opts = listOf("SYS" to "Системная", "DARK" to "Тёмная", "LIGHT" to "Светлая")
                            ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                                items = opts,
                                selectedItem = opts[1],
                                onItemSelected = {},
                                label = { it.second },
                                showCheckmark = true,
                                scrollable = false
                            )
                        }
                    }
                    ExpressiveSegmentedToggleRow(
                        index = 1, count = 4,
                        icon = Icons.Rounded.Palette,
                        title = "Monet Dynamic Color",
                        subtitle = "Цвета под обои устройства",
                        isChecked = true,
                        accentIcon = true
                    )
                    ExpressiveSegmentedToggleRow(
                        index = 2, count = 4,
                        icon = Icons.Rounded.Contrast,
                        title = "AMOLED чёрный",
                        subtitle = "Чистый чёрный фон (#000000)",
                        isChecked = false
                    )
                    ExpressiveSegmentedToggleRow(
                        index = 3, count = 4,
                        icon = Icons.Rounded.TouchApp,
                        title = "Пружинная физика",
                        subtitle = "Упругие переходы Material Expressive",
                        isChecked = true
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Учёба и уведомления",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 12.dp, bottom = 6.dp)
                    )
                    ExpressiveSegmentedToggleRow(
                        index = 0, count = 2,
                        icon = Icons.Rounded.NotificationsActive,
                        title = "Уведомления об оценках",
                        subtitle = "Мгновенный пуш о новых баллах",
                        isChecked = true,
                        accentIcon = true
                    )
                    ExpressiveSegmentedToggleRow(
                        index = 1, count = 2,
                        icon = Icons.Rounded.Calculate,
                        title = "Учитывать просроченные точки",
                        subtitle = "Строгий расчёт GPA по формуле дневника",
                        isChecked = true
                    )
                }
            }
        }
    }
}

@Composable
private fun GpaTargetScoreContent(
    gpaTargetScore: Float,
    onValueChange: (Float) -> Unit,
    onScoreClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 1400f),
        label = "gpa_chip_scale"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            SettingsIconBadge(icon = Icons.Rounded.Grade)
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = "Целевой средний балл",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onScoreClick()
            },
            interactionSource = interactionSource,
            shape = PillShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = String.format(java.util.Locale.US, "%.2f", gpaTargetScore),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Ввести вручную",
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
    val derivedLimits = remember(gpaTargetScore) {
        ru.mesh.expressive.util.GradeForecastHelper.computeThresholdsFromTarget(gpaTargetScore.toDouble())
    }
    ru.mesh.expressive.ui.components.M3ExpressiveSlider(
        value = gpaTargetScore.coerceIn(4.00f, 5.00f),
        onValueChange = { onValueChange((it * 100).roundToInt() / 100f) },
        valueRange = 4.00f..5.00f,
        steps = 99,
        valueLabel = { String.format(java.util.Locale.US, "%.2f", it) }
    )
    Text(
        text = String.format(
            java.util.Locale.US,
            "Пороги: «3» от %.2f · «4» от %.2f · «5» от %.2f",
            derivedLimits.three,
            derivedLimits.four,
            derivedLimits.five
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(4.50f, 4.51f, 4.60f, 4.70f, 4.75f).forEach { preset ->
            val selected = kotlin.math.abs(gpaTargetScore - preset) < 0.005f
            FilterChip(
                selected = selected,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onValueChange(preset)
                },
                label = {
                    Text(
                        String.format(java.util.Locale.US, "%.2f", preset),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                shape = PillShape
            )
        }
    }
}

@Composable
private fun GpaTargetScoreDialog(
    initialScore: Float,
    onConfirm: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val initialText = remember(initialScore) {
        String.format(java.util.Locale.US, "%.2f", initialScore)
    }
    var fieldValue by remember(initialScore) {
        mutableStateOf(
            TextFieldValue(
                text = initialText,
                selection = TextRange(0, initialText.length)
            )
        )
    }
    val focusRequester = remember { FocusRequester() }
    val isInspection = LocalInspectionMode.current

    LaunchedEffect(isInspection) {
        if (!isInspection) {
            kotlinx.coroutines.delay(100)
            runCatching { focusRequester.requestFocus() }
        }
    }

    val normalized = fieldValue.text.replace(',', '.').trim()
    val parsedScore = normalized.toFloatOrNull()
    val isValid = parsedScore != null && parsedScore in 2.00f..5.00f
    val showError = fieldValue.text.isNotEmpty() && !isValid

    val submit: () -> Unit = {
        if (isValid && parsedScore != null) {
            val rounded = ((parsedScore * 100f).roundToInt() / 100f).coerceIn(2.00f, 5.00f)
            onConfirm(rounded)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Grade,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = "Целевой средний балл",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Укажите точное значение от 2.00 до 5.00.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = fieldValue,
                    onValueChange = { incoming ->
                        val raw = incoming.text.replace(',', '.')
                        val dotCount = raw.count { it == '.' }
                        val afterDot = raw.substringAfter('.', "")
                        val isAllowed = raw.length <= 5 &&
                            dotCount <= 1 &&
                            raw.all { it.isDigit() || it == '.' } &&
                            (!raw.contains('.') || afterDot.length <= 2)
                        if (isAllowed) {
                            fieldValue = incoming.copy(text = raw)
                        }
                    },
                    label = { Text("Целевой балл") },
                    placeholder = { Text("4.65") },
                    singleLine = true,
                    isError = showError,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { submit() }
                    ),
                    trailingIcon = {
                        if (fieldValue.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    fieldValue = TextFieldValue("")
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Очистить"
                                )
                            }
                        }
                    },
                    supportingText = {
                        Text(
                            text = if (showError) {
                                "Допустимый диапазон: от 2.00 до 5.00"
                            } else {
                                "Слайдер идёт с шагом 0.10, здесь — любая точность"
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = submit,
                enabled = isValid,
                shape = PillShape
            ) {
                Text("Применить")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = PillShape
            ) {
                Text("Отмена")
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    )
}

@Composable
fun CustomClubsSettingsSection(
    clubs: List<ru.mesh.expressive.data.model.CustomClubItem>,
    onAddClub: () -> Unit,
    onEditClub: (ru.mesh.expressive.data.model.CustomClubItem) -> Unit,
    onToggleClub: (String, Boolean) -> Unit,
    onDeleteClub: (String) -> Unit
) {
    val dayShortMap = remember {
        mapOf(1 to "ПН", 2 to "ВТ", 3 to "СР", 4 to "ЧТ", 5 to "ПТ", 6 to "СБ", 7 to "ВС")
    }
    val totalCards = clubs.size + 1
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingsSectionHeader("Мои кружки и секции")
        clubs.forEachIndexed { index, club ->
            val daysLabel = club.daysOfWeek.sorted().mapNotNull { dayShortMap[it] }.joinToString(", ")
            val timeLabel = if (club.endTime.isNotBlank()) "${club.startTime}–${club.endTime}" else club.startTime
            val roomPart = club.room.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""
            ExpressiveSegmentedCard(index = index, count = totalCards) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditClub(club) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = club.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$daysLabel • $timeLabel$roomPart",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExpressiveSwitch(
                            checked = club.isEnabled,
                            onCheckedChange = { onToggleClub(club.id, it) }
                        )
                        IconButton(onClick = { onDeleteClub(club.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Удалить кружок",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
        ExpressiveSegmentedCard(index = clubs.size, count = totalCards) {
            FilledTonalButton(
                onClick = onAddClub,
                shape = PillShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Добавить кружок (после 16:50)")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomClubEditorDialog(
    existingClub: ru.mesh.expressive.data.model.CustomClubItem?,
    onDismiss: () -> Unit,
    onSave: (ru.mesh.expressive.data.model.CustomClubItem) -> Unit
) {
    var title by remember(existingClub) { mutableStateOf(existingClub?.title ?: "") }
    var selectedDays by remember(existingClub) { mutableStateOf(existingClub?.daysOfWeek ?: setOf(1, 3)) }
    var startTime by remember(existingClub) { mutableStateOf(existingClub?.startTime?.ifBlank { "16:50" } ?: "16:50") }
    var endTime by remember(existingClub) { mutableStateOf(existingClub?.endTime ?: "18:20") }
    var room by remember(existingClub) { mutableStateOf(existingClub?.room ?: "") }

    val dayOptions = remember {
        listOf(1 to "ПН", 2 to "ВТ", 3 to "СР", 4 to "ЧТ", 5 to "ПТ", 6 to "СБ", 7 to "ВС")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (existingClub == null) "Новый кружок" else "Редактировать кружок",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название кружка") },
                    placeholder = { Text("Например: Робототехника") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Дни недели",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    dayOptions.forEach { (dow, label) ->
                        val checked = dow in selectedDays
                        FilterChip(
                            selected = checked,
                            onClick = {
                                selectedDays = if (checked) selectedDays - dow else selectedDays + dow
                            },
                            label = { Text(label, fontWeight = FontWeight.Bold) },
                            shape = PillShape
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = startTime,
                        onValueChange = { if (it.length <= 5) startTime = it },
                        label = { Text("Начало") },
                        placeholder = { Text("16:50") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endTime,
                        onValueChange = { if (it.length <= 5) endTime = it },
                        label = { Text("Конец") },
                        placeholder = { Text("18:20") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Кабинет / место (необяз.)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        ru.mesh.expressive.data.model.CustomClubItem(
                            id = existingClub?.id ?: java.util.UUID.randomUUID().toString(),
                            title = title.trim(),
                            daysOfWeek = selectedDays,
                            startTime = startTime.trim().ifBlank { "16:50" },
                            endTime = endTime.trim(),
                            room = room.trim(),
                            isEnabled = existingClub?.isEnabled ?: true
                        )
                    )
                },
                enabled = title.isNotBlank() && selectedDays.isNotEmpty(),
                shape = PillShape
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = PillShape) {
                Text("Отмена")
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    )
}

@Composable
private fun CustomWidgetStudioHeroCard(
    settings: VibeAdvancedSettings,
    onOpenStudio: () -> Unit,
    onQuickPin: () -> Unit,
) {
    val context = LocalContext.current
    val cfg = settings.customWidget
    val enabledModules = remember(cfg) {
        listOf(
            cfg.showNextLesson,
            cfg.showGpaAndHotPoints,
            cfg.showHomeworkAndCdz,
            cfg.showTodayMeal,
            cfg.showHolidaysCountdown,
            cfg.showQrQuickButton,
        ).count { it }
    }
    val pinned = remember(cfg) { CustomDashboardWidgetProvider.pinnedCount(context) }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingsSectionHeader("Конструктор кастомного виджета")
        ExpressiveSegmentedCard(
            index = 0,
            count = 1,
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsIconBadge(icon = Icons.Rounded.Widgets, accent = true)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "«${cfg.title}» (2×2 … 5×4)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append("Стиль: ${cfg.style.label} · ${cfg.opacityPercent}% · модулей: $enabledModules")
                            if (pinned > 0) append(" · на экране: $pinned")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onOpenStudio,
                    shape = PillShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Настроить", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onQuickPin,
                    shape = PillShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.AddToHomeScreen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("На экран", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun buildScheduleReplacementSummary(settings: VibeAdvancedSettings): String {
    val evTime = String.format(
        java.util.Locale.US,
        "%02d:%02d",
        settings.scheduleEveningDigestHour,
        settings.scheduleEveningDigestMinute,
    )
    val mrTime = String.format(
        java.util.Locale.US,
        "%02d:%02d",
        settings.scheduleMorningDigestHour,
        settings.scheduleMorningDigestMinute,
    )
    val modeLabel = if (settings.scheduleDeliveryMode == ScheduleNotifyDeliveryMode.SCHEDULED_DIGEST) {
        "Сводка $evTime / $mrTime"
    } else {
        "Сразу (ночью в $mrTime)"
    }
    val rulesCount = settings.ignoredReplacementRules.size
    return buildString {
        append(modeLabel)
        if (rulesCount > 0) append(" · Искл.: $rulesCount")
        if (settings.hideTeacherReplacementBadgeGlobally) append(" · Плашки скрыты")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartFeaturesAndWidgetStudioSection(
    settings: VibeAdvancedSettings,
    availableSubjects: List<String>,
    onOpenWidgetStudio: () -> Unit,
    onQuickPinWidget: () -> Unit,
    onUpdateSettings: ((VibeAdvancedSettings) -> VibeAdvancedSettings) -> Unit,
    onUpdateScheduleSettings: ((VibeAdvancedSettings) -> VibeAdvancedSettings) -> Unit,
    onToggleEveningBackpack: (Boolean) -> Unit,
    onEveningBackpackTimeChanged: (hour: Int, minute: Int) -> Unit,
    onToggleHotPointsReminder: (Boolean) -> Unit,
    onHotPointsScheduleChanged: (daysBefore: Int, hour: Int) -> Unit,
) {
    val context = LocalContext.current
    var expandScheduleReplacements by remember { mutableStateOf(false) }
    var expandSmartBriefings by remember { mutableStateOf(false) }
    var expandGradesCdzAttendance by remember { mutableStateOf(false) }
    var expandMealsCycle by remember { mutableStateOf(false) }
    var expandWidgetStudio by remember { mutableStateOf(false) }

    val cfg = settings.customWidget
    val enabledModulesCount = remember(cfg) {
        listOf(
            cfg.showNextLesson,
            cfg.showGpaAndHotPoints,
            cfg.showHomeworkAndCdz,
            cfg.showTodayMeal,
            cfg.showHolidaysCountdown,
            cfg.showQrQuickButton,
        ).count { it }
    }
    val backpackTimeFormatted = remember(settings.eveningBackpackHour, settings.eveningBackpackMinute) {
        String.format(java.util.Locale.US, "%02d:%02d", settings.eveningBackpackHour, settings.eveningBackpackMinute)
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingsSectionHeader("Умные функции и автоматизация")

        // 0. Замены уроков и расписание
        ExpressiveSegmentedCard(index = 0, count = 5) {
            CollapsibleSmartGroupHeader(
                icon = Icons.Rounded.EventRepeat,
                title = "Замены уроков и расписание",
                summary = buildScheduleReplacementSummary(settings),
                expanded = expandScheduleReplacements,
                onToggle = { expandScheduleReplacements = !expandScheduleReplacements },
            )
            AnimatedVisibility(
                visible = expandScheduleReplacements,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                ScheduleReplacementsSettingsContent(
                    settings = settings,
                    availableSubjects = availableSubjects,
                    onUpdateScheduleSettings = onUpdateScheduleSettings,
                )
            }
        }

        // 1. Умные уведомления и брифинги (Утренний брифинг, Вечерний рюкзак #9, Горящие точки #3, Авто-сбор звёзд, Офлайн-кэш QR)
        ExpressiveSegmentedCard(index = 1, count = 5) {
            CollapsibleSmartGroupHeader(
                icon = Icons.Rounded.WbSunny,
                title = "Умные уведомления и брифинги",
                summary = buildString {
                    append(if (settings.morningBriefingEnabled) "Брифинг до ${settings.morningBriefingUntilHour}:00" else "Брифинг выкл")
                    append(" · ")
                    append(if (settings.eveningBackpackEnabled) "Рюкзак $backpackTimeFormatted" else "Рюкзак выкл")
                    append(" · ")
                    append(if (settings.autoClaimStarsEnabled) "Звёзды авто" else "Звёзды вручную")
                    append(" · ")
                    append(if (settings.moskvenokOfflineGraceMode) "QR за ${settings.moskvenokPreFetchMinutesBefore} мин" else "QR онлайн")
                },
                expanded = expandSmartBriefings,
                onToggle = { expandSmartBriefings = !expandSmartBriefings },
            )
            AnimatedVisibility(
                visible = expandSmartBriefings,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Утренний брифинг на Главной
                    SettingsToggleRow(
                        icon = Icons.Rounded.WbSunny,
                        title = "Утренний брифинг на Главной",
                        subtitle = "Компактная карточка: первый урок, ДЗ, питание, QR и карточки",
                        isChecked = settings.morningBriefingEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(morningBriefingEnabled = enabled) }
                        },
                    )
                    AnimatedVisibility(
                        visible = settings.morningBriefingEnabled,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactValueStepperRow(
                                label = "Показывать на Главной до",
                                valueText = "${settings.morningBriefingUntilHour}:00",
                                canDecrement = settings.morningBriefingUntilHour > 9,
                                canIncrement = settings.morningBriefingUntilHour < 23,
                                onDecrement = {
                                    onUpdateSettings {
                                        it.copy(morningBriefingUntilHour = (it.morningBriefingUntilHour - 1).coerceIn(9, 23))
                                    }
                                },
                                onIncrement = {
                                    onUpdateSettings {
                                        it.copy(morningBriefingUntilHour = (it.morningBriefingUntilHour + 1).coerceIn(9, 23))
                                    }
                                },
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(11, 14, 18, 23).forEach { hour ->
                                    FilterChip(
                                        selected = settings.morningBriefingUntilHour == hour,
                                        onClick = {
                                            onUpdateSettings { it.copy(morningBriefingUntilHour = hour) }
                                        },
                                        label = {
                                            Text(
                                                text = if (hour == 23) "Весь день" else "до $hour:00",
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        },
                                        shape = PillShape,
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Вечерний сбор рюкзака (#9)
                    SettingsToggleRow(
                        icon = Icons.Rounded.Backpack,
                        title = "Вечерний сбор рюкзака",
                        subtitle = if (settings.eveningBackpackEnabled) {
                            "Ежедневно в $backpackTimeFormatted: уроки на завтра, долги по ДЗ и контрольные"
                        } else {
                            "Выключено по умолчанию — включите для ежедневного напоминания вечером"
                        },
                        isChecked = settings.eveningBackpackEnabled,
                        accentIcon = settings.eveningBackpackEnabled,
                        onCheckedChange = onToggleEveningBackpack,
                    )
                    AnimatedVisibility(
                        visible = settings.eveningBackpackEnabled,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        val totalMinutes = settings.eveningBackpackHour * 60 + settings.eveningBackpackMinute
                        val minAllowed = 19 * 60 // 19:00
                        val maxAllowed = 22 * 60 + 30 // 22:30
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactValueStepperRow(
                                label = "Время напоминания (19:00–22:30)",
                                valueText = backpackTimeFormatted,
                                canDecrement = totalMinutes > minAllowed,
                                canIncrement = totalMinutes < maxAllowed,
                                onDecrement = {
                                    val next = (totalMinutes - 15).coerceIn(minAllowed, maxAllowed)
                                    onEveningBackpackTimeChanged(next / 60, next % 60)
                                },
                                onIncrement = {
                                    val next = (totalMinutes + 15).coerceIn(minAllowed, maxAllowed)
                                    onEveningBackpackTimeChanged(next / 60, next % 60)
                                },
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(
                                    19 to 30,
                                    20 to 0,
                                    20 to 30,
                                    21 to 0,
                                ).forEach { (h, m) ->
                                    val selected = settings.eveningBackpackHour == h && settings.eveningBackpackMinute == m
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onEveningBackpackTimeChanged(h, m) },
                                        label = {
                                            Text(
                                                text = String.format(java.util.Locale.US, "%02d:%02d", h, m),
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        },
                                        shape = PillShape,
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Горящие точки (долги) (#3)
                    SettingsToggleRow(
                        icon = Icons.Rounded.LocalFireDepartment,
                        title = "Горящие точки (долги)",
                        subtitle = "Напоминание об истекающих оценках с точкой до закрытия дедлайна",
                        isChecked = settings.hotPointsReminderEnabled,
                        onCheckedChange = onToggleHotPointsReminder,
                    )
                    AnimatedVisibility(
                        visible = settings.hotPointsReminderEnabled,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Предупреждать за сколько дней до сгорания",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(1, 2, 3, 5).forEach { days ->
                                    FilterChip(
                                        selected = settings.hotPointsDaysBefore == days,
                                        onClick = {
                                            onHotPointsScheduleChanged(days, settings.hotPointsReminderHour)
                                        },
                                        label = { Text("$days дн.", maxLines = 1, softWrap = false) },
                                        shape = PillShape,
                                    )
                                }
                            }
                            CompactValueStepperRow(
                                label = "Час уведомления о точках",
                                valueText = String.format(java.util.Locale.US, "%02d:00", settings.hotPointsReminderHour),
                                canDecrement = settings.hotPointsReminderHour > 8,
                                canIncrement = settings.hotPointsReminderHour < 22,
                                onDecrement = {
                                    onHotPointsScheduleChanged(
                                        settings.hotPointsDaysBefore,
                                        (settings.hotPointsReminderHour - 1).coerceIn(8, 22),
                                    )
                                },
                                onIncrement = {
                                    onHotPointsScheduleChanged(
                                        settings.hotPointsDaysBefore,
                                        (settings.hotPointsReminderHour + 1).coerceIn(8, 22),
                                    )
                                },
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(16, 18, 19, 20).forEach { hour ->
                                    FilterChip(
                                        selected = settings.hotPointsReminderHour == hour,
                                        onClick = {
                                            onHotPointsScheduleChanged(settings.hotPointsDaysBefore, hour)
                                        },
                                        label = { Text("$hour:00", maxLines = 1, softWrap = false) },
                                        shape = PillShape,
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Авто-сбор звёзд (Подарки и Турниры)
                    SettingsToggleRow(
                        icon = Icons.Rounded.Star,
                        title = "Авто-сбор звёзд (Подарки и Турниры)",
                        subtitle = "Автоматически забирать ежедневный подарок, готовые задания и награды турниров после синхронизации и ЦДЗ",
                        isChecked = settings.autoClaimStarsEnabled,
                        accentIcon = settings.autoClaimStarsEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(autoClaimStarsEnabled = enabled) }
                        },
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Офлайн-кэш QR «Москвёнка» и предзагрузка
                    SettingsToggleRow(
                        icon = Icons.Rounded.QrCode2,
                        title = "Офлайн-кэш QR «Москвёнка» и предзагрузка",
                        subtitle = "Показывать кэшированный QR без затемнения при потере сети у турникета и заранее обновлять его за ${settings.moskvenokPreFetchMinutesBefore} мин до расписания",
                        isChecked = settings.moskvenokOfflineGraceMode,
                        accentIcon = settings.moskvenokOfflineGraceMode,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(moskvenokOfflineGraceMode = enabled) }
                            MoskvenokQrScheduleStore.schedulePreFetchAlarms(context)
                        },
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Предзагружать QR заранее (до окна автооткрытия)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(2, 5, 10, 15).forEach { mins ->
                                FilterChip(
                                    selected = settings.moskvenokPreFetchMinutesBefore == mins,
                                    onClick = {
                                        onUpdateSettings { it.copy(moskvenokPreFetchMinutesBefore = mins) }
                                        MoskvenokQrScheduleStore.schedulePreFetchAlarms(context)
                                    },
                                    label = { Text("$mins мин", maxLines = 1, softWrap = false) },
                                    shape = PillShape,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Оценки, ЦДЗ и пропуски
        ExpressiveSegmentedCard(index = 2, count = 5) {
            CollapsibleSmartGroupHeader(
                icon = Icons.Rounded.School,
                title = "Оценки, ЦДЗ и пропуски",
                summary = buildString {
                    append("Цель ${String.format(java.util.Locale.US, "%.2f", settings.gradeRescueTargetGpa)}")
                    append(" · Пропуски: ${settings.attendanceWarningPercent}%")
                    append(" · ИИ: ${settings.preferredExternalAi.label}")
                },
                expanded = expandGradesCdzAttendance,
                onToggle = { expandGradesCdzAttendance = !expandGradesCdzAttendance },
            )
            AnimatedVisibility(
                visible = expandGradesCdzAttendance,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // План спасения оценок (#1)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SettingsIconBadge(icon = Icons.AutoMirrored.Rounded.TrendingUp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "План спасения оценок",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Целевой GPA для расчёта нужных оценок в разделе «Оценки»",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(3.5, 4.0, 4.5, 4.75).forEach { target ->
                                val selected = kotlin.math.abs(settings.gradeRescueTargetGpa - target) < 0.01
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateSettings { it.copy(gradeRescueTargetGpa = target) }
                                    },
                                    label = {
                                        Text(
                                            text = if (target == 4.75) "4.75" else String.format(java.util.Locale.US, "%.1f", target),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    },
                                    shape = PillShape,
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Прогноз по оставшимся урокам до конца периода (по умолчанию выключен)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsIconBadge(icon = Icons.Rounded.EventAvailable)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Прогноз по оставшимся урокам",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Показывать в предметах, сколько уроков осталось до конца периода и сколько «5» нужно до цели",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.remainingLessonsGoalHintEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(remainingLessonsGoalHintEnabled = enabled) }
                            },
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Лимит пропусков по предметам (#10)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SettingsIconBadge(icon = Icons.Rounded.EventBusy)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Лимит пропусков по предметам",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Порог предупреждения о риске неаттестации в «Посещаемости»",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(10, 15, 20, 25, 30).forEach { pct ->
                                FilterChip(
                                    selected = settings.attendanceWarningPercent == pct,
                                    onClick = {
                                        onUpdateSettings { it.copy(attendanceWarningPercent = pct) }
                                    },
                                    label = { Text("$pct%", maxLines = 1, softWrap = false) },
                                    shape = PillShape,
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // Внешний ИИ для уведомления «Коллаж + JSON»
                    ExternalAiTargetSelectorContent(
                        settings = settings,
                        onUpdateSettings = onUpdateSettings,
                    )
                }
            }
        }

        // 3. Питание и цикл еды
        ExpressiveSegmentedCard(index = 3, count = 5) {
            CollapsibleSmartGroupHeader(
                icon = Icons.Rounded.Restaurant,
                title = "Питание и цикл еды",
                summary = if (settings.mealCycleAutoDetect) {
                    "Автоопределение цикла по истории меню"
                } else {
                    "Вручную: ${settings.mealCycleManualDays} дн."
                },
                expanded = expandMealsCycle,
                onToggle = { expandMealsCycle = !expandMealsCycle },
            )
            AnimatedVisibility(
                visible = expandMealsCycle,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    SettingsToggleRow(
                        icon = Icons.Rounded.Restaurant,
                        title = "Автоопределение цикла еды",
                        subtitle = if (settings.mealCycleAutoDetect) {
                            "Определяет длину школьного цикла меню автоматически по истории"
                        } else {
                            "Используется ручная длина цикла: ${settings.mealCycleManualDays} дн."
                        },
                        isChecked = settings.mealCycleAutoDetect,
                        onCheckedChange = { auto ->
                            onUpdateSettings { it.copy(mealCycleAutoDetect = auto) }
                        },
                    )
                    AnimatedVisibility(
                        visible = !settings.mealCycleAutoDetect,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactValueStepperRow(
                                label = "Длина цикла меню (7–28 дн.)",
                                valueText = "${settings.mealCycleManualDays} дн.",
                                canDecrement = settings.mealCycleManualDays > 7,
                                canIncrement = settings.mealCycleManualDays < 28,
                                onDecrement = {
                                    onUpdateSettings {
                                        it.copy(mealCycleManualDays = (it.mealCycleManualDays - 1).coerceIn(7, 28))
                                    }
                                },
                                onIncrement = {
                                    onUpdateSettings {
                                        it.copy(mealCycleManualDays = (it.mealCycleManualDays + 1).coerceIn(7, 28))
                                    }
                                },
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(10, 14, 21, 28).forEach { days ->
                                    FilterChip(
                                        selected = settings.mealCycleManualDays == days,
                                        onClick = {
                                            onUpdateSettings { it.copy(mealCycleManualDays = days) }
                                        },
                                        label = { Text("$days дн.", maxLines = 1, softWrap = false) },
                                        shape = PillShape,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Конструктор виджетов
        ExpressiveSegmentedCard(index = 4, count = 5) {
            CollapsibleSmartGroupHeader(
                icon = Icons.Rounded.Widgets,
                title = "Конструктор виджетов",
                summary = "«${cfg.title}» · ${cfg.style.label} · ${cfg.opacityPercent}% · модулей: $enabledModulesCount",
                expanded = expandWidgetStudio,
                onToggle = { expandWidgetStudio = !expandWidgetStudio },
            )
            AnimatedVisibility(
                visible = expandWidgetStudio,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Text(
                        text = "Соберите свой виджет 2×2 … 5×4: стиль, прозрачность, цвет, модули и кнопка QR.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onOpenWidgetStudio,
                            shape = PillShape,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Настроить", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = onQuickPinWidget,
                            shape = PillShape,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.AddToHomeScreen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("На экран", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleReplacementsSettingsContent(
    settings: VibeAdvancedSettings,
    availableSubjects: List<String>,
    onUpdateScheduleSettings: ((VibeAdvancedSettings) -> VibeAdvancedSettings) -> Unit,
) {
    var showAddOrEditRuleDialog by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<SubjectReplacementIgnoreRule?>(null) }

    val eveningTimeText = remember(settings.scheduleEveningDigestHour, settings.scheduleEveningDigestMinute) {
        String.format(
            java.util.Locale.US,
            "%02d:%02d",
            settings.scheduleEveningDigestHour,
            settings.scheduleEveningDigestMinute,
        )
    }
    val morningTimeText = remember(settings.scheduleMorningDigestHour, settings.scheduleMorningDigestMinute) {
        String.format(
            java.util.Locale.US,
            "%02d:%02d",
            settings.scheduleMorningDigestHour,
            settings.scheduleMorningDigestMinute,
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        // 1. Все 5 типов уведомлений о заменах + глобальное скрытие плашки
        Text(
            text = "Типы изменений расписания",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        SettingsToggleRow(
            icon = Icons.Rounded.SwapHoriz,
            title = "Замена предмета",
            subtitle = "Когда вместо одного урока поставили другой предмет",
            isChecked = settings.scheduleNotifySubjectReplaced,
            onCheckedChange = { v -> onUpdateScheduleSettings { it.copy(scheduleNotifySubjectReplaced = v) } },
        )
        SettingsToggleRow(
            icon = Icons.Rounded.Person,
            title = "Замена учителя",
            subtitle = "Когда предмет тот же, но урок ведёт другой преподаватель",
            isChecked = settings.scheduleNotifyTeacherReplaced,
            onCheckedChange = { v -> onUpdateScheduleSettings { it.copy(scheduleNotifyTeacherReplaced = v) } },
        )
        SettingsToggleRow(
            icon = Icons.Rounded.MeetingRoom,
            title = "Смена кабинета",
            subtitle = "Уведомлять при переносе урока в другую аудиторию",
            isChecked = settings.scheduleNotifyRoomChanged,
            onCheckedChange = { v -> onUpdateScheduleSettings { it.copy(scheduleNotifyRoomChanged = v) } },
        )
        SettingsToggleRow(
            icon = Icons.Rounded.EventBusy,
            title = "Отмена урока",
            subtitle = "Уведомлять, если урок сняли из расписания",
            isChecked = settings.scheduleNotifyLessonCanceled,
            onCheckedChange = { v -> onUpdateScheduleSettings { it.copy(scheduleNotifyLessonCanceled = v) } },
        )
        SettingsToggleRow(
            icon = Icons.Rounded.AddCircleOutline,
            title = "Добавление урока",
            subtitle = "Уведомлять о новом добавленном уроке",
            isChecked = settings.scheduleNotifyLessonAdded,
            onCheckedChange = { v -> onUpdateScheduleSettings { it.copy(scheduleNotifyLessonAdded = v) } },
        )
        SettingsToggleRow(
            icon = Icons.Rounded.VisibilityOff,
            title = "Скрывать плашку «Замена учителя» везде",
            subtitle = "Убирает пометку замены учителя со всех уроков на Главной и в Расписании",
            isChecked = settings.hideTeacherReplacementBadgeGlobally,
            onCheckedChange = { v -> onUpdateScheduleSettings { it.copy(hideTeacherReplacementBadgeGlobally = v) } },
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        // 2. Исключения по урокам (ignoredReplacementRules)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Исключения по урокам",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Скройте постоянные замены (например, Информатика) в пушах и интерфейсе",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                onClick = {
                    editingRule = null
                    showAddOrEditRuleDialog = true
                },
                shape = PillShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Добавить урок", maxLines = 1, softWrap = false)
            }
        }

        if (settings.ignoredReplacementRules.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Исключений пока нет. Нажмите «+ Добавить урок», чтобы убрать шум по конкретному предмету.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                settings.ignoredReplacementRules.forEach { rule ->
                    val tags = buildList {
                        if (rule.hideAllMentionsInUi) add("Скрыто в UI")
                        if (rule.ignoreTeacherReplace) add("Учитель")
                        if (rule.ignoreRoomChange) add("Кабинет")
                        if (rule.ignoreSubjectReplace) add("Предмет")
                        if (rule.ignoreCanceled) add("Отмена")
                        if (rule.ignoreAdded) add("Добавл.")
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = rule.subject,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = tags.joinToString(" · ").ifBlank { "Нет активных фильтров" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    editingRule = rule
                                    showAddOrEditRuleDialog = true
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Изменить правило",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    onUpdateScheduleSettings { prev ->
                                        prev.copy(
                                            ignoredReplacementRules = prev.ignoredReplacementRules.filterNot {
                                                it.subject.equals(rule.subject, ignoreCase = true)
                                            },
                                        )
                                    }
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Удалить правило",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        // 3. Расписание уведомлений о заменах (сводка 21:00 / 07:00)
        Text(
            text = "Расписание уведомлений о заменах",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ScheduleNotifyDeliveryMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.scheduleDeliveryMode == mode,
                    onClick = {
                        onUpdateScheduleSettings { it.copy(scheduleDeliveryMode = mode) }
                    },
                    label = { Text(mode.label, maxLines = 1, softWrap = false) },
                    shape = PillShape,
                )
            }
        }

        // Вечерняя сводка
        val eveningTotalMin = settings.scheduleEveningDigestHour * 60 + settings.scheduleEveningDigestMinute
        val eveningMinAllowed = 16 * 60
        val eveningMaxAllowed = 23 * 60 + 45
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CompactValueStepperRow(
                label = "Вечерняя сводка (замены на завтра)",
                valueText = eveningTimeText,
                canDecrement = eveningTotalMin > eveningMinAllowed,
                canIncrement = eveningTotalMin < eveningMaxAllowed,
                onDecrement = {
                    val next = (eveningTotalMin - 15).coerceIn(eveningMinAllowed, eveningMaxAllowed)
                    onUpdateScheduleSettings {
                        it.copy(scheduleEveningDigestHour = next / 60, scheduleEveningDigestMinute = next % 60)
                    }
                },
                onIncrement = {
                    val next = (eveningTotalMin + 15).coerceIn(eveningMinAllowed, eveningMaxAllowed)
                    onUpdateScheduleSettings {
                        it.copy(scheduleEveningDigestHour = next / 60, scheduleEveningDigestMinute = next % 60)
                    }
                },
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(19 to 0, 20 to 0, 21 to 0, 22 to 0).forEach { (h, m) ->
                    val selected = settings.scheduleEveningDigestHour == h && settings.scheduleEveningDigestMinute == m
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onUpdateScheduleSettings {
                                it.copy(scheduleEveningDigestHour = h, scheduleEveningDigestMinute = m)
                            }
                        },
                        label = {
                            Text(
                                text = String.format(java.util.Locale.US, "%02d:%02d", h, m),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        shape = PillShape,
                    )
                }
            }
        }

        // Утренняя сводка (после ночных замен)
        val morningTotalMin = settings.scheduleMorningDigestHour * 60 + settings.scheduleMorningDigestMinute
        val morningMinAllowed = 5 * 60
        val morningMaxAllowed = 11 * 60 + 45
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CompactValueStepperRow(
                label = "Утренняя сводка (после ночных замен)",
                valueText = morningTimeText,
                canDecrement = morningTotalMin > morningMinAllowed,
                canIncrement = morningTotalMin < morningMaxAllowed,
                onDecrement = {
                    val next = (morningTotalMin - 15).coerceIn(morningMinAllowed, morningMaxAllowed)
                    onUpdateScheduleSettings {
                        it.copy(scheduleMorningDigestHour = next / 60, scheduleMorningDigestMinute = next % 60)
                    }
                },
                onIncrement = {
                    val next = (morningTotalMin + 15).coerceIn(morningMinAllowed, morningMaxAllowed)
                    onUpdateScheduleSettings {
                        it.copy(scheduleMorningDigestHour = next / 60, scheduleMorningDigestMinute = next % 60)
                    }
                },
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(6 to 30, 7 to 0, 7 to 30, 8 to 0).forEach { (h, m) ->
                    val selected = settings.scheduleMorningDigestHour == h && settings.scheduleMorningDigestMinute == m
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onUpdateScheduleSettings {
                                it.copy(scheduleMorningDigestHour = h, scheduleMorningDigestMinute = m)
                            }
                        },
                        label = {
                            Text(
                                text = String.format(java.util.Locale.US, "%02d:%02d", h, m),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        shape = PillShape,
                    )
                }
            }
        }

        SettingsToggleRow(
            icon = Icons.Rounded.NotificationsActive,
            title = "Срочные замены на сегодня — сразу днём",
            subtitle = "Если сегодняшний урок изменился в учебное время, уведомить сразу, не дожидаясь сводки",
            isChecked = settings.scheduleImmediateSameDay,
            onCheckedChange = { v -> onUpdateScheduleSettings { it.copy(scheduleImmediateSameDay = v) } },
        )
    }

    if (showAddOrEditRuleDialog) {
        ReplacementIgnoreRuleDialog(
            initialRule = editingRule,
            availableSubjects = availableSubjects,
            onDismiss = {
                showAddOrEditRuleDialog = false
                editingRule = null
            },
            onSave = { newRule ->
                val clean = newRule.copy(subject = newRule.subject.trim().take(64))
                if (clean.subject.isNotBlank()) {
                    val prevSubject = editingRule?.subject
                    onUpdateScheduleSettings { prev ->
                        val withoutOld = prev.ignoredReplacementRules.filterNot {
                            it.subject.equals(clean.subject, ignoreCase = true) ||
                                (prevSubject != null && it.subject.equals(prevSubject, ignoreCase = true))
                        }
                        prev.copy(ignoredReplacementRules = withoutOld + clean)
                    }
                }
                showAddOrEditRuleDialog = false
                editingRule = null
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReplacementIgnoreRuleDialog(
    initialRule: SubjectReplacementIgnoreRule?,
    availableSubjects: List<String>,
    onDismiss: () -> Unit,
    onSave: (SubjectReplacementIgnoreRule) -> Unit,
) {
    var subjectText by remember(initialRule) { mutableStateOf(initialRule?.subject.orEmpty()) }
    var hideAllMentionsInUi by remember(initialRule) { mutableStateOf(initialRule?.hideAllMentionsInUi ?: true) }
    var ignoreTeacherReplace by remember(initialRule) { mutableStateOf(initialRule?.ignoreTeacherReplace ?: true) }
    var ignoreRoomChange by remember(initialRule) { mutableStateOf(initialRule?.ignoreRoomChange ?: false) }
    var ignoreSubjectReplace by remember(initialRule) { mutableStateOf(initialRule?.ignoreSubjectReplace ?: false) }
    var ignoreCanceled by remember(initialRule) { mutableStateOf(initialRule?.ignoreCanceled ?: false) }
    var ignoreAdded by remember(initialRule) { mutableStateOf(initialRule?.ignoreAdded ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialRule == null) "Исключение по уроку" else "Редактировать исключение",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = subjectText,
                    onValueChange = { subjectText = it.take(64) },
                    label = { Text("Название предмета") },
                    placeholder = { Text("Например: Информатика") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (availableSubjects.isNotEmpty()) {
                    Text(
                        text = "Быстрый выбор из предметов",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        availableSubjects.forEach { subj ->
                            FilterChip(
                                selected = subjectText.trim().equals(subj, ignoreCase = true),
                                onClick = { subjectText = subj },
                                label = { Text(subj, maxLines = 1, softWrap = false) },
                                shape = PillShape,
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Text(
                    text = "Что скрывать и игнорировать",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                RuleCheckboxRow(
                    label = "Полностью убрать упоминание замены в интерфейсе",
                    checked = hideAllMentionsInUi,
                    onCheckedChange = { hideAllMentionsInUi = it },
                )
                RuleCheckboxRow(
                    label = "Замена учителя",
                    checked = ignoreTeacherReplace,
                    onCheckedChange = { ignoreTeacherReplace = it },
                )
                RuleCheckboxRow(
                    label = "Кабинет",
                    checked = ignoreRoomChange,
                    onCheckedChange = { ignoreRoomChange = it },
                )
                RuleCheckboxRow(
                    label = "Замена предмета",
                    checked = ignoreSubjectReplace,
                    onCheckedChange = { ignoreSubjectReplace = it },
                )
                RuleCheckboxRow(
                    label = "Отмена",
                    checked = ignoreCanceled,
                    onCheckedChange = { ignoreCanceled = it },
                )
                RuleCheckboxRow(
                    label = "Добавление",
                    checked = ignoreAdded,
                    onCheckedChange = { ignoreAdded = it },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        SubjectReplacementIgnoreRule(
                            subject = subjectText.trim(),
                            hideAllMentionsInUi = hideAllMentionsInUi,
                            ignoreTeacherReplace = ignoreTeacherReplace,
                            ignoreRoomChange = ignoreRoomChange,
                            ignoreSubjectReplace = ignoreSubjectReplace,
                            ignoreCanceled = ignoreCanceled,
                            ignoreAdded = ignoreAdded,
                        ),
                    )
                },
                enabled = subjectText.isNotBlank(),
                shape = PillShape,
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = PillShape) {
                Text("Отмена")
            }
        },
    )
}

@Composable
private fun RuleCheckboxRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CollapsibleSmartGroupHeader(
    icon: ImageVector,
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsIconBadge(icon = icon, accent = expanded)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = if (expanded) "Свернуть" else "Развернуть",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CompactValueStepperRow(
    label: String,
    valueText: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Surface(
            shape = PillShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                IconButton(
                    onClick = onDecrement,
                    enabled = canDecrement,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Уменьшить",
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                IconButton(
                    onClick = onIncrement,
                    enabled = canIncrement,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Увеличить",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExternalAiTargetSelectorContent(
    settings: VibeAdvancedSettings,
    onUpdateSettings: ((VibeAdvancedSettings) -> VibeAdvancedSettings) -> Unit,
) {
    var customUrlDraft by remember(settings.customExternalAiUrl) {
        mutableStateOf(settings.customExternalAiUrl)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsIconBadge(icon = Icons.AutoMirrored.Rounded.OpenInNew)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Внешний ИИ для «Коллаж + JSON»",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Какой сайт открывать по кнопке в уведомлении после сборки коллажа",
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
                    onClick = {
                        onUpdateSettings { it.copy(preferredExternalAi = target) }
                    },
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
                onValueChange = { next ->
                    customUrlDraft = next
                    onUpdateSettings { it.copy(customExternalAiUrl = next.trim()) }
                },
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

@Preview(showBackground = true, widthDp = 412)
@Composable
private fun GpaTargetScoreCardPreview() {
    MeshExpressiveTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(modifier = Modifier.padding(16.dp)) {
                ExpressiveSegmentedCard(index = 2, count = 3) {
                    GpaTargetScoreContent(
                        gpaTargetScore = 4.65f,
                        onValueChange = {},
                        onScoreClick = {}
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 420)
@Composable
private fun GpaTargetScoreDialogPreview() {
    MeshExpressiveTheme(darkTheme = false, dynamicColor = false) {
        GpaTargetScoreDialog(
            initialScore = 4.65f,
            onConfirm = {},
            onDismiss = {}
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FullVibeCustomizationSection(
    settings: VibeAdvancedSettings,
    onUpdate: ((VibeAdvancedSettings) -> VibeAdvancedSettings) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var showImportDialog by remember { mutableStateOf(false) }
    var importCodeInput by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingsSectionHeader("Полная кастомизация VibeДневник")

        // 1. Вид расписания: Дорожная карта / Список
        ExpressiveSegmentedCard(index = 0, count = 7) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsIconBadge(icon = Icons.Rounded.Timeline)
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = "Вид расписания",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Дорожная карта с переменами или классический список",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val viewModeOptions = remember {
                listOf("ROADMAP" to "Дорожная карта", "LIST" to "Список")
            }
            val selectedViewMode = viewModeOptions.find { it.first == settings.scheduleViewMode } ?: viewModeOptions.first()
            ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                items = viewModeOptions,
                selectedItem = selectedViewMode,
                onItemSelected = { opt ->
                    onUpdate { it.copy(scheduleViewMode = opt.first) }
                },
                label = { it.second },
                showCheckmark = true,
                scrollable = false
            )
        }

        // 2. Акцентная палитра (6 цветных кружков)
        ExpressiveSegmentedCard(index = 1, count = 7) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsIconBadge(icon = Icons.Rounded.Palette)
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = "Акцентная палитра",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Перекрывает акцент поверх базовой темы",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val accentPresets = remember {
                listOf(
                    Triple("DEFAULT", "Авто", Color(0xFF6750A4)),
                    Triple("OCEAN", "Океан", Color(0xFF0284C7)),
                    Triple("EMERALD", "Изумруд", Color(0xFF059669)),
                    Triple("SUNSET", "Закат", Color(0xFFEA580C)),
                    Triple("BERRY", "Ягода", Color(0xFFDB2777)),
                    Triple("MONO", "Моно", Color(0xFF52525B)),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                accentPresets.forEach { (presetId, label, swatchColor) ->
                    val isSelected = settings.uiAccentPreset.equals(presetId, ignoreCase = true)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onUpdate { it.copy(uiAccentPreset = presetId) }
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .then(
                                    if (isSelected) {
                                        Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = label,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else if (presetId == "DEFAULT") {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = label,
                                    tint = Color.White.copy(alpha = 0.9f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 3. Скругление карточек (12..32 dp)
        ExpressiveSegmentedCard(index = 2, count = 7) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    SettingsIconBadge(icon = Icons.Rounded.RoundedCorner)
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Скругление карточек",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Радиус углов карточек расписания и главной",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${settings.uiCardCornerRadiusDp} dp",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Slider(
                value = settings.uiCardCornerRadiusDp.toFloat(),
                onValueChange = { raw ->
                    val nextDp = raw.roundToInt().coerceIn(12, 32)
                    if (nextDp != settings.uiCardCornerRadiusDp) {
                        onUpdate { it.copy(uiCardCornerRadiusDp = nextDp) }
                    }
                },
                valueRange = 12f..32f,
                steps = 19,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 4. Плотность интерфейса
        ExpressiveSegmentedCard(index = 3, count = 7) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsIconBadge(icon = Icons.Rounded.DensityMedium)
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = "Плотность интерфейса",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Отступы и воздух внутри карточек",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val densityOptions = remember {
                listOf(
                    "COMPACT" to "Компактно",
                    "STANDARD" to "Стандарт",
                    "COZY" to "Просторно"
                )
            }
            val selectedDensity = densityOptions.find { it.first == settings.uiDensityMode } ?: densityOptions[1]
            ru.mesh.expressive.ui.components.M3ConnectedButtonGroup(
                items = densityOptions,
                selectedItem = selectedDensity,
                onItemSelected = { opt ->
                    onUpdate { it.copy(uiDensityMode = opt.first) }
                },
                label = { it.second },
                showCheckmark = true,
                scrollable = false
            )
        }

        // 5. Интенсивность стекла / размытия (0..100%)
        ExpressiveSegmentedCard(index = 4, count = 7) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    SettingsIconBadge(icon = Icons.Rounded.BlurOn)
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Интенсивность стекла",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Прозрачность и глубина эффекта стекла",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = PillShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${settings.uiGlassBlurPercent}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Slider(
                value = settings.uiGlassBlurPercent.toFloat(),
                onValueChange = { raw ->
                    val nextPct = ((raw / 5f).roundToInt() * 5).coerceIn(0, 100)
                    if (nextPct != settings.uiGlassBlurPercent) {
                        onUpdate { it.copy(uiGlassBlurPercent = nextPct) }
                    }
                },
                valueRange = 0f..100f,
                steps = 19,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 6. Тумблер «Крупный следующий кабинет на Линии урока»
        ExpressiveSegmentedCard(index = 5, count = 7) {
            SettingsToggleRow(
                icon = Icons.Rounded.MeetingRoom,
                title = "Крупный следующий кабинет",
                subtitle = "Показывать большой бейдж следующего кабинета и замены на Линии урока",
                isChecked = settings.uiShowNextRoomHero,
                onCheckedChange = { enabled ->
                    onUpdate { it.copy(uiShowNextRoomHero = enabled) }
                }
            )
        }

        // 7. Пресеты тем в 1 тап + Экспорт/Импорт кода темы
        ExpressiveSegmentedCard(index = 6, count = 7) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsIconBadge(icon = Icons.Rounded.AutoAwesome)
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = "Пресеты тем и код темы",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Готовые стили в 1 тап и обмен настройками по коду",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemePresetShareCodec.presets.forEach { preset ->
                    val isSelected = preset.matches(settings)
                    val swatch = Color(preset.swatchColorHex)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onUpdate { preset.applyTo(it) }
                            Toast.makeText(
                                context,
                                "Применён пресет «${preset.title}»",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        label = {
                            Text(
                                text = preset.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val code = encodeThemeCode(settings)
                        clipboardManager.setText(AnnotatedString(code))
                        Toast.makeText(
                            context,
                            "Код темы скопирован в буфер",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Скопировать код темы",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        importCodeInput = clipboardManager.getText()?.text?.trim()
                            ?.takeIf { it.startsWith(ThemePresetShareCodec.PREFIX) }
                            .orEmpty()
                        importError = null
                        showImportDialog = true
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Импортировать код",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            icon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
            title = { Text("Импорт кода темы") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Вставьте код вида ${ThemePresetShareCodec.PREFIX}...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = importCodeInput,
                        onValueChange = {
                            importCodeInput = it
                            importError = null
                        },
                        placeholder = { Text("${ThemePresetShareCodec.PREFIX}...") },
                        singleLine = false,
                        maxLines = 3,
                        isError = importError != null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (importError != null) {
                        Text(
                            text = importError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val decoded = decodeThemeCode(importCodeInput, settings)
                        decoded.onSuccess { applied ->
                            onUpdate { applied }
                            showImportDialog = false
                            Toast.makeText(
                                context,
                                "Тема успешно импортирована",
                                Toast.LENGTH_SHORT
                            ).show()
                        }.onFailure { err ->
                            importError = err.message ?: "Неверный код темы"
                        }
                    }
                ) {
                    Text("Применить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}
