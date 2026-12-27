package ru.mesh.expressive

import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import kotlin.math.roundToInt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.components.liveBackdropSource
import ru.mesh.expressive.ui.components.liveDockBackdropBlur
import ru.mesh.expressive.ui.components.pullDownTopMenuFromHeader
import ru.mesh.expressive.ui.components.NavMenuEntry
import ru.mesh.expressive.ui.components.NavMenuSection
import ru.mesh.expressive.ui.components.TopPullMenuScrim
import ru.mesh.expressive.ui.components.TopPullNavigationMenu
import ru.mesh.expressive.ui.components.rememberTopPullMenuState
import androidx.compose.runtime.*
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.PrivacyMaskCategory
import ru.mesh.expressive.data.repository.MeshRepository
import ru.mesh.expressive.ui.components.privacyCategoryBlur
import ru.mesh.expressive.ui.components.TokenRefreshOverlay
import ru.mesh.expressive.ui.components.ReAuthDialog

import ru.mesh.expressive.ui.components.computeNextSchoolDayInfo
import ru.mesh.expressive.ui.components.expressiveBounceClick
import ru.mesh.expressive.ui.components.expressivePressMotion
import ru.mesh.expressive.ui.components.matchesNextSchoolDay
import ru.mesh.expressive.ui.components.rememberExpressiveHaptics
import ru.mesh.expressive.ui.components.rememberExpressiveMotion
import ru.mesh.expressive.ui.screens.*
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MainTab
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel

class MainActivity : ComponentActivity() {
    private var viewModelRef: MeshMainViewModel? = null
    private val showAutoMoskvenokQrState = mutableStateOf(false)
    private val showCdzStatsSheetState = mutableStateOf(false)
    @Volatile
    private var pendingClipboardCdzSubmit = false

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyQrLockScreenModeIfNeeded(intent)
        handleDeepLink(intent)
    }

    private fun applyQrLockScreenModeIfNeeded(intent: android.content.Intent?) {
        val fromQrTile = intent?.getBooleanExtra(
            ru.mesh.expressive.service.MoskvenokQrTileService.EXTRA_FROM_QR_TILE,
            false
        ) == true
        if (fromQrTile) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            } else {
                @Suppress("DEPRECATION")
                window.addFlags(
                    android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            trySubmitClipboardCdzIfPending()
        }
    }

    private fun trySubmitClipboardCdzIfPending() {
        if (!pendingClipboardCdzSubmit || !hasWindowFocus()) return
        pendingClipboardCdzSubmit = false
        val appCtx = applicationContext
        val lastItems = ru.mesh.expressive.service.CdzBackgroundSolveService.getLastExportedItems(appCtx)
        if (lastItems.isEmpty()) {
            android.widget.Toast.makeText(
                this,
                "Нет недавней выгрузки коллажа ЦДЗ. Сначала соберите коллаж.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
            return
        }
        val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val clipText = runCatching {
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
            } else {
                ""
            }
        }.getOrDefault("")
        if (clipText.isBlank()) {
            android.widget.Toast.makeText(
                this,
                "Буфер обмена пуст — скопируйте JSON-ответ от ИИ и нажмите снова.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
            return
        }
        val lastPrompt = ru.mesh.expressive.service.CdzBackgroundSolveService.lastExportedPrompt.value?.trim()
        if (!lastPrompt.isNullOrBlank() && clipText == lastPrompt) {
            android.widget.Toast.makeText(
                this,
                "В буфере всё ещё исходный промпт — скопируйте JSON-ответ от ИИ.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
            return
        }
        ru.mesh.expressive.service.CdzBackgroundSolveService.startSubmitPrefilledAnswers(
            context = appCtx,
            items = lastItems,
            rawAnswersText = clipText,
            isGiftsPack = lastItems.all { it.isGiftQuest },
        )
        android.widget.Toast.makeText(
            this,
            "Сдаю ответы из буфера (${lastItems.size} ЦДЗ)…",
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }

    private fun handleDeepLink(intent: android.content.Intent?) {
        if (intent?.action == ru.mesh.expressive.service.CdzBackgroundSolveService.ACTION_SUBMIT_CLIPBOARD_FROM_NOTIFICATION) {
            intent.action = null
            pendingClipboardCdzSubmit = true
            window?.decorView?.post { trySubmitClipboardCdzIfPending() }
            return
        }
        val vm = viewModelRef ?: return
        if (intent?.action == ru.mesh.expressive.service.CdzBackgroundSolveService.ACTION_OPEN_CDZ_STATS) {
            intent.action = null
            if (vm.isLoggedIn) {
                showCdzStatsSheetState.value = true
            }
            return
        }
        if (intent?.action == ru.mesh.expressive.util.MoskvenokQrScheduleStore.ACTION_OPEN_MOSKVENOK_QR) {
            intent.action = null
            if (vm.isLoggedIn) {
                showAutoMoskvenokQrState.value = true
            }
            return
        }
        if (intent?.action == ru.mesh.expressive.worker.CdzEveningPlannerWorker.ACTION_SOLVE_TOMORROW_CDZ) {
            intent.action = null
            if (vm.isLoggedIn) {
                vm.selectTab(MainTab.HOMEWORK)
                val tomorrowIso = intent.getStringExtra("tomorrow_iso")?.takeIf { it.isNotBlank() }
                    ?: java.time.LocalDate.now().plusDays(1).toString()
                val items = vm.homeworkList.value.ifEmpty { vm.sessionManager.cachedHomeworkList.orEmpty() }
                vm.openBatchCdzForDate(tomorrowIso, items)
            }
            return
        }
        val widgetTabName = intent?.getStringExtra(ru.mesh.expressive.ui.widgets.WidgetExtras.EXTRA_TARGET_TAB)
        if (!widgetTabName.isNullOrBlank()) {
            intent.removeExtra(ru.mesh.expressive.ui.widgets.WidgetExtras.EXTRA_TARGET_TAB)
            runCatching { MainTab.valueOf(widgetTabName) }.getOrNull()?.let { tab ->
                if (tab != MainTab.AUTH && vm.isLoggedIn) {
                    vm.selectTab(tab)
                }
            }
        }
        val pushTabName = intent?.getStringExtra("open_tab")
        val pushMarkId = intent?.getLongExtra(ru.mesh.expressive.util.MarksNotificationManager.EXTRA_DEEP_LINK_MARK_ID, 0L)?.takeIf { it > 0L }
        val pushSubj = intent?.getStringExtra(ru.mesh.expressive.util.MarksNotificationManager.EXTRA_DEEP_LINK_SUBJECT)
        val pushDate = intent?.getStringExtra(ru.mesh.expressive.util.MarksNotificationManager.EXTRA_DEEP_LINK_MARK_DATE)
        if (!pushTabName.isNullOrBlank() || pushMarkId != null) {
            intent.removeExtra("open_tab")
            intent.removeExtra(ru.mesh.expressive.util.MarksNotificationManager.EXTRA_DEEP_LINK_MARK_ID)
            intent.removeExtra(ru.mesh.expressive.util.MarksNotificationManager.EXTRA_DEEP_LINK_SUBJECT)
            intent.removeExtra(ru.mesh.expressive.util.MarksNotificationManager.EXTRA_DEEP_LINK_MARK_DATE)
            if (vm.isLoggedIn) {
                if (pushMarkId != null || (!pushSubj.isNullOrBlank() && pushTabName == "MARKS")) {
                    vm.openMarkDeepLink(pushMarkId, pushSubj, pushDate)
                } else if (!pushTabName.isNullOrBlank()) {
                    runCatching { MainTab.valueOf(pushTabName) }.getOrNull()?.let { tab ->
                        if (tab != MainTab.AUTH) vm.selectTab(tab)
                    }
                }
            }
        }
        val uri = intent?.data ?: return
        if (uri.scheme == "dnevnik-mes" && uri.host == "open") {
            intent.data = null
            val tabName = uri.getQueryParameter("tab")
            val targetTab = tabName?.let { runCatching { MainTab.valueOf(it) }.getOrNull() }
            if (targetTab != null && targetTab != MainTab.AUTH && vm.isLoggedIn) {
                vm.selectTab(targetTab)
            }
            return
        }
        if (uri.scheme == "dnevnik-mes" || uri.scheme == "dnevnik-myschool" || uri.scheme == "diary-po" || uri.scheme == "gosuslugi-school") {
            intent.data = null
            vm.handleAuthDeepLink(uri)
        }
    }

    override fun onProvideAssistContent(outContent: android.app.assist.AssistContent) {
        super.onProvideAssistContent(outContent)
        val vm = viewModelRef ?: return
        val currentTab = vm.currentTab.value
        val activeTestUrl = vm.activeTestExecutionUrl.value
        val region = vm.sessionManager.getActiveRegion()

        val continuityWebUri = resolveContinuityWebUri(
            currentTab = currentTab,
            activeTestUrl = activeTestUrl,
            region = region
        )
        if (continuityWebUri != null) {
            outContent.webUri = continuityWebUri
            outContent.sessionTransferUri = continuityWebUri
        }
        if (currentTab != MainTab.AUTH) {
            val appUri = android.net.Uri.Builder()
                .scheme("dnevnik-mes")
                .authority("open")
                .appendQueryParameter("tab", currentTab.name)
                .build()
            outContent.setIntent(
                android.content.Intent(android.content.Intent.ACTION_VIEW, appUri).apply {
                    `package` = packageName
                }
            )
        }
    }

    private fun resolveContinuityWebUri(
        currentTab: MainTab,
        activeTestUrl: String?,
        region: ru.mesh.expressive.data.remote.RegionConfig
    ): android.net.Uri? {
        if (!activeTestUrl.isNullOrBlank() && activeTestUrl.startsWith("https://")) {
            val parsed = android.net.Uri.parse(activeTestUrl)
            // Не включаем параметры с токенами при передаче ссылки в систему
            val hasSensitiveParam = parsed.queryParameterNames.any {
                it.contains("token", ignoreCase = true) || it.contains("secret", ignoreCase = true)
            }
            if (!hasSensitiveParam) return parsed
            return parsed.buildUpon().clearQuery().build()
        }
        val base = region.apiBaseUrl.trimEnd('/')
        val path = when (currentTab) {
            MainTab.DASHBOARD -> if (region.isMoscowRegion && !region.isCollege) "/diary/home" else "/"
            MainTab.SCHEDULE -> if (region.isMoscowRegion && !region.isCollege) "/diary/schedules/schedule" else "/"
            MainTab.HOMEWORK -> if (region.isMoscowRegion && !region.isCollege) "/diary/homework" else "/"
            MainTab.MARKS -> if (region.isMoscowRegion && !region.isCollege) "/diary/marks" else "/"
            MainTab.ATTENDANCE -> if (region.isMoscowRegion && !region.isCollege) "/diary/attendance" else "/"
            MainTab.MEALS, MainTab.MOSKVENOK -> if (region.isMoscowRegion && !region.isCollege) "/diary/meals" else "/"
            MainTab.PORTFOLIO, MainTab.EXAMS -> if (region.isMoscowRegion && !region.isCollege) "/diary/portfolio" else "/"
            MainTab.RATING, MainTab.TOURNAMENTS, MainTab.CLASSMATES -> if (region.isMoscowRegion && !region.isCollege) "/diary/rating" else "/"
            MainTab.GIFTS -> if (region.isMoscowRegion && !region.isCollege) "/diary/rewards" else "/"
            MainTab.CIRCLES, MainTab.SOFT_SKILLS, MainTab.WORKBOOK, MainTab.SCHOOL_MAP, MainTab.FRIEND_SCHEDULE, MainTab.GRADEBOOK, MainTab.STUDENT_CARD, MainTab.EVENTS_FEED ->
                if (region.isMoscowRegion && !region.isCollege) "/diary/home" else "/"
            MainTab.SETTINGS, MainTab.AUTH -> return null
        }
        return android.net.Uri.parse("$base$path")
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyQrLockScreenModeIfNeeded(intent)
        enableEdgeToEdge()
        ru.mesh.expressive.data.local.VibeAdvancedSettingsStore.load(applicationContext)
        ru.mesh.expressive.data.local.MarkSpoilerStore.load(applicationContext)
        ru.mesh.expressive.data.local.FriendScheduleStore.load(applicationContext)
        ru.mesh.expressive.data.local.MarkBadgeStyleStore.load(applicationContext)
        ru.mesh.expressive.data.local.UiMotionStyleStore.load(applicationContext)
        ru.mesh.expressive.data.local.VisualCustomizationStore.load(applicationContext)

        if (ru.mesh.expressive.worker.CdzEveningPlannerWorker.isEnabled(this)) {
            ru.mesh.expressive.worker.CdzEveningPlannerWorker.schedule(
                context = this,
                enabled = true,
                hourOfDay = ru.mesh.expressive.worker.CdzEveningPlannerWorker.getScheduledHour(this),
                minute = ru.mesh.expressive.worker.CdzEveningPlannerWorker.getScheduledMinute(this),
            )
        }

        val sessionManager = SessionManager(applicationContext)
        if (sessionManager.isLoggedIn && sessionManager.marksNotifyEnabled) {
            runCatching {
                ru.mesh.expressive.util.MarksNotificationManager.ensureChannels(applicationContext)
                ru.mesh.expressive.util.ScheduleChangeNotificationHelper.ensureChannel(applicationContext)
                ru.mesh.expressive.util.MarksNotificationManager.schedulePeriodicSync(applicationContext, sessionManager)
            }
        }
        val repository = MeshRepository(sessionManager)

        val imageHttpClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                if (req.url.isHttps && ru.mesh.expressive.data.remote.RegionRegistry.isKnownSchoolHost(host)) {
                    val builder = req.newBuilder()
                    val token = sessionManager.authToken
                    if (!token.isNullOrBlank()) {
                        val bearer = if (token.startsWith("Bearer ", ignoreCase = true)) token else "Bearer $token"
                        val raw = token.removePrefix("Bearer ").removePrefix("bearer ").trim()
                        if (req.header("Authorization") == null) builder.addHeader("Authorization", bearer)
                        if (req.header("Auth-Token") == null) builder.addHeader("Auth-Token", raw)
                    }
                    val profId = sessionManager.profileId
                    if (profId.isNotBlank() && req.header("Profile-Id") == null) {
                        builder.addHeader("Profile-Id", profId)
                    }
                    val activeSub = sessionManager.getActiveRegion().mesSubsystem.ifBlank { "familymp" }
                    if (req.header("x-mes-subsystem") == null) {
                        builder.addHeader("x-mes-subsystem", activeSub)
                    }
                    chain.proceed(builder.build())
                } else {
                    chain.proceed(req)
                }
            }
            .build()

        val imageLoader = coil.ImageLoader.Builder(this)
            .okHttpClient(imageHttpClient)
            .components {
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    add(coil.decode.ImageDecoderDecoder.Factory())
                } else {
                    add(coil.decode.GifDecoder.Factory())
                }
            }
            .memoryCache {
                coil.memory.MemoryCache.Builder(this)
                    .maxSizePercent(0.35)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(100L * 1024 * 1024)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(false)
            .build()
        coil.Coil.setImageLoader(imageLoader)

        setContent {
            var isMonetEnabled by remember { mutableStateOf(sessionManager.isMonetEnabled) }
            val mainViewModel: MeshMainViewModel = viewModel(
                factory = MeshMainViewModel.Factory(repository, sessionManager)
            )
            viewModelRef = mainViewModel
            LaunchedEffect(Unit) {
                handleDeepLink(intent)
            }

            val themeMode by mainViewModel.themeMode.collectAsState()
            val isAmoledDark by mainViewModel.isAmoledDark.collectAsState()
            val isSystemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val useDarkTheme = when (themeMode) {
                "DARK" -> true
                "LIGHT" -> false
                else -> isSystemDark
            }

            val enableSpringPhysics by mainViewModel.enableSpringPhysics.collectAsState()
            val hapticFeedbackEnabled by mainViewModel.hapticFeedbackEnabled.collectAsState()
            val privacyMode by mainViewModel.privacyMode.collectAsState()
            var showPrivacyModeSheet by remember { mutableStateOf(false) }
            val accentPresetId by mainViewModel.accentPresetId.collectAsState()
            val customAccentArgb by mainViewModel.customAccentArgb.collectAsState()
            val wallpaperAccentArgb by mainViewModel.wallpaperAccentArgb.collectAsState()
            val wallpaperPath by mainViewModel.wallpaperPath.collectAsState()
            val wallpaperDim by mainViewModel.wallpaperDim.collectAsState()
            val wallpaperBlur by mainViewModel.wallpaperBlur.collectAsState()
            val liquidGlassEnabled by mainViewModel.liquidGlassEnabled.collectAsState()
            val isTranslucentCards by mainViewModel.isTranslucentCards.collectAsState()
            val cardOpacity by mainViewModel.cardOpacity.collectAsState()
            val cardCornerScale by mainViewModel.cardCornerScale.collectAsState()
            val appFontId by mainViewModel.appFontId.collectAsState()
            val appFontScale by mainViewModel.appFontScale.collectAsState()
            val appFontWeightDelta by mainViewModel.appFontWeightDelta.collectAsState()
            var rootBoxSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            val liveBackdropBlurState = ru.mesh.expressive.ui.components.rememberLiveBackdropBlurState(wallpaperBlur)

            val activityLifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
            DisposableEffect(activityLifecycleOwner, mainViewModel) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    when (event) {
                        androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                            mainViewModel.setForegroundLiveAutoRefreshActive(true)
                            if (sessionManager.isLoggedIn && sessionManager.marksNotifyEnabled) {
                                runCatching {
                                    ru.mesh.expressive.util.MarksNotificationManager.schedulePeriodicSync(
                                        applicationContext,
                                        sessionManager
                                    )
                                }
                            }
                        }
                        androidx.lifecycle.Lifecycle.Event.ON_PAUSE ->
                            mainViewModel.setForegroundLiveAutoRefreshActive(false)
                        else -> Unit
                    }
                }
                activityLifecycleOwner.lifecycle.addObserver(observer)
                if (activityLifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                    mainViewModel.setForegroundLiveAutoRefreshActive(true)
                }
                onDispose {
                    activityLifecycleOwner.lifecycle.removeObserver(observer)
                    mainViewModel.setForegroundLiveAutoRefreshActive(false)
                }
            }

            val rootVisualCfg by ru.mesh.expressive.data.local.VisualCustomizationStore.state.collectAsState()
            val effectiveAmoledDark = isAmoledDark || (
                rootVisualCfg.autoNightAmoledEnabled &&
                    ru.mesh.expressive.data.local.VisualCustomizationMath.isNightAmoledWindow()
                )
            ru.mesh.expressive.ui.components.ThemeRevealHost {
                MeshExpressiveTheme(
                    darkTheme = useDarkTheme,
                    dynamicColor = isMonetEnabled,
                    amoledDark = effectiveAmoledDark,
                    accentId = accentPresetId,
                    customAccentArgb = customAccentArgb,
                    wallpaperAccentArgb = wallpaperAccentArgb,
                    translucentCards = isTranslucentCards || liquidGlassEnabled,
                    cardAlpha = if (liquidGlassEnabled) cardOpacity.coerceAtMost(0.42f) else cardOpacity,
                    hasWallpaper = !wallpaperPath.isNullOrBlank(),
                    cornerScale = cardCornerScale,
                    fontId = appFontId,
                    fontScale = appFontScale,
                    fontWeightDelta = appFontWeightDelta
                ) {
                    val blurredWallpaperState = ru.mesh.expressive.ui.components.rememberBlurredWallpaperState(
                        wallpaperPath = wallpaperPath,
                        dimAlpha = wallpaperDim,
                        blurRadius = wallpaperBlur,
                        isDarkTheme = useDarkTheme,
                        targetWidthPx = rootBoxSize.width,
                        targetHeightPx = rootBoxSize.height,
                        liquidGlass = liquidGlassEnabled,
                        ambientPrimaryColor = MaterialTheme.colorScheme.primary,
                        ambientTertiaryColor = MaterialTheme.colorScheme.tertiary
                    )
                    CompositionLocalProvider(
                        ru.mesh.expressive.ui.components.LocalSpringPhysicsEnabled provides enableSpringPhysics,
                        ru.mesh.expressive.ui.components.LocalHapticFeedbackEnabled provides hapticFeedbackEnabled,
                        ru.mesh.expressive.ui.components.LocalBlurredWallpaper provides blurredWallpaperState,
                        ru.mesh.expressive.ui.components.LocalLiveBackdropBlur provides liveBackdropBlurState,
                        ru.mesh.expressive.ui.components.LocalGlassEnabled provides (isTranslucentCards || liquidGlassEnabled),
                        ru.mesh.expressive.ui.components.LocalGlassCardAlpha provides cardOpacity,
                        ru.mesh.expressive.ui.components.LocalGlassDarkTheme provides useDarkTheme,
                        ru.mesh.expressive.ui.components.LocalLiquidGlassEnabled provides liquidGlassEnabled,
                        ru.mesh.expressive.ui.components.LocalOnToggleLiquidGlass provides { mainViewModel.toggleLiquidGlass(it) },
                        ru.mesh.expressive.ui.components.LocalPrivacyMode provides privacyMode,
                        ru.mesh.expressive.ui.components.LocalOpenPrivacyModeSheet provides { showPrivacyModeSheet = true }
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background
                        ) {
                            ru.mesh.expressive.ui.components.GlobalTouchFxWrapper(
                                tapEffect = rootVisualCfg.tapEffect,
                                fingerTrailEnabled = rootVisualCfg.fingerTrailEnabled,
                                edgeGlow = rootVisualCfg.edgeGlow
                            ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { rootBoxSize = it }
                            ) {
                                if (!wallpaperPath.isNullOrBlank()) {
                                    ru.mesh.expressive.ui.components.WallpaperBackground(
                                        wallpaperPath = wallpaperPath,
                                        dimAlpha = wallpaperDim,
                                        blurRadius = wallpaperBlur,
                                        isDarkTheme = useDarkTheme
                                    )
                                }
                                MeshMainApp(
                                    viewModel = mainViewModel,
                                    isMonetEnabled = isMonetEnabled,
                                    onToggleMonet = {
                                        isMonetEnabled = it
                                        sessionManager.isMonetEnabled = it
                                    },
                                    showAutoMoskvenokQrState = showAutoMoskvenokQrState,
                                    showCdzStatsSheetState = showCdzStatsSheetState,
                                )
                                ru.mesh.expressive.ui.components.PrivacyModeBottomSheet(
                                    visible = showPrivacyModeSheet,
                                    config = privacyMode,
                                    onDismiss = { showPrivacyModeSheet = false },
                                    onSetEnabled = { mainViewModel.setPrivacyModeEnabled(it) },
                                    onToggleCategory = { category, hidden -> mainViewModel.setPrivacyCategory(category, hidden) },
                                    onSelectPreset = { preset -> mainViewModel.applyPrivacyPreset(preset) }
                                )
                            }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MeshMainApp(
    viewModel: MeshMainViewModel,
    isMonetEnabled: Boolean,
    onToggleMonet: (Boolean) -> Unit,
    showAutoMoskvenokQrState: MutableState<Boolean> = remember { mutableStateOf(false) },
    showCdzStatsSheetState: MutableState<Boolean> = remember { mutableStateOf(false) }
) {
    var showAutoMoskvenokQr by showAutoMoskvenokQrState
    var showCdzStatsSheet by showCdzStatsSheetState
    val currentTab by viewModel.currentTab.collectAsState()
    val isGiftSendActive by viewModel.isGiftSendActive.collectAsState()
    val calculatorSubject by viewModel.calculatorSubject.collectAsState()
    val isCalculatorActive = calculatorSubject != null
    val hasModalScreen = isCalculatorActive || isGiftSendActive
    val showOnboardingGuide by viewModel.showOnboardingGuide.collectAsState()
    val isTokenRefreshing by viewModel.isTokenRefreshing.collectAsState()
    val isTokenRefreshOverlayDismissed by viewModel.isTokenRefreshOverlayDismissed.collectAsState()
    val showReAuthDialog by viewModel.showReAuthDialog.collectAsState()
    val isAutoUpdatesEnabled by viewModel.isAutoUpdatesEnabled.collectAsState()
    val availableUpdate by viewModel.availableUpdate.collectAsState()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val canNavigateBack by viewModel.canNavigateBack.collectAsState()
    val previousTab by viewModel.previousTab.collectAsState()
    val predictiveBackAnim = remember { Animatable(0f) }
    val commitBackAnim = remember { Animatable(0f) }
    val predictiveBackProgress = predictiveBackAnim.value
    val commitBackProgress = commitBackAnim.value
    var predictiveBackEdge by remember { mutableIntStateOf(0) }
    var predictiveBackDyPx by remember { mutableFloatStateOf(0f) }
    var isBackCompleting by remember { mutableStateOf(false) }
    var frozenPrevTab by remember { mutableStateOf<MainTab?>(null) }
    val density = LocalDensity.current

    val dockTabs by viewModel.dockTabs.collectAsState()
    val dockStyle by viewModel.dockStyle.collectAsState()
    val dockRightAction by viewModel.dockRightAction.collectAsState()
    val searchPlacement by viewModel.searchPlacement.collectAsState()
    val eventsFeedPlacement by viewModel.eventsFeedPlacement.collectAsState()
    val hasUnreadEvents by viewModel.hasUnreadEvents.collectAsState()
    val drawerVisibleTabs by viewModel.drawerVisibleTabs.collectAsState()
    val menuStyle by viewModel.menuStyle.collectAsState()
    val isTopMenu = menuStyle != "OLD"
    val topMenuState = rememberTopPullMenuState()
    LaunchedEffect(isTopMenu) {
        if (!isTopMenu && topMenuState.isVisible) {
            topMenuState.close()
        }
        if (isTopMenu && drawerState.isOpen) {
            drawerState.close()
        }
    }
    val isCollegeRegion by viewModel.isCollegeRegion.collectAsState()
    val dashboardBlocks by viewModel.dashboardBlocks.collectAsState()
    val isDashboardLayoutModified by viewModel.isDashboardLayoutModified.collectAsState()
    val haptic = LocalHapticFeedback.current
    val expressiveMotion = rememberExpressiveMotion()
    val expressiveHaptics = rememberExpressiveHaptics()
    var showTopMenuContextMenu by remember { mutableStateOf(false) }
    var showDockMenuContextMenu by remember { mutableStateOf(false) }
    var showDockTabsDialog by remember { mutableStateOf(false) }
    var showDrawerVisibilityDialog by remember { mutableStateOf(false) }
    val isDashboardEditMode by viewModel.isDashboardEditMode.collectAsState()
    var isSearchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val initialDockIndex = remember(dockTabs) {
        val savedTabStr = viewModel.sessionManager.startTab
        val savedTab = try { MainTab.valueOf(savedTabStr) } catch (_: Exception) { MainTab.DASHBOARD }
        val idx = dockTabs.indexOf(savedTab)
        if (idx >= 0) idx else 0
    }.coerceIn(0, (dockTabs.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = initialDockIndex,
        pageCount = { dockTabs.size }
    )

    androidx.activity.compose.BackHandler(enabled = isSearchOpen) {
        isSearchOpen = false
        searchQuery = ""
    }

    androidx.activity.compose.PredictiveBackHandler(
        enabled = !isDashboardEditMode && (drawerState.isOpen || topMenuState.isVisible || isGiftSendActive || isCalculatorActive || canNavigateBack)
    ) { progressFlow ->
        var startTouchY: Float? = null
        var committed = false
        isBackCompleting = false
        commitBackAnim.snapTo(0f)
        try {
            progressFlow.collect { backEvent ->
                if (startTouchY == null) startTouchY = backEvent.touchY
                predictiveBackAnim.snapTo(backEvent.progress)
                predictiveBackEdge = backEvent.swipeEdge
                predictiveBackDyPx = backEvent.touchY - (startTouchY ?: backEvent.touchY)
            }
            if (topMenuState.isVisible) {
                isBackCompleting = false
                predictiveBackAnim.snapTo(0f)
                commitBackAnim.snapTo(0f)
                predictiveBackDyPx = 0f
                coroutineScope.launch { topMenuState.close() }
            } else if (drawerState.isOpen) {
                isBackCompleting = false
                predictiveBackAnim.snapTo(0f)
                commitBackAnim.snapTo(0f)
                predictiveBackDyPx = 0f
                coroutineScope.launch { drawerState.close() }
            } else {
                committed = true
                isBackCompleting = true
                frozenPrevTab = previousTab
                commitBackAnim.snapTo(0f)
                commitBackAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = ru.mesh.expressive.ui.components.PredictiveBackPhysics.SPRING_DAMPING,
                        stiffness = ru.mesh.expressive.ui.components.PredictiveBackPhysics.SPRING_STIFFNESS
                    )
                )
                val destTab = frozenPrevTab ?: previousTab
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    when {
                        isCalculatorActive -> viewModel.closeMarkCalculator()
                        isGiftSendActive -> viewModel.closeGiftSend()
                        else -> {
                            val destIdx = destTab?.let { dockTabs.indexOf(it) } ?: -1
                            if (destIdx >= 0 && pagerState.currentPage != destIdx) {
                                runCatching { pagerState.scrollToPage(destIdx) }
                            }
                            viewModel.navigateBack()
                        }
                    }
                    repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                    isBackCompleting = false
                    frozenPrevTab = null
                    predictiveBackAnim.snapTo(0f)
                    commitBackAnim.snapTo(0f)
                    predictiveBackDyPx = 0f
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (committed) {
                coroutineScope.launch {
                    isBackCompleting = false
                    frozenPrevTab = null
                    predictiveBackAnim.snapTo(0f)
                    commitBackAnim.snapTo(0f)
                    predictiveBackDyPx = 0f
                }
            } else {
                isBackCompleting = false
                frozenPrevTab = null
                coroutineScope.launch {
                    commitBackAnim.snapTo(0f)
                    predictiveBackAnim.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = ru.mesh.expressive.ui.components.PredictiveBackPhysics.SPRING_DAMPING,
                            stiffness = ru.mesh.expressive.ui.components.PredictiveBackPhysics.SPRING_STIFFNESS
                        )
                    )
                    predictiveBackDyPx = 0f
                }
            }
            throw e
        }
    }
    val profile by viewModel.studentProfile.collectAsState()
    val activeGpa by viewModel.activeGpa.collectAsState()
    val scheduleTodayForWidget by viewModel.scheduleToday.collectAsState()
    val scheduleTomorrowForWidget by viewModel.scheduleTomorrow.collectAsState()
    val weekScheduleForWidget by viewModel.weekSchedule.collectAsState()
    val subjectSummariesForWidget by viewModel.subjectSummaries.collectAsState()
    val homeworkListForWidget by viewModel.homeworkList.collectAsState()
    val mealsBalanceForWidget by viewModel.mealsBalance.collectAsState()
    val upcomingVacationForWidget by viewModel.upcomingVacation.collectAsState()
    val view = LocalView.current
    val context = LocalContext.current

    LaunchedEffect(
        scheduleTodayForWidget,
        scheduleTomorrowForWidget,
        weekScheduleForWidget,
        subjectSummariesForWidget,
        homeworkListForWidget,
        mealsBalanceForWidget,
        upcomingVacationForWidget,
        activeGpa,
    ) {
        if (!viewModel.isLoggedIn) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val appCtx = context.applicationContext
                val compactLesson = ru.mesh.expressive.widget.NextLessonCompactWidgetProvider.computeCompactSnapshot(
                    todayLessons = scheduleTodayForWidget,
                    tomorrowLessons = scheduleTomorrowForWidget,
                    weekSchedule = weekScheduleForWidget,
                )
                val gpaStr = if (activeGpa > 0.0) {
                    String.format(java.util.Locale.US, "%.2f", activeGpa)
                } else {
                    "—"
                }
                val hotPoints = ru.mesh.expressive.feature.marks.GradeRescueAndPointsHelper.collectHotPointMarks(
                    subjects = subjectSummariesForWidget,
                    urgentWithinDays = ru.mesh.expressive.data.local.VibeAdvancedSettingsStore.current(appCtx).hotPointsDaysBefore,
                )
                val hotPointsText = if (hotPoints.isNotEmpty()) "Точек: ${hotPoints.size}" else "Долгов нет"
                val nextDay = computeNextSchoolDayInfo()
                val nextDayHw = homeworkListForWidget.filter { it.matchesNextSchoolDay(nextDay) }
                val pendingHwCount = nextDayHw.count { !it.isDone }
                val cdzCount = nextDayHw.count { !it.isDone && (it.hasDigitalTest || it.testMaterials.isNotEmpty()) }
                val hwSummary = when {
                    pendingHwCount == 0 && cdzCount == 0 -> "Всё готово"
                    cdzCount > 0 -> "ДЗ: $pendingHwCount · ЦДЗ: $cdzCount"
                    else -> "ДЗ: $pendingHwCount"
                }
                val todayIso = java.time.LocalDate.now().toString()
                val history = ru.mesh.expressive.util.MealsCycleStore.loadHistory(appCtx)
                val todayMenu = history[todayIso]
                val dishes = buildList {
                    todayMenu?.breakfast?.take(2)?.let { addAll(it) }
                    todayMenu?.lunch?.take(2)?.let { addAll(it) }
                }.filter { it.isNotBlank() }.distinct()
                val mealSummary = when {
                    dishes.isNotEmpty() -> dishes.joinToString(", ")
                    mealsBalanceForWidget.clientBalanceRub > 0.0 -> String.format(
                        java.util.Locale.US,
                        "Баланс карты: %.0f ₽",
                        mealsBalanceForWidget.clientBalanceRub,
                    )
                    else -> ""
                }
                val vac = upcomingVacationForWidget
                val holidaysTitle = vac?.title?.ifBlank { "Каникулы" } ?: "Каникулы"
                val vacDays = vac?.daysUntilStart ?: 0
                val holidaysBadge = when {
                    vac == null -> "нет данных"
                    vac.isCurrent -> "идут сейчас!"
                    vacDays > 0 -> "$vacDays дн."
                    else -> "скоро"
                }
                ru.mesh.expressive.widget.CustomDashboardWidgetProvider.updateSnapshot(
                    context = appCtx,
                    nextLessonTitle = compactLesson.subject,
                    nextLessonSubtitle = compactLesson.roomText,
                    nextLessonBadge = compactLesson.countdownText,
                    gpaText = gpaStr,
                    hotPointsText = hotPointsText,
                    hotPointsCount = hotPoints.size,
                    homeworkSummary = hwSummary,
                    homeworkSubtitle = nextDay.dayTitle.replaceFirstChar { it.uppercase() },
                    todayMealSummary = mealSummary,
                    holidaysTitle = holidaysTitle,
                    holidaysBadge = holidaysBadge,
                )
            }
        }
    }

    val isMoscowRegion = remember(currentTab) {
        viewModel.sessionManager.getActiveRegion().isMoscowRegion
    }
    var checkedAutoMoskvenokOnOpen by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel.isLoggedIn, currentTab, isMoscowRegion) {
        if (!checkedAutoMoskvenokOnOpen && viewModel.isLoggedIn && currentTab != MainTab.AUTH) {
            checkedAutoMoskvenokOnOpen = true
            if (isMoscowRegion) {
                val qrConfig = ru.mesh.expressive.util.MoskvenokQrScheduleStore.load(context)
                if (qrConfig.autoRefreshOnAppOpen) {
                    viewModel.loadMoskvenok(forceRefresh = true, qrOnly = true)
                }
                if (ru.mesh.expressive.util.MoskvenokQrScheduleStore.shouldAutoOpenNow(context)) {
                    showAutoMoskvenokQr = true
                }
            }
        }
    }

    var isDockClickAnimating by remember { mutableStateOf(false) }

    val navigateToTab: (MainTab) -> Unit = { tab ->
        isSearchOpen = false
        searchQuery = ""
        showAutoMoskvenokQr = false
        showCdzStatsSheet = false
        showTopMenuContextMenu = false
        showDockMenuContextMenu = false
        if (topMenuState.isVisible) {
            coroutineScope.launch { topMenuState.close() }
        }
        if (drawerState.isOpen) {
            coroutineScope.launch { drawerState.close() }
        }
        val wasInDock = viewModel.currentTab.value in dockTabs
        viewModel.selectTab(tab)
        if (wasInDock && viewModel.currentTab.value == tab) {
            val targetIndex = dockTabs.indexOf(tab)
            if (targetIndex >= 0 && pagerState.currentPage != targetIndex) {
                coroutineScope.launch {
                    isDockClickAnimating = true
                    try {
                        pagerState.scrollToPage(targetIndex)
                    } finally {
                        isDockClickAnimating = false
                    }
                }
            }
        }
    }

    // Sync pager when currentTab changes (e.g. from Settings/secondary screen, drawer, or external navigation)
    LaunchedEffect(currentTab, dockTabs) {
        val targetIndex = dockTabs.indexOf(currentTab)
        if (targetIndex >= 0 && pagerState.currentPage != targetIndex) {
            isDockClickAnimating = true
            try {
                pagerState.scrollToPage(targetIndex)
            } finally {
                isDockClickAnimating = false
            }
        }
    }

    // Real-time zero-lag sync only when user actively swipes between dock tabs
    LaunchedEffect(pagerState, dockTabs) {
        var sawUserSwipe = false
        snapshotFlow { Triple(pagerState.isScrollInProgress, pagerState.settledPage, pagerState.currentPage) }
            .collect { (inProgress, settled, _) ->
                if (isDockClickAnimating || isBackCompleting) {
                    sawUserSwipe = false
                    return@collect
                }
                if (inProgress) {
                    sawUserSwipe = true
                } else if (sawUserSwipe) {
                    sawUserSwipe = false
                    if (settled in dockTabs.indices) {
                        val targetTab = dockTabs[settled]
                        if (viewModel.currentTab.value in dockTabs && viewModel.currentTab.value != targetTab) {
                            viewModel.selectTab(targetTab)
                        }
                    }
                }
            }
    }

    data class DrawerEntry(
        val tab: MainTab,
        val label: String,
        val icon: ImageVector
    )

    val schoolServices = remember {
        listOf(
            DrawerEntry(MainTab.MEALS, "Завтрак и обед", Icons.Rounded.Restaurant),
            DrawerEntry(MainTab.MOSKVENOK, "Карта «Москвёнок»", Icons.Rounded.CreditCard),
            DrawerEntry(MainTab.SCHOOL_MAP, "Карта школы", Icons.Rounded.Map),
            DrawerEntry(MainTab.FRIEND_SCHEDULE, "Расписание друга", Icons.Rounded.Groups),
            DrawerEntry(MainTab.ATTENDANCE, "Посещаемость и ЕМИАС", Icons.Rounded.CheckCircle),
            DrawerEntry(MainTab.CLASSMATES, "Мой класс", Icons.Rounded.Groups),
            DrawerEntry(MainTab.CIRCLES, "Кружки и секции", Icons.Rounded.Explore),
            DrawerEntry(MainTab.SOFT_SKILLS, "Учебные навыки", Icons.Rounded.Psychology),
            DrawerEntry(MainTab.WORKBOOK, "Электронная тетрадь", Icons.Rounded.AutoStories),
            DrawerEntry(MainTab.EVENTS_FEED, "Лента событий", Icons.Rounded.Notifications)
        )
    }

    val collegeServices = remember {
        listOf(
            DrawerEntry(MainTab.STUDENT_CARD, "Студенческий билет", Icons.Rounded.Badge),
            DrawerEntry(MainTab.GRADEBOOK, "Зачетная книжка", Icons.AutoMirrored.Rounded.MenuBook)
        )
    }

    val achievementServices = remember {
        listOf(
            DrawerEntry(MainTab.PORTFOLIO, "Портфолио и Экзамены", Icons.Rounded.MilitaryTech),
            DrawerEntry(MainTab.GIFTS, "Подарки и Звёзды", Icons.Rounded.CardGiftcard),
            DrawerEntry(MainTab.TOURNAMENTS, "Звёздные турниры", Icons.Rounded.EmojiEvents),
            DrawerEntry(MainTab.RATING, "Рейтинг успеваемости", Icons.Rounded.EmojiEvents)
        )
    }

    val systemServices = remember(viewModel.isLoggedIn) {
        listOf(
            DrawerEntry(MainTab.SETTINGS, "Настройки", Icons.Rounded.Settings),
            DrawerEntry(MainTab.AUTH, if (viewModel.isLoggedIn) "Сменить аккаунт" else "Вход mos.ru", Icons.Rounded.AccountCircle)
        )
    }

    val isGosuslugiProvider = ru.mesh.expressive.data.remote.RegionRegistry.currentRegion.isGosuslugiProvider

    val filteredCollegeServices = remember(collegeServices, drawerVisibleTabs, isCollegeRegion) {
        if (isCollegeRegion) collegeServices.filter { it.tab in drawerVisibleTabs } else emptyList()
    }
    val filteredSchoolServices = remember(schoolServices, drawerVisibleTabs, isGosuslugiProvider, eventsFeedPlacement) {
        schoolServices.filter { entry ->
            if (entry.tab == MainTab.EVENTS_FEED) {
                eventsFeedPlacement == "DRAWER" && !isGosuslugiProvider
            } else {
                entry.tab in drawerVisibleTabs && !((entry.tab == MainTab.SOFT_SKILLS || entry.tab == MainTab.CIRCLES || entry.tab == MainTab.WORKBOOK) && isGosuslugiProvider)
            }
        }
    }
    val filteredAchievementServices = remember(achievementServices, drawerVisibleTabs) {
        achievementServices.filter { it.tab in drawerVisibleTabs }
    }
    val filteredSystemServices = remember(systemServices, drawerVisibleTabs) {
        systemServices.filter {
            it.tab == MainTab.AUTH ||
                it.tab == MainTab.SETTINGS ||
                it.tab in drawerVisibleTabs
        }
    }

    val allScrubEntries = remember(filteredCollegeServices, filteredSchoolServices, filteredAchievementServices, filteredSystemServices) {
        filteredCollegeServices + filteredSchoolServices + filteredAchievementServices + filteredSystemServices
    }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubY by remember { mutableFloatStateOf(0f) }
    var currentScrubbedTab by remember { mutableStateOf<MainTab?>(null) }
    val itemYMap = remember { mutableStateMapOf<MainTab, Float>() }

    fun findEntryAtY(y: Float): DrawerEntry? {
        if (itemYMap.isEmpty()) return null
        val closestTab = itemYMap.minByOrNull { Math.abs(it.value - y) }?.key ?: return null
        return allScrubEntries.find { it.tab == closestTab }
    }

    var menuTargetRect by remember { mutableStateOf<Rect?>(null) }
    var profileTargetRect by remember { mutableStateOf<Rect?>(null) }
    var dockTargetRect by remember { mutableStateOf<Rect?>(null) }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val g = ru.mesh.expressive.ui.components.PredictiveBackPhysics.interpolateGesture(predictiveBackProgress)
        // Начало жеста: от края пальца (слева -> вправо +1f, справа -> влево -1f).
        // После отпускания (commit): уходит обратно за край, от которого свайпали (справа -> +widthPx, слева -> -widthPx).
        val gestureDir = if (predictiveBackEdge == 0) 1f else -1f
        val commitDir = -gestureDir

        val dp8 = with(density) { 8.dp.toPx() }
        val dp56 = with(density) { 56.dp.toPx() }

        val gestureSlideX = gestureDir * dp56 * g
        val finalClosingOffsetX = if (isBackCompleting) {
            ru.mesh.expressive.ui.components.PredictiveBackPhysics.lerp(gestureSlideX, commitDir * widthPx, commitBackProgress)
        } else {
            gestureSlideX
        }
        val slideFraction = (kotlin.math.abs(finalClosingOffsetX) / widthPx).coerceIn(0f, 1f)

        val finalClosingScale = if (isBackCompleting) {
            ru.mesh.expressive.ui.components.PredictiveBackPhysics.lerp(
                ru.mesh.expressive.ui.components.PredictiveBackPhysics.lerp(1f, 0.90f, g),
                0.85f,
                commitBackProgress
            )
        } else {
            ru.mesh.expressive.ui.components.PredictiveBackPhysics.lerp(1f, 0.90f, g)
        }
        val finalClosingOffsetY = ru.mesh.expressive.ui.components.PredictiveBackPhysics.computeYOffsetPx(
            containerHeightPx = heightPx,
            currentRectHeightPx = heightPx * finalClosingScale,
            dyPx = predictiveBackDyPx,
            dp8Px = dp8
        )
        val finalCornerDp = (32f * (g + commitBackProgress * (1f - g))).dp

        // Параллакс заднего экрана с противоположной от commitDir стороны (-commitDir * 0.35f -> 0f)
        val activeDir = if (isBackCompleting) commitDir else gestureDir
        val finalEnteringOffsetX = -activeDir * (widthPx - kotlin.math.abs(finalClosingOffsetX)) *
            ru.mesh.expressive.ui.components.PredictiveBackPhysics.BACK_PARALLAX_FACTOR

        val hasTransparentWallpaper = MaterialTheme.colorScheme.surface.alpha < 0.99f

        val activePrevTab = if (isBackCompleting) (frozenPrevTab ?: previousTab) else previousTab
        if (!hasModalScreen && (predictiveBackProgress > 0f || isBackCompleting) && !drawerState.isOpen && activePrevTab != null) {
            val prevTab = activePrevTab
            val prevAlpha = if (hasTransparentWallpaper) {
                (g * 0.35f + slideFraction * 0.9f).coerceIn(0f, 1f)
            } else {
                1f
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = finalEnteringOffsetX
                        alpha = prevAlpha
                    }
            ) {
                Scaffold(
                    topBar = {
                        if (prevTab != MainTab.AUTH) {
                            Surface(
                                shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shadowElevation = 3.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                CenterAlignedTopAppBar(
                                    title = {
                                        Text(
                                            text = tabTitle(prevTab),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    },
                                    navigationIcon = {
                                        IconButton(onClick = {}) {
                                            Icon(Icons.Rounded.Menu, contentDescription = null)
                                        }
                                    },
                                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                        containerColor = Color.Transparent
                                    )
                                )
                            }
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface
                ) { prevPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = if (prevTab == MainTab.AUTH) 0.dp else prevPadding.calculateTopPadding())
                    ) {
                        TabScreenContent(
                            tab = prevTab,
                            viewModel = viewModel,
                            isMonetEnabled = isMonetEnabled,
                            onToggleMonet = onToggleMonet
                        )
                    }
                }
                val scrimAlpha = if (hasTransparentWallpaper) {
                    0f
                } else {
                    (0.28f * (1f - slideFraction)).coerceIn(0f, 0.28f)
                }
                if (scrimAlpha > 0.005f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = scrimAlpha))
                    )
                }
            }
        }

        val baseLayerModifier = if (hasModalScreen) {
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = finalEnteringOffsetX
                    if (hasTransparentWallpaper) {
                        alpha = (g * 0.35f + slideFraction * 0.9f).coerceIn(0f, 1f)
                    }
                }
        } else if ((predictiveBackProgress > 0f || isBackCompleting) && !drawerState.isOpen) {
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = finalClosingScale
                    scaleY = finalClosingScale
                    translationX = finalClosingOffsetX
                    translationY = finalClosingOffsetY
                    if (hasTransparentWallpaper) {
                        alpha = (1f - g * 0.25f - slideFraction * 0.85f).coerceIn(0f, 1f)
                    } else {
                        shadowElevation = with(density) { 16.dp.toPx() } * (1f - slideFraction * 0.5f)
                    }
                    shape = RoundedCornerShape(finalCornerDp)
                    clip = true
                }
        } else {
            Modifier.fillMaxSize()
        }

        Box(modifier = baseLayerModifier) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = !isTopMenu && !isScrubbing,
            scrimColor = if (isScrubbing) Color.Transparent else DrawerDefaults.scrimColor,
            drawerContent = {
                val isLiquidGlassDrawer = ru.mesh.expressive.ui.components.LocalBlurredWallpaper.current.liquidGlass
                val drawerGlassShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
                ModalDrawerSheet(
                    modifier = Modifier
                        .width(320.dp)
                        .fillMaxHeight(),
                    drawerShape = drawerGlassShape,
                    drawerContainerColor = when {
                        isScrubbing -> Color.Transparent
                        isLiquidGlassDrawer -> Color.Transparent
                        else -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f)
                    }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (isLiquidGlassDrawer && !isScrubbing) {
                                    Modifier
                                        .cardBackdropBlur(drawerGlassShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.28f))
                                } else {
                                    Modifier
                                }
                            )
                            .pointerInput(allScrubEntries) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { offset ->
                                        isScrubbing = true
                                        scrubY = offset.y
                                        val entry = findEntryAtY(offset.y)
                                        currentScrubbedTab = entry?.tab
                                        entry?.let {
                                            expressiveHaptics.tabSwitch()
                                            viewModel.selectTab(it.tab)
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        scrubY += dragAmount.y
                                        val entry = findEntryAtY(scrubY)
                                        if (entry != null && entry.tab != currentScrubbedTab) {
                                            currentScrubbedTab = entry.tab
                                            expressiveHaptics.tabSwitch()
                                            viewModel.selectTab(entry.tab)
                                        }
                                    },
                                    onDragEnd = {
                                        isScrubbing = false
                                        currentScrubbedTab = null
                                        coroutineScope.launch { drawerState.close() }
                                    },
                                    onDragCancel = {
                                        isScrubbing = false
                                        currentScrubbedTab = null
                                        coroutineScope.launch { drawerState.close() }
                                    }
                                )
                            }
                    ) {
                        // Standard drawer content (fades to alpha 0 when scrubbing)
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = if (isScrubbing) 0f else 1f }
                                .verticalScroll(rememberScrollState())
                                .navigationBarsPadding()
                        ) {
                            Spacer(modifier = Modifier.height(16.dp))

                            // Profile Header Card
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .clickable {
                                        navigateToTab(MainTab.SETTINGS)
                                    },
                                shape = ExpressiveCardShape,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val drawerOpenPrivacySheet = ru.mesh.expressive.ui.components.LocalOpenPrivacyModeSheet.current
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                            .privacyCategoryBlur(
                                                category = PrivacyMaskCategory.NAME,
                                                shape = CircleShape,
                                                blurRadius = 8.dp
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
                                            val initials = "${profile.firstName.firstOrNull() ?: 'М'}${profile.lastName.firstOrNull() ?: 'Э'}"
                                            Text(
                                                text = initials,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${profile.firstName} ${profile.lastName}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .combinedClickable(
                                                    onClick = {
                                                        navigateToTab(MainTab.SETTINGS)
                                                    },
                                                    onDoubleClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        drawerOpenPrivacySheet()
                                                    }
                                                )
                                                .privacyCategoryBlur(
                                                    category = PrivacyMaskCategory.NAME,
                                                    shape = RoundedCornerShape(6.dp),
                                                    blurRadius = 9.dp
                                                )
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (profile.className.isNotBlank()) {
                                                Text(
                                                    text = profile.className,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.privacyCategoryBlur(
                                                        category = PrivacyMaskCategory.SCHOOL,
                                                        shape = RoundedCornerShape(5.dp),
                                                        blurRadius = 8.dp
                                                    )
                                                )
                                                Text(
                                                    text = "•",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = "МЭШ",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (activeGpa > 0.0) {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            modifier = Modifier.privacyCategoryBlur(
                                                category = PrivacyMaskCategory.MARKS,
                                                shape = PillShape,
                                                blurRadius = 8.dp
                                            )
                                        ) {
                                            Text(
                                                text = String.format(java.util.Locale.US, "%.2f", activeGpa),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            if (filteredCollegeServices.isNotEmpty()) {
                                Text(
                                    text = "КОЛЛЕДЖ",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp)
                                )
                                filteredCollegeServices.forEach { entry ->
                                    DrawerMenuItem(
                                        icon = entry.icon,
                                        label = entry.label,
                                        isSelected = currentTab == entry.tab,
                                        modifier = Modifier.onGloballyPositioned { coords ->
                                            itemYMap[entry.tab] = coords.boundsInRoot().top + coords.size.height / 2f
                                        },
                                        onClick = {
                                            navigateToTab(entry.tab)
                                        }
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                            }

                            if (filteredSchoolServices.isNotEmpty()) {
                                // Category: Школьные сервисы
                                Text(
                                    text = "ШКОЛЬНЫЕ СЕРВИСЫ",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp)
                                )
                                filteredSchoolServices.forEach { entry ->
                                    DrawerMenuItem(
                                        icon = entry.icon,
                                        label = entry.label,
                                        isSelected = currentTab == entry.tab,
                                        modifier = Modifier.onGloballyPositioned { coords ->
                                            itemYMap[entry.tab] = coords.boundsInRoot().top + coords.size.height / 2f
                                        },
                                        onClick = {
                                            navigateToTab(entry.tab)
                                        }
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                            }

                            if (filteredAchievementServices.isNotEmpty()) {
                                // Category: Активность и награды
                                Text(
                                    text = "АКТИВНОСТЬ И НАГРАДЫ",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp)
                                )
                                filteredAchievementServices.forEach { entry ->
                                    DrawerMenuItem(
                                        icon = entry.icon,
                                        label = entry.label,
                                        isSelected = currentTab == entry.tab,
                                        modifier = Modifier.onGloballyPositioned { coords ->
                                            itemYMap[entry.tab] = coords.boundsInRoot().top + coords.size.height / 2f
                                        },
                                        onClick = {
                                            navigateToTab(entry.tab)
                                        }
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                            }

                            HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
                            Spacer(modifier = Modifier.height(4.dp))

                            // Category: Система
                            Text(
                                text = "СИСТЕМА",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp)
                            )
                            filteredSystemServices.forEach { entry ->
                                DrawerMenuItem(
                                    icon = entry.icon,
                                    label = entry.label,
                                    isSelected = currentTab == entry.tab,
                                    modifier = Modifier.onGloballyPositioned { coords ->
                                        itemYMap[entry.tab] = coords.boundsInRoot().top + coords.size.height / 2f
                                    },
                                    onClick = {
                                        navigateToTab(entry.tab)
                                    }
                                )
                            }
                            DrawerMenuItem(
                                icon = Icons.Rounded.Public,
                                label = "Браузер (DoH)",
                                isSelected = false,
                                onClick = {
                                    coroutineScope.launch { drawerState.close() }
                                    ru.mesh.expressive.data.local.InAppBrowserBus.open()
                                }
                            )

                            Spacer(modifier = Modifier.height(20.dp))
                        }

                        // Floating Scrub Peek HUD
                        if (isScrubbing && currentScrubbedTab != null) {
                            val activeEntry = allScrubEntries.find { it.tab == currentScrubbedTab }
                            if (activeEntry != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 24.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .offset {
                                                IntOffset(
                                                    x = 16.dp.roundToPx(),
                                                    y = (scrubY - 24.dp.toPx()).toInt().coerceIn(60, 2000)
                                                )
                                            },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = activeEntry.icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(36.dp)
                                        )
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Text(
                                            text = activeEntry.label,
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) {
        val isSnowEnabled by viewModel.isSnowEnabled.collectAsState()
        val snowModeKey by viewModel.snowMode.collectAsState()
        val snowOverCards by viewModel.snowOverCards.collectAsState()
        val snowShapeKey by viewModel.snowShape.collectAsState()
        val snowCustomCount by viewModel.snowCustomCount.collectAsState()
        val snowCustomSpeed by viewModel.snowCustomSpeed.collectAsState()
        val snowCustomWind by viewModel.snowCustomWind.collectAsState()
        val snowCustomSize by viewModel.snowCustomSize.collectAsState()
        val snowMode = remember(snowModeKey) { ru.mesh.expressive.ui.components.SnowMode.fromKey(snowModeKey) }
        val snowShape = remember(snowShapeKey) { ru.mesh.expressive.ui.components.SnowShape.fromKey(snowShapeKey) }

        Scaffold(
            topBar = {
                if (currentTab != MainTab.AUTH) {
                    val headerRampPx = with(density) { 44.dp.toPx() }
                    val headerOverscrollPx = with(density) { 48.dp.toPx() }
                    val topBarShape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                    val isMenuActive = isTopMenu && topMenuState.isVisible
                    val headerTranslationYProvider = {
                        if (isTopMenu) topMenuState.currentHeightPx else 0f
                    }
                    val isLiquidGlassHeader = ru.mesh.expressive.ui.components.LocalBlurredWallpaper.current.liquidGlass
                    if (isLiquidGlassHeader) {
                        val headerIconTint = MaterialTheme.colorScheme.onSurface
                        val isOffline by viewModel.isOffline.collectAsState()
                        val tabTitleText = when (currentTab) {
                            MainTab.DASHBOARD -> "VibeДневник"
                            MainTab.SCHEDULE -> "Расписание"
                            MainTab.HOMEWORK -> "Задания"
                            MainTab.MARKS -> "Оценки"
                            MainTab.EXAMS -> "Портфолио и Экзамены"
                            MainTab.PORTFOLIO -> "Портфолио и Экзамены"
                            MainTab.GIFTS -> "Подарки и Звезды"
                            MainTab.CLASSMATES -> "Мой класс"
                            MainTab.CIRCLES -> "Кружки и секции"
                            MainTab.SOFT_SKILLS -> "Учебные навыки"
                            MainTab.WORKBOOK -> "Электронная тетрадь"
                            MainTab.SCHOOL_MAP -> "Карта школы"
MainTab.FRIEND_SCHEDULE -> "Расписание друга"
                            MainTab.RATING -> "Рейтинг"
                            MainTab.TOURNAMENTS -> "Звёздные турниры"
                            MainTab.ATTENDANCE -> "Посещаемость"
                            MainTab.MEALS -> "Завтрак и обед"
                            MainTab.MOSKVENOK -> "Карта «Москвёнок»"
                            MainTab.EVENTS_FEED -> "Лента событий"
                            MainTab.GRADEBOOK -> "Зачетная книжка"
                            MainTab.STUDENT_CARD -> "Студенческий билет"
                            MainTab.SETTINGS -> "Настройки"
                            MainTab.AUTH -> "Авторизация"
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationY = headerTranslationYProvider()
                                }
                                .statusBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .pullDownTopMenuFromHeader(
                                    enabled = isTopMenu && !isDashboardEditMode && !hasModalScreen,
                                    state = topMenuState,
                                    coroutineScope = coroutineScope,
                                    haptic = haptic,
                                    rampDistancePx = headerRampPx,
                                    maxOverscrollPx = headerOverscrollPx
                                )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.22f))
                                            .liveDockBackdropBlur(CircleShape)
                                            .clip(CircleShape)
                                            .onGloballyPositioned { coords -> menuTargetRect = coords.boundsInRoot() }
                                            .combinedClickable(
                                                onClick = {
                                                    if (isTopMenu) coroutineScope.launch { topMenuState.open() }
                                                    else coroutineScope.launch { drawerState.open() }
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    showTopMenuContextMenu = true
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Menu, contentDescription = "Меню", tint = headerIconTint)
                                        ru.mesh.expressive.ui.components.MenuButtonContextMenu(
                                            expanded = showTopMenuContextMenu,
                                            onDismiss = { showTopMenuContextMenu = false },
                                            onOpenDashboardSections = { viewModel.enterDashboardEditMode() },
                                            onOpenDockSettings = { showDockTabsDialog = true },
                                            onOpenDrawerSettings = { showDrawerVisibilityDialog = true },
                                            menuStyle = menuStyle,
                                            onSelectMenuStyle = { viewModel.setMenuStyle(it) }
                                        )
                                    }
                                    val privacyModeState = ru.mesh.expressive.ui.components.LocalPrivacyMode.current
                                    val openPrivacySheet = ru.mesh.expressive.ui.components.LocalOpenPrivacyModeSheet.current
                                    ru.mesh.expressive.ui.components.PrivacyModeQuickOffButton(
                                        visible = privacyModeState.isEnabled,
                                        floatingStyle = true,
                                        onDisable = { viewModel.disablePrivacyMode() },
                                        onOpenSettings = openPrivacySheet
                                    )
                                    if (searchPlacement == "HEADER_LEFT") {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.22f))
                                                .liveDockBackdropBlur(CircleShape)
                                                .clip(CircleShape)
                                                .clickable { searchQuery = ""; isSearchOpen = true },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Search, contentDescription = "Поиск", tint = headerIconTint)
                                        }
                                    }
                                    if (eventsFeedPlacement == "HEADER_LEFT") {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.22f))
                                                .liveDockBackdropBlur(CircleShape)
                                                .clip(CircleShape)
                                                .clickable { navigateToTab(MainTab.EVENTS_FEED) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            HeaderNotificationsBellIcon(hasUnread = hasUnreadEvents, tint = headerIconTint)
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .padding(horizontal = 6.dp)
                                        .height(38.dp)
                                        .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.20f), spotColor = Color.Black.copy(alpha = 0.20f))
                                        .liveDockBackdropBlur(CircleShape)
                                        .clip(CircleShape)
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = tabTitleText,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = headerIconTint,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isOffline) {
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.errorContainer
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Rounded.CloudOff, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Офлайн", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                            }
                                        }
                                    }
                                    if (searchPlacement == "HEADER_RIGHT") {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.22f))
                                                .liveDockBackdropBlur(CircleShape)
                                                .clip(CircleShape)
                                                .clickable { searchQuery = ""; isSearchOpen = true },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Search, contentDescription = "Поиск", tint = headerIconTint)
                                        }
                                    }
                                    if (eventsFeedPlacement == "HEADER_PROFILE_LEFT") {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.22f))
                                                .liveDockBackdropBlur(CircleShape)
                                                .clip(CircleShape)
                                                .clickable { navigateToTab(MainTab.EVENTS_FEED) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            HeaderNotificationsBellIcon(hasUnread = hasUnreadEvents, tint = headerIconTint)
                                        }
                                    }
                                    if (viewModel.isLoggedIn && isMoscowRegion) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.22f))
                                                .liveDockBackdropBlur(CircleShape)
                                                .clip(CircleShape)
                                                .clickable { showAutoMoskvenokQr = true },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Rounded.QrCode2,
                                                contentDescription = "QR-код Москвёнка",
                                                tint = headerIconTint
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.22f))
                                            .liveDockBackdropBlur(CircleShape)
                                            .clip(CircleShape)
                                            .onGloballyPositioned { coords -> profileTargetRect = coords.boundsInRoot() }
                                            .clickable { navigateToTab(MainTab.SETTINGS) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .privacyCategoryBlur(
                                                    category = PrivacyMaskCategory.NAME,
                                                    shape = CircleShape,
                                                    blurRadius = 7.dp
                                                )
                                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (!profile.avatarUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = profile.avatarUrl,
                                                    contentDescription = "Аватар",
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop
                                                )
                                            } else if (profile.firstName.isNotBlank() && profile.lastName.isNotBlank()) {
                                                val initials = "${profile.firstName.first()}${profile.lastName.first()}"
                                                Text(
                                                    text = initials,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.AccountCircle,
                                                    contentDescription = "Профиль",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(24.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                    val headerContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (!isMenuActive) {
                                    Modifier
                                        .cardBackdropBlur(topBarShape)
                                        .background(headerContainerColor, topBarShape)
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsTopHeight(WindowInsets.statusBars)
                        )
                        Surface(
                            shape = topBarShape,
                            color = if (isMenuActive) headerContainerColor else Color.Transparent,
                            shadowElevation = 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isMenuActive) {
                                        Modifier
                                            .graphicsLayer {
                                                translationY = headerTranslationYProvider()
                                            }
                                            .cardBackdropBlur(topBarShape, headerTranslationYProvider)
                                    } else {
                                        Modifier
                                    }
                                )
                                .pullDownTopMenuFromHeader(
                                    enabled = isTopMenu && !isDashboardEditMode && !hasModalScreen,
                                    state = topMenuState,
                                    coroutineScope = coroutineScope,
                                    haptic = haptic,
                                    rampDistancePx = headerRampPx,
                                    maxOverscrollPx = headerOverscrollPx
                                )
                        ) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (isSnowEnabled && (snowMode == ru.mesh.expressive.ui.components.SnowMode.HEADER || !snowOverCards)) {
                                    ru.mesh.expressive.ui.components.SnowfallOverlay(
                                        mode = snowMode,
                                        shape = snowShape,
                                        customCount = snowCustomCount,
                                        customSpeed = snowCustomSpeed,
                                        customWind = snowCustomWind,
                                        customSizeScale = snowCustomSize,
                                        modifier = Modifier.matchParentSize()
                                    )
                                }
                                val headerIconTint = MaterialTheme.colorScheme.onSurface
                                CenterAlignedTopAppBar(
                                    windowInsets = WindowInsets(0, 0, 0, 0),
                                    title = {
                                        Text(
                                            text = when (currentTab) {
                                                MainTab.DASHBOARD -> "VibeДневник"
                                                MainTab.SCHEDULE -> "Расписание"
                                                MainTab.HOMEWORK -> "Задания"
                                                MainTab.MARKS -> "Оценки"
                                                MainTab.EXAMS -> "Портфолио и Экзамены"
                                                MainTab.PORTFOLIO -> "Портфолио и Экзамены"
                                                MainTab.GIFTS -> "Подарки и Звезды"
                                                MainTab.CLASSMATES -> "Мой класс"
                                                MainTab.CIRCLES -> "Кружки и секции"
                                                MainTab.SOFT_SKILLS -> "Учебные навыки"
                                                MainTab.WORKBOOK -> "Электронная тетрадь"
                                                MainTab.SCHOOL_MAP -> "Карта школы"
MainTab.FRIEND_SCHEDULE -> "Расписание друга"
                                                MainTab.RATING -> "Рейтинг"
                                                MainTab.TOURNAMENTS -> "Звёздные турниры"
                                                MainTab.ATTENDANCE -> "Посещаемость"
                                                MainTab.MEALS -> "Завтрак и обед"
                                                MainTab.MOSKVENOK -> "Карта «Москвёнок»"
                                                MainTab.EVENTS_FEED -> "Лента событий"
                                                MainTab.GRADEBOOK -> "Зачетная книжка"
                                                MainTab.STUDENT_CARD -> "Студенческий билет"
                                                MainTab.SETTINGS -> "Настройки"
                                                MainTab.AUTH -> "Авторизация"
                                            },
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    },
                                    navigationIcon = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .onGloballyPositioned { menuTargetRect = it.boundsInRoot() }
                                                    .combinedClickable(
                                                        onClick = {
                                                            if (isTopMenu) {
                                                                coroutineScope.launch { topMenuState.open() }
                                                            } else {
                                                                coroutineScope.launch { drawerState.open() }
                                                            }
                                                        },
                                                        onLongClick = {
                                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            showTopMenuContextMenu = true
                                                        }
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Menu,
                                                    contentDescription = "Меню",
                                                    tint = headerIconTint
                                                )
                                                ru.mesh.expressive.ui.components.MenuButtonContextMenu(
                                                    expanded = showTopMenuContextMenu,
                                                    onDismiss = { showTopMenuContextMenu = false },
                                                    onOpenDashboardSections = { viewModel.enterDashboardEditMode() },
                                                    onOpenDockSettings = { showDockTabsDialog = true },
                                                    onOpenDrawerSettings = { showDrawerVisibilityDialog = true },
                                                    menuStyle = menuStyle,
                                                    onSelectMenuStyle = { viewModel.setMenuStyle(it) }
                                                )
                                            }
                                            val privacyModeState = ru.mesh.expressive.ui.components.LocalPrivacyMode.current
                                            val openPrivacySheet = ru.mesh.expressive.ui.components.LocalOpenPrivacyModeSheet.current
                                            ru.mesh.expressive.ui.components.PrivacyModeQuickOffButton(
                                                visible = privacyModeState.isEnabled,
                                                floatingStyle = false,
                                                onDisable = { viewModel.disablePrivacyMode() },
                                                onOpenSettings = openPrivacySheet
                                            )
                                            if (searchPlacement == "HEADER_LEFT") {
                                                IconButton(
                                                    onClick = {
                                                        searchQuery = ""
                                                        isSearchOpen = true
                                                    },
                                                    modifier = Modifier.size(38.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Search, contentDescription = "Поиск", tint = headerIconTint, modifier = Modifier.size(20.dp))
                                                }
                                            }
                                            if (eventsFeedPlacement == "HEADER_LEFT") {
                                                IconButton(
                                                    onClick = { navigateToTab(MainTab.EVENTS_FEED) },
                                                    modifier = Modifier.size(38.dp)
                                                ) {
                                                    HeaderNotificationsBellIcon(
                                                        hasUnread = hasUnreadEvents,
                                                        tint = headerIconTint
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    actions = {
                                        val isOffline by viewModel.isOffline.collectAsState()
                                        if (isOffline) {
                                            Surface(
                                                shape = PillShape,
                                                color = MaterialTheme.colorScheme.errorContainer,
                                                modifier = Modifier.padding(end = 6.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.CloudOff,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(13.dp),
                                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        "Офлайн",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onErrorContainer
                                                    )
                                                }
                                            }
                                        }

                                        if (searchPlacement == "HEADER_RIGHT") {
                                            IconButton(
                                                onClick = {
                                                    searchQuery = ""
                                                    isSearchOpen = true
                                                },
                                                modifier = Modifier.size(38.dp)
                                            ) {
                                                Icon(Icons.Rounded.Search, contentDescription = "Поиск", tint = headerIconTint, modifier = Modifier.size(20.dp))
                                            }
                                        }

                                        if (eventsFeedPlacement == "HEADER_PROFILE_LEFT") {
                                            IconButton(
                                                onClick = { navigateToTab(MainTab.EVENTS_FEED) },
                                                modifier = Modifier.size(38.dp)
                                            ) {
                                                HeaderNotificationsBellIcon(
                                                    hasUnread = hasUnreadEvents,
                                                    tint = headerIconTint
                                                )
                                            }
                                        }

                                        if (viewModel.isLoggedIn && isMoscowRegion) {
                                            IconButton(
                                                onClick = { showAutoMoskvenokQr = true },
                                                modifier = Modifier.size(38.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.QrCode2,
                                                    contentDescription = "QR-код Москвёнка",
                                                    tint = headerIconTint,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }

                                        IconButton(
                                            onClick = { navigateToTab(MainTab.SETTINGS) },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .onGloballyPositioned { profileTargetRect = it.boundsInRoot() }
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(CircleShape)
                                                    .privacyCategoryBlur(
                                                        category = PrivacyMaskCategory.NAME,
                                                        shape = CircleShape,
                                                        blurRadius = 7.dp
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
                                                } else if (profile.firstName.isNotBlank() && profile.lastName.isNotBlank()) {
                                                    val initials = "${profile.firstName.first()}${profile.lastName.first()}"
                                                    Text(
                                                        text = initials,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Rounded.AccountCircle,
                                                        contentDescription = "Профиль",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(26.dp)
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                        containerColor = Color.Transparent,
                                        navigationIconContentColor = headerIconTint,
                                        actionIconContentColor = headerIconTint
                                    )
                                )
                            }
                        }
                    }
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        ) { paddingValues ->
            val topPad = if (currentTab == MainTab.AUTH) 0.dp else paddingValues.calculateTopPadding()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topPad)
            ) {
                if (currentTab != MainTab.AUTH && !hasModalScreen) {
                    ru.mesh.expressive.ui.components.CdzTopStatsPill(
                        onOpenStatsSheet = { showCdzStatsSheet = true },
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                val v59VisualCfg by ru.mesh.expressive.data.local.VisualCustomizationStore.state.collectAsState()
                if (currentTab != MainTab.AUTH) {
                    val customGrad = ru.mesh.expressive.data.local.BUILTIN_AURORA_GRADIENTS
                        .firstOrNull { it.id == v59VisualCfg.customAuroraGradientId }
                    if (customGrad != null && customGrad.colorsArgb.size >= 2) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    androidx.compose.ui.graphics.Brush.linearGradient(
                                        customGrad.colorsArgb.map { Color(it).copy(alpha = 0.35f) }
                                    )
                                )
                        )
                    }
                    if (v59VisualCfg.liveBackdrop != ru.mesh.expressive.data.local.LiveBackdropStyle.NONE) {
                        ru.mesh.expressive.ui.components.LiveBackdropOverlay(
                            style = v59VisualCfg.liveBackdrop
                        )
                    }
                }
                if (isSnowEnabled && !snowOverCards && snowMode != ru.mesh.expressive.ui.components.SnowMode.HEADER && currentTab != MainTab.AUTH) {
                    ru.mesh.expressive.ui.components.SnowfallOverlay(
                        mode = snowMode,
                        shape = snowShape,
                        customCount = snowCustomCount,
                        customSpeed = snowCustomSpeed,
                        customWind = snowCustomWind,
                        customSizeScale = snowCustomSize,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                val liveBackdropState = ru.mesh.expressive.ui.components.LocalLiveBackdropBlur.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .liveBackdropSource(liveBackdropState)
                ) {
                if (currentTab in dockTabs) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !isDashboardEditMode,
                        beyondBoundsPageCount = 3,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        when (dockTabs.getOrNull(page)) {
                            MainTab.DASHBOARD -> DashboardScreen(
                                viewModel = viewModel,
                                onNavigate = { viewModel.selectTab(it) }
                            )
                            MainTab.SCHEDULE -> ScheduleScreen(viewModel = viewModel)
                            MainTab.HOMEWORK -> HomeworkScreen(viewModel = viewModel)
                            MainTab.MARKS -> MarksScreen(viewModel = viewModel)
                            MainTab.EXAMS -> PortfolioScreen(viewModel = viewModel, initialTabIndex = 3)
                            MainTab.PORTFOLIO -> PortfolioScreen(viewModel = viewModel)
                            MainTab.GIFTS -> GiftsScreen(viewModel = viewModel)
                            MainTab.CLASSMATES -> ClassmatesScreen(viewModel = viewModel)
                            MainTab.CIRCLES -> CirclesScreen(viewModel = viewModel)
                            MainTab.SOFT_SKILLS -> SoftSkillsScreen(viewModel = viewModel)
                            MainTab.WORKBOOK -> WorkbookScreen(viewModel = viewModel)
                            MainTab.SCHOOL_MAP -> SchoolMapScreen(viewModel = viewModel)
MainTab.FRIEND_SCHEDULE -> FriendScheduleScreen(viewModel = viewModel)
                            MainTab.RATING -> RatingScreen(viewModel = viewModel)
                            MainTab.TOURNAMENTS -> TournamentsScreen(viewModel = viewModel)
                            MainTab.ATTENDANCE -> AttendanceScreen(viewModel = viewModel)
                            MainTab.MEALS -> MealsScreen(viewModel = viewModel)
                            MainTab.MOSKVENOK -> MoskvenokScreen(viewModel = viewModel)
                            MainTab.EVENTS_FEED -> EventsFeedScreen(viewModel = viewModel)
                            MainTab.GRADEBOOK -> GradebookScreen(viewModel = viewModel)
                            MainTab.STUDENT_CARD -> StudentCardScreen(viewModel = viewModel)
                            MainTab.SETTINGS -> SettingsScreen(
                                viewModel = viewModel,
                                isMonetEnabled = isMonetEnabled,
                                onToggleMonet = onToggleMonet,
                                onNavigateToAuth = { navigateToTab(MainTab.AUTH) }
                            )
                            else -> {}
                        }
                    }
                } else {
                    AnimatedContent(
                        targetState = currentTab,
                        transitionSpec = {
                            if (isBackCompleting) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                (fadeIn(animationSpec = expressiveMotion.effectsFast()) +
                                    scaleIn(
                                        initialScale = 0.97f,
                                        animationSpec = expressiveMotion.spatialDefault()
                                    ) +
                                    slideInHorizontally(
                                        animationSpec = expressiveMotion.spatialDefault()
                                    ) { fullWidth -> direction * (fullWidth / 22) }) togetherWith
                                    (fadeOut(animationSpec = expressiveMotion.effectsFast()) +
                                        scaleOut(
                                            targetScale = 0.985f,
                                            animationSpec = expressiveMotion.spatialFast()
                                        ) +
                                        slideOutHorizontally(
                                            animationSpec = expressiveMotion.spatialFast()
                                        ) { fullWidth -> -direction * (fullWidth / 28) })
                            }
                        },
                        label = "SecondaryScreen"
                    ) { tab ->
                        TabScreenContent(
                            tab = tab,
                            viewModel = viewModel,
                            isMonetEnabled = isMonetEnabled,
                            onToggleMonet = onToggleMonet
                        )
                    }
                }
                }

                if (currentTab != MainTab.AUTH && !isDashboardEditMode) {
                    val onDockTabSelected: (MainTab) -> Unit = { tab ->
                        navigateToTab(tab)
                    }
                    androidx.compose.animation.AnimatedContent(
                        targetState = isSearchOpen,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        transitionSpec = {
                            if (targetState) {
                                (fadeIn(expressiveMotion.effectsFast()) +
                                    slideInVertically(expressiveMotion.spatialFast()) { it / 2 } +
                                    androidx.compose.animation.scaleIn(
                                        initialScale = 0.92f,
                                        animationSpec = expressiveMotion.spatialFast()
                                    )) togetherWith
                                    (fadeOut(expressiveMotion.effectsFast()) +
                                        slideOutVertically(expressiveMotion.spatialFast()) { it / 3 } +
                                        androidx.compose.animation.scaleOut(
                                            targetScale = 0.94f,
                                            animationSpec = expressiveMotion.spatialFast()
                                        ))
                            } else {
                                (fadeIn(expressiveMotion.effectsFast()) +
                                    slideInVertically(expressiveMotion.spatialFast()) { it / 3 } +
                                    androidx.compose.animation.scaleIn(
                                        initialScale = 0.94f,
                                        animationSpec = expressiveMotion.spatialFast()
                                    )) togetherWith
                                    (fadeOut(expressiveMotion.effectsFast()) +
                                        slideOutVertically(expressiveMotion.spatialFast()) { it / 2 } +
                                        androidx.compose.animation.scaleOut(
                                            targetScale = 0.92f,
                                            animationSpec = expressiveMotion.spatialFast()
                                        ))
                            }
                        },
                        label = "dock_search_morph"
                    ) { searchActive ->
                        if (searchActive) {
                            val liveCircles by viewModel.circleSearchResults.collectAsState()
                            val liveAeGroups by viewModel.aeGroups.collectAsState()
                            LaunchedEffect(searchQuery) {
                                val trimmed = searchQuery.trim()
                                val cleanedId = trimmed.removePrefix("#").removePrefix("id:").removePrefix("ID:").trim()
                                val isNumericId = cleanedId.toLongOrNull() != null && cleanedId.length >= 4
                                if (trimmed.length >= 3 || isNumericId) {
                                    kotlinx.coroutines.delay(350)
                                    viewModel.searchCircles(trimmed)
                                }
                            }
                            val searchResults = remember(searchQuery, liveCircles, liveAeGroups) {
                                viewModel.searchApp(searchQuery).map { r ->
                                    ru.mesh.expressive.ui.components.DockSearchResultMinimal(
                                        id = r.id,
                                        title = r.title,
                                        subtitle = r.subtitle,
                                        targetTab = r.targetTab,
                                        icon = ru.mesh.expressive.ui.components.mainTabMeta(r.targetTab).first,
                                        payload = r
                                    )
                                }
                            }
                            ru.mesh.expressive.ui.components.DockSearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                results = searchResults,
                                onResultClick = { result ->
                                    isSearchOpen = false
                                    searchQuery = ""
                                    val fullResult = result.payload as? ru.mesh.expressive.ui.viewmodel.DockSearchResult
                                    if (fullResult != null) {
                                        viewModel.navigateFromSearch(fullResult)
                                        val idx = dockTabs.indexOf(viewModel.currentTab.value)
                                        if (idx >= 0 && pagerState.currentPage != idx) {
                                            coroutineScope.launch {
                                                isDockClickAnimating = true
                                                try {
                                                    pagerState.scrollToPage(idx)
                                                } finally {
                                                    isDockClickAnimating = false
                                                }
                                            }
                                        }
                                    } else {
                                        onDockTabSelected(result.targetTab)
                                    }
                                },
                                onDismiss = {
                                    isSearchOpen = false
                                    searchQuery = ""
                                }
                            )
                        } else if (dockStyle == "CAPSULE") {
                            val effectiveRightAction = when (searchPlacement) {
                                "DOCK" -> "SEARCH"
                                else -> if (dockRightAction == "SEARCH") "NONE" else dockRightAction
                            }
                            ru.mesh.expressive.ui.components.ExpressiveCapsuleDock(
                                currentTab = currentTab,
                                tabs = dockTabs,
                                onTabSelected = onDockTabSelected,
                                rightAction = effectiveRightAction,
                                hasUnreadEvents = hasUnreadEvents,
                                onRightActionClick = {
                                    when (effectiveRightAction) {
                                        "SETTINGS" -> navigateToTab(MainTab.SETTINGS)
                                        "EVENTS" -> navigateToTab(MainTab.EVENTS_FEED)
                                        "SEARCH" -> {
                                            searchQuery = ""
                                            isSearchOpen = true
                                        }
                                        "DRAWER" -> if (isTopMenu) {
                                            coroutineScope.launch { topMenuState.open() }
                                        } else {
                                            coroutineScope.launch { drawerState.open() }
                                        }
                                    }
                                },
                                onRightActionLongClick = if (effectiveRightAction == "DRAWER") {
                                    { showDockMenuContextMenu = true }
                                } else null,
                                rightActionMenuContent = {
                                    if (effectiveRightAction == "DRAWER") {
                                        ru.mesh.expressive.ui.components.MenuButtonContextMenu(
                                            expanded = showDockMenuContextMenu,
                                            onDismiss = { showDockMenuContextMenu = false },
                                            onOpenDashboardSections = { viewModel.enterDashboardEditMode() },
                                            onOpenDockSettings = { showDockTabsDialog = true },
                                            onOpenDrawerSettings = { showDrawerVisibilityDialog = true },
                                            menuStyle = menuStyle,
                                            onSelectMenuStyle = { viewModel.setMenuStyle(it) }
                                        )
                                    }
                                },
                                modifier = Modifier.onGloballyPositioned { dockTargetRect = it.boundsInRoot() }
                            )
                        } else {
                            val dockOpacity by viewModel.dockOpacity.collectAsState()
                            ExpressiveFloatingDock(
                                currentTab = currentTab,
                                tabs = dockTabs,
                                onTabSelected = onDockTabSelected,
                                dockOpacity = dockOpacity,
                                onSearchClick = if (searchPlacement == "DOCK") {
                                    {
                                        searchQuery = ""
                                        isSearchOpen = true
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.onGloballyPositioned { dockTargetRect = it.boundsInRoot() }
                            )
                        }
                    }
                }
            }
        }
        if (isSnowEnabled && snowOverCards && snowMode != ru.mesh.expressive.ui.components.SnowMode.HEADER && currentTab != MainTab.AUTH) {
            ru.mesh.expressive.ui.components.SnowfallOverlay(
                mode = snowMode,
                shape = snowShape,
                customCount = snowCustomCount,
                customSpeed = snowCustomSpeed,
                customWind = snowCustomWind,
                customSizeScale = snowCustomSize,
                alphaMultiplier = 0.45f,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (isTopMenu && currentTab != MainTab.AUTH) {
            TopPullMenuScrim(state = topMenuState)
        }
        }

        if (hasModalScreen && !hasTransparentWallpaper) {
            val modalScrimAlpha = (0.28f * (1f - slideFraction)).coerceIn(0f, 0.28f)
            if (modalScrimAlpha > 0.005f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = modalScrimAlpha))
                )
            }
        }
            }
        }

        val modalPredictiveModifier = if ((predictiveBackProgress > 0f || isBackCompleting) && hasModalScreen) {
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = finalClosingScale
                    scaleY = finalClosingScale
                    translationX = finalClosingOffsetX
                    translationY = finalClosingOffsetY
                    if (hasTransparentWallpaper) {
                        alpha = (1f - g * 0.25f - slideFraction * 0.85f).coerceIn(0f, 1f)
                    } else {
                        shadowElevation = with(density) { 18.dp.toPx() } * (1f - slideFraction * 0.5f)
                    }
                    shape = RoundedCornerShape(finalCornerDp)
                    clip = true
                }
        } else {
            Modifier.fillMaxSize()
        }

        AnimatedVisibility(
            visible = isCalculatorActive && calculatorSubject != null,
            enter = slideInHorizontally(
                animationSpec = expressiveMotion.spatialDefault()
            ) { it / 5 } + scaleIn(
                initialScale = 0.97f,
                animationSpec = expressiveMotion.spatialDefault()
            ) + fadeIn(animationSpec = expressiveMotion.effectsFast()),
            exit = if (isBackCompleting) {
                ExitTransition.None
            } else {
                fadeOut(animationSpec = expressiveMotion.effectsFast()) + scaleOut(
                    targetScale = 0.96f,
                    animationSpec = expressiveMotion.spatialFast()
                ) + slideOutHorizontally(
                    animationSpec = expressiveMotion.spatialFast()
                ) { it / 10 }
            }
        ) {
            calculatorSubject?.let { subj ->
                Box(modifier = modalPredictiveModifier) {
                    MarkCalculatorScreen(
                        subject = subj,
                        viewModel = viewModel,
                        onBack = { viewModel.closeMarkCalculator() }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = !isCalculatorActive && isGiftSendActive,
            enter = slideInHorizontally(
                animationSpec = expressiveMotion.spatialDefault()
            ) { it / 5 } + scaleIn(
                initialScale = 0.97f,
                animationSpec = expressiveMotion.spatialDefault()
            ) + fadeIn(animationSpec = expressiveMotion.effectsFast()),
            exit = if (isBackCompleting) {
                ExitTransition.None
            } else {
                fadeOut(animationSpec = expressiveMotion.effectsFast()) + scaleOut(
                    targetScale = 0.96f,
                    animationSpec = expressiveMotion.spatialFast()
                ) + slideOutHorizontally(
                    animationSpec = expressiveMotion.spatialFast()
                ) { it / 10 }
            }
        ) {
            Box(modifier = modalPredictiveModifier) {
                GiftSendScreen(viewModel = viewModel)
            }
        }

        if (isTopMenu && currentTab != MainTab.AUTH) {
            val topMenuSections = remember(
                filteredCollegeServices,
                filteredSchoolServices,
                filteredAchievementServices,
                filteredSystemServices
            ) {
                buildList {
                    if (filteredCollegeServices.isNotEmpty()) {
                        add(
                            NavMenuSection(
                                title = "КОЛЛЕДЖ",
                                entries = filteredCollegeServices.map { NavMenuEntry(it.tab, it.label, it.icon) }
                            )
                        )
                    }
                    if (filteredSchoolServices.isNotEmpty()) {
                        add(
                            NavMenuSection(
                                title = "ОБРАЗОВАНИЕ",
                                entries = filteredSchoolServices.map { NavMenuEntry(it.tab, it.label, it.icon) }
                            )
                        )
                    }
                    if (filteredAchievementServices.isNotEmpty()) {
                        add(
                            NavMenuSection(
                                title = "ДОСТИЖЕНИЯ",
                                entries = filteredAchievementServices.map { NavMenuEntry(it.tab, it.label, it.icon) }
                            )
                        )
                    }
                    if (filteredSystemServices.isNotEmpty()) {
                        add(
                            NavMenuSection(
                                title = "СИСТЕМА",
                                entries = filteredSystemServices.map { NavMenuEntry(it.tab, it.label, it.icon) }
                            )
                        )
                    }
                }
            }
            TopPullNavigationMenu(
                state = topMenuState,
                profile = profile,
                activeGpa = activeGpa,
                currentTab = currentTab,
                sections = topMenuSections,
                onSelectTab = navigateToTab,
                onOpenSettings = { navigateToTab(MainTab.SETTINGS) },
                onOpenMenuConfig = { showDrawerVisibilityDialog = true }
            )
        }

        ru.mesh.expressive.ui.components.LessonDetailBottomSheet(viewModel = viewModel)
        ru.mesh.expressive.ui.components.MarkDetailBottomSheet(viewModel = viewModel)
        ru.mesh.expressive.ui.components.HomeworkDetailBottomSheet(viewModel = viewModel)
        ru.mesh.expressive.ui.components.TestExecutionWebViewDialog(viewModel = viewModel)
        CdzSolveOverlay(viewModel = viewModel)
        ru.mesh.expressive.ui.components.CdzResultOverlay(viewModel = viewModel)
        MoskvenokAutoQrOverlay(
            viewModel = viewModel,
            visible = showAutoMoskvenokQr,
            onDismiss = { showAutoMoskvenokQr = false }
        )

        if (showCdzStatsSheet) {
            ru.mesh.expressive.ui.components.CdzSolvedStatsBottomSheet(
                onOpenResult = { url, title ->
                    showCdzStatsSheet = false
                    viewModel.openCdzResult(url, title)
                },
                onDismiss = { showCdzStatsSheet = false },
            )
        }

        if (showOnboardingGuide && currentTab != MainTab.AUTH) {
            ru.mesh.expressive.ui.components.OnboardingGuideOverlay(
                menuRect = menuTargetRect,
                profileRect = profileTargetRect,
                dockRect = dockTargetRect,
                initialUpdatesEnabled = isAutoUpdatesEnabled,
                onUpdatesEnabledChange = { viewModel.toggleAutoUpdates(it) },
                onDismiss = { viewModel.completeOnboardingGuide() }
            )
        }

        availableUpdate?.let { release ->
            ru.mesh.expressive.ui.components.UpdateAvailableDialog(
                releaseInfo = release,
                onDismiss = { viewModel.dismissUpdateDialog(skipThisVersion = true) },
                onFallbackOpenBrowser = { targetUrl ->
                    try {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(targetUrl))
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                    viewModel.dismissUpdateDialog(skipThisVersion = false)
                }
            )
        }

        if (isTokenRefreshing && !isTokenRefreshOverlayDismissed) {
            TokenRefreshOverlay(
                onDismiss = { viewModel.dismissTokenRefreshOverlay() }
            )
        }

        if (showReAuthDialog) {
            ReAuthDialog(
                onDismiss = { viewModel.dismissReAuthDialog() },
                onReAuth = {
                    viewModel.dismissReAuthDialog()
                    viewModel.selectTab(MainTab.AUTH)
                }
            )
        }

        if (showDockTabsDialog) {
            val allAvailableTabs = remember(isGosuslugiProvider, isCollegeRegion) {
                MainTab.entries.filter {
                    it != MainTab.AUTH &&
                        !(it == MainTab.SOFT_SKILLS && isGosuslugiProvider) &&
                        !(it == MainTab.WORKBOOK && isGosuslugiProvider) &&
                        (isCollegeRegion || (it != MainTab.GRADEBOOK && it != MainTab.STUDENT_CARD))
                }
            }
            ru.mesh.expressive.ui.components.DockTabsEditorDialog(
                currentTabs = dockTabs,
                allAvailableTabs = allAvailableTabs,
                tabLabel = { ru.mesh.expressive.ui.components.mainTabMeta(it).third },
                tabIcon = { ru.mesh.expressive.ui.components.mainTabMeta(it).first },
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

        val pendingBrowserUrl by ru.mesh.expressive.data.local.InAppBrowserBus.pendingUrl.collectAsState()
        if (pendingBrowserUrl != null) {
            ru.mesh.expressive.ui.components.TelegramInAppBrowserDialog(
                initialUrl = pendingBrowserUrl,
                onDismiss = { ru.mesh.expressive.data.local.InAppBrowserBus.consume() }
            )
        }

        if (showDrawerVisibilityDialog) {
            val allDrawerTabs = remember(isGosuslugiProvider, isCollegeRegion) {
                ru.mesh.expressive.ui.components.buildAllDrawerTabs(
                    isCollegeRegion = isCollegeRegion,
                    isGosuslugiProvider = isGosuslugiProvider,
                    includeMoskvenok = true
                )
            }
            ru.mesh.expressive.ui.components.DrawerVisibilityDialog(
                visibleTabs = drawerVisibleTabs,
                allDrawerTabs = allDrawerTabs,
                tabLabel = { ru.mesh.expressive.ui.components.mainTabMeta(it).third },
                tabIcon = { ru.mesh.expressive.ui.components.mainTabMeta(it).first },
                onToggleTab = { tab, visible ->
                    viewModel.toggleDrawerTabVisibility(tab, visible)
                },
                onDismiss = { showDrawerVisibilityDialog = false },
                menuStyle = menuStyle,
                onSelectMenuStyle = { viewModel.setMenuStyle(it) }
            )
        }
    }
}

private fun tabTitle(tab: MainTab): String = when (tab) {
    MainTab.DASHBOARD -> "VibeДневник"
    MainTab.SCHEDULE -> "Расписание"
    MainTab.HOMEWORK -> "Задания"
    MainTab.MARKS -> "Оценки"
    MainTab.EXAMS -> "Портфолио и Экзамены"
    MainTab.PORTFOLIO -> "Портфолио и Экзамены"
    MainTab.GIFTS -> "Звезды и подарки"
    MainTab.CLASSMATES -> "Мой класс"
    MainTab.CIRCLES -> "Кружки и секции"
    MainTab.SOFT_SKILLS -> "Учебные навыки"
    MainTab.WORKBOOK -> "Электронная тетрадь"
    MainTab.SCHOOL_MAP -> "Карта школы"
MainTab.FRIEND_SCHEDULE -> "Расписание друга"
    MainTab.RATING -> "Рейтинг класса"
    MainTab.TOURNAMENTS -> "Звёздные турниры"
    MainTab.ATTENDANCE -> "Посещаемость и справки"
    MainTab.MEALS -> "Завтрак и обед"
    MainTab.MOSKVENOK -> "Карта «Москвёнок»"
    MainTab.EVENTS_FEED -> "Лента событий"
    MainTab.GRADEBOOK -> "Зачетная книжка"
    MainTab.STUDENT_CARD -> "Студенческий билет"
    MainTab.SETTINGS -> "Настройки"
    MainTab.AUTH -> "Авторизация"
}

@Composable
private fun TabScreenContent(
    tab: MainTab,
    viewModel: MeshMainViewModel,
    isMonetEnabled: Boolean,
    onToggleMonet: (Boolean) -> Unit
) {
    when (tab) {
        MainTab.DASHBOARD -> DashboardScreen(
            viewModel = viewModel,
            onNavigate = { viewModel.selectTab(it) }
        )
        MainTab.SCHEDULE -> ScheduleScreen(viewModel = viewModel)
        MainTab.HOMEWORK -> HomeworkScreen(viewModel = viewModel)
        MainTab.MARKS -> MarksScreen(viewModel = viewModel)
        MainTab.EXAMS -> PortfolioScreen(viewModel = viewModel, initialTabIndex = 3)
        MainTab.PORTFOLIO -> PortfolioScreen(viewModel = viewModel)
        MainTab.GIFTS -> GiftsScreen(viewModel = viewModel)
        MainTab.CLASSMATES -> ClassmatesScreen(viewModel = viewModel)
        MainTab.CIRCLES -> CirclesScreen(viewModel = viewModel)
        MainTab.SOFT_SKILLS -> SoftSkillsScreen(viewModel = viewModel)
        MainTab.WORKBOOK -> WorkbookScreen(viewModel = viewModel)
        MainTab.SCHOOL_MAP -> SchoolMapScreen(viewModel = viewModel)
MainTab.FRIEND_SCHEDULE -> FriendScheduleScreen(viewModel = viewModel)
        MainTab.RATING -> RatingScreen(viewModel = viewModel)
        MainTab.TOURNAMENTS -> TournamentsScreen(viewModel = viewModel)
        MainTab.ATTENDANCE -> AttendanceScreen(viewModel = viewModel)
        MainTab.MEALS -> MealsScreen(viewModel = viewModel)
        MainTab.MOSKVENOK -> MoskvenokScreen(viewModel = viewModel)
        MainTab.EVENTS_FEED -> EventsFeedScreen(viewModel = viewModel)
        MainTab.GRADEBOOK -> GradebookScreen(viewModel = viewModel)
        MainTab.STUDENT_CARD -> StudentCardScreen(viewModel = viewModel)
        MainTab.AUTH -> AuthScreen(
            viewModel = viewModel,
            onAuthSuccess = { viewModel.selectTab(MainTab.DASHBOARD) }
        )
        MainTab.SETTINGS -> SettingsScreen(
            viewModel = viewModel,
            isMonetEnabled = isMonetEnabled,
            onToggleMonet = onToggleMonet,
            onNavigateToAuth = { viewModel.selectTab(MainTab.AUTH) }
        )
    }
}

@Composable
private fun HeaderNotificationsBellIcon(
    hasUnread: Boolean,
    tint: Color
) {
    val motion = rememberExpressiveMotion()
    Box(contentAlignment = Alignment.Center) {
        Icon(
            imageVector = Icons.Rounded.Notifications,
            contentDescription = "Лента событий",
            tint = tint
        )
        AnimatedVisibility(
            visible = hasUnread,
            enter = fadeIn(motion.effectsFast()) + scaleIn(
                initialScale = 0.4f,
                animationSpec = motion.spatialFast()
            ),
            exit = fadeOut(motion.effectsFast()) + scaleOut(
                targetScale = 0.4f,
                animationSpec = motion.effectsFast()
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-1).dp, y = 1.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape)
                    .padding(1.5.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
            )
        }
    }
}

@Composable
private fun CdzSolveOverlay(viewModel: MeshMainViewModel) {
    val launch by viewModel.activeCdzSolve.collectAsState()
    val current = launch ?: return

    val batchQueue by viewModel.batchDateCdzQueue.collectAsState()
    val batchIndex by viewModel.batchDateCdzCurrentIndex.collectAsState()
    val hasNextBatch = batchQueue.size > 1 && batchIndex < batchQueue.lastIndex

    val context = LocalContext.current
    val application = (context.applicationContext as? android.app.Application)
        ?: (MeshApplication.appContext as? android.app.Application)
        ?: return

    val wallpaperPath by viewModel.wallpaperPath.collectAsState()
    val wallpaperDim by viewModel.wallpaperDim.collectAsState()
    val wallpaperBlur by viewModel.wallpaperBlur.collectAsState()
    val isDarkTheme = LocalIsDarkTheme.current
    val hasWallpaper = !wallpaperPath.isNullOrBlank()

    val solveViewModel: ru.mesh.expressive.feature.cdz.CdzSolveViewModel = viewModel(
        key = "cdz-solve-${current.nonce}",
        factory = ru.mesh.expressive.feature.cdz.CdzSolveViewModel.Factory(
            app = application,
            sessionManager = viewModel.sessionManager,
            url = current.url,
            refreshLaunchUrl = current.refreshLaunchUrl ?: { viewModel.refreshActiveTestLaunchUrl() },
            materialUuid = current.materialUuid,
            homeworkEntryId = current.homeworkEntryId,
        ),
    )

    androidx.compose.ui.window.Dialog(
        onDismissRequest = { viewModel.closeCdzSolve() },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                if (window != null) {
                    window.setDimAmount(0f)
                    @Suppress("DEPRECATION")
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !isDarkTheme
                        isAppearanceLightNavigationBars = !isDarkTheme
                    }
                }
            }
        }

        var dialogBoxSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
        val blurredWallpaperState = ru.mesh.expressive.ui.components.rememberBlurredWallpaperState(
            wallpaperPath = wallpaperPath,
            dimAlpha = wallpaperDim,
            blurRadius = wallpaperBlur,
            isDarkTheme = isDarkTheme,
            targetWidthPx = dialogBoxSize.width,
            targetHeightPx = dialogBoxSize.height,
        )

        CompositionLocalProvider(ru.mesh.expressive.ui.components.LocalBlurredWallpaper provides blurredWallpaperState) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (hasWallpaper) {
                            Color.Transparent
                        } else {
                            MaterialTheme.colorScheme.background.copy(alpha = 1f)
                        }
                    )
                    .onSizeChanged { dialogBoxSize = it },
            ) {
                if (hasWallpaper) {
                    ru.mesh.expressive.ui.components.WallpaperBackground(
                        wallpaperPath = wallpaperPath,
                        dimAlpha = wallpaperDim,
                        blurRadius = wallpaperBlur,
                        isDarkTheme = isDarkTheme,
                    )
                }
                ru.mesh.expressive.feature.cdz.CdzNativeScreen(
                    viewModel = solveViewModel,
                    title = current.title,
                    pageUrl = current.url,
                    hasWallpaper = hasWallpaper,
                    prefillAnswersText = current.prefillAnswersText,
                    autoApplyAndFinish = current.autoApplyAndFinish,
                    onClose = { viewModel.closeCdzSolve() },
                    onOpenResult = { url -> viewModel.openCdzResult(url, current.title) },
                    onOpenInBrowser = {
                        viewModel.closeCdzSolve()
                        viewModel.openTestExecutionWebView(current.url, current.title)
                    },
                    onOpenExternalBrowser = {
                        runCatching {
                            val intent = android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(current.url)
                            ).apply {
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    },
                )
                if (batchQueue.size > 1) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shadowElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Очередь ЦДЗ: ${batchIndex + 1} / ${batchQueue.size}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            if (hasNextBatch) {
                                Button(
                                    onClick = { viewModel.openNextBatchDateCdz() },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text("Следующий →", style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                TextButton(
                                    onClick = {
                                        viewModel.clearBatchDateCdz()
                                        viewModel.closeCdzSolve()
                                    },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("Готово", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DrawerMenuItem(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        label = {
            Text(
                text = label,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1
            )
        },
        selected = isSelected,
        onClick = onClick,
        modifier = modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        shape = PillShape,
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )
}

@Composable
fun ExpressiveFloatingDock(
    currentTab: MainTab,
    onTabSelected: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<MainTab> = listOf(MainTab.DASHBOARD, MainTab.SCHEDULE, MainTab.HOMEWORK, MainTab.MARKS),
    dockOpacity: Float = 1f,
    onSearchClick: (() -> Unit)? = null
) {
    val haptics = rememberExpressiveHaptics()
    val motion = rememberExpressiveMotion()
    val density = LocalDensity.current
    val tabEntries = remember(tabs) {
        tabs.map { tab ->
            val (activeIcon, inactiveIcon, label) = ru.mesh.expressive.ui.components.mainTabMeta(tab)
            Triple(tab, activeIcon to inactiveIcon, label)
        }
    }
    val tabEntriesState by rememberUpdatedState(tabEntries)

    val currentTabState by rememberUpdatedState(currentTab)
    val onTabSelectedState by rememberUpdatedState(onTabSelected)
    var dockWidth by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }

    val spatialSpring = remember(motion.springEnabled) { motion.spatialFast<Float>() }
    val dpSpring = remember(motion.springEnabled) { motion.spatialFast<androidx.compose.ui.unit.Dp>() }
    val sizeSpring = remember(motion.springEnabled) { motion.spatialFast<androidx.compose.ui.unit.IntSize>() }
    val colorSpring = remember(motion.springEnabled) { motion.effectsFast<Color>() }
    val effectFloatSpring = remember(motion.springEnabled) { motion.effectsFast<Float>() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onGloballyPositioned { coords ->
                        dockWidth = coords.size.width.toFloat()
                    }
                    .pointerInput(tabEntries.size) {
                        val dragThresholdPx = density.run { 10.dp.toPx() }
                        awaitPointerEventScope {
                            while (true) {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val touchStartX = down.position.x
                                var dragActive = false
                                var lastDraggedTab: MainTab? = null

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break

                                    val dx = change.position.x - touchStartX
                                    val uptime = change.uptimeMillis - down.uptimeMillis

                                    if (!dragActive && (uptime > 150L || kotlin.math.abs(dx) > dragThresholdPx)) {
                                        dragActive = true
                                        isDragging = true
                                        haptics.gestureStart()
                                    }

                                    if (dragActive) {
                                        change.consume()
                                        val entries = tabEntriesState
                                        if (dockWidth > 0f && entries.isNotEmpty()) {
                                            val slotWidth = dockWidth / entries.size.toFloat()
                                            val slotIndex = (change.position.x / slotWidth).toInt().coerceIn(0, entries.lastIndex)
                                            val targetTab = entries[slotIndex].first
                                            if (targetTab != lastDraggedTab) {
                                                lastDraggedTab = targetTab
                                                haptics.tabSwitch()
                                                onTabSelectedState(targetTab)
                                            }
                                        }
                                    }
                                }

                                if (dragActive) {
                                    isDragging = false
                                }
                            }
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabEntries.forEachIndexed { index, (tab, icons, label) ->
                    val isSelected = currentTab == tab
                    val isFirst = index == 0
                    val isLast = index == tabEntries.lastIndex

                    val segmentWeight by animateFloatAsState(
                        targetValue = if (isSelected) 2.1f else 1f,
                        animationSpec = spatialSpring,
                        label = "dockWeight_$index"
                    )
                    val startRadius by animateDpAsState(
                        targetValue = if (isSelected || isFirst) 28.dp else 12.dp,
                        animationSpec = dpSpring,
                        label = "dockStartRadius_$index"
                    )
                    val endRadius by animateDpAsState(
                        targetValue = if (isSelected || (isLast && onSearchClick == null)) 28.dp else 12.dp,
                        animationSpec = dpSpring,
                        label = "dockEndRadius_$index"
                    )
                    val isLiquidGlassSegment = ru.mesh.expressive.ui.components.LocalBlurredWallpaper.current.liquidGlass
                    val segmentEffectiveAlpha = if (isLiquidGlassSegment) (dockOpacity * 0.20f).coerceIn(0.08f, 0.24f) else dockOpacity.coerceIn(0.35f, 1f)
                    val containerColor by animateColorAsState(
                        targetValue = when {
                            isSelected && isLiquidGlassSegment -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                            isSelected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = segmentEffectiveAlpha)
                        },
                        animationSpec = colorSpring,
                        label = "dockBg_$index"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = when {
                            isSelected && isLiquidGlassSegment -> MaterialTheme.colorScheme.onSurface
                            isSelected -> MaterialTheme.colorScheme.onPrimary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = colorSpring,
                        label = "dockFg_$index"
                    )
                    val shadowElevation by animateDpAsState(
                        targetValue = when {
                            isSelected && isDragging -> 8.dp
                            isSelected -> 4.dp
                            else -> 1.dp
                        },
                        animationSpec = dpSpring,
                        label = "dockElev_$index"
                    )
                    val activeScale by animateFloatAsState(
                        targetValue = if (isSelected && isDragging) 1.045f else 1f,
                        animationSpec = spatialSpring,
                        label = "dockScale_$index"
                    )
                    val iconPopScale = remember { Animatable(1f) }
                    var wasSelected by remember { mutableStateOf(isSelected) }
                    LaunchedEffect(isSelected, motion.springEnabled) {
                        if (isSelected && !wasSelected && motion.springEnabled) {
                            iconPopScale.snapTo(0.84f)
                            iconPopScale.animateTo(
                                targetValue = 1f,
                                animationSpec = spatialSpring,
                                initialVelocity = 3.2f
                            )
                        } else if (!isSelected) {
                            iconPopScale.snapTo(1f)
                        }
                        wasSelected = isSelected
                    }
                    val tabInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }

                    val segmentShape = RoundedCornerShape(
                        topStart = startRadius,
                        bottomStart = startRadius,
                        topEnd = endRadius,
                        bottomEnd = endRadius
                    )

                    Surface(
                        modifier = Modifier
                            .weight(segmentWeight)
                            .fillMaxHeight()
                            .expressivePressMotion(
                                interactionSource = tabInteraction,
                                pressedScale = 0.95f
                            )
                            .graphicsLayer {
                                scaleX = activeScale
                                scaleY = activeScale
                            }
                            .then(
                                if (!isSelected || isLiquidGlassSegment) Modifier.liveDockBackdropBlur(segmentShape)
                                else Modifier
                            )
                            .clip(segmentShape)
                            .clickable(
                                interactionSource = tabInteraction,
                                indication = null
                            ) {
                                if (tab != currentTabState) {
                                    haptics.tabSwitch()
                                } else {
                                    haptics.tap()
                                }
                                onTabSelected(tab)
                            },
                        shape = segmentShape,
                        color = containerColor,
                        shadowElevation = if (dockOpacity >= 0.99f && !isLiquidGlassSegment) shadowElevation else 0.dp
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = if (isSelected) 12.dp else 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (isSelected) icons.first else icons.second,
                                    contentDescription = label,
                                    tint = contentColor,
                                    modifier = Modifier
                                        .size(if (isSelected) 20.dp else 22.dp)
                                        .graphicsLayer {
                                            scaleX = iconPopScale.value
                                            scaleY = iconPopScale.value
                                        }
                                )
                                AnimatedVisibility(
                                    visible = isSelected,
                                    enter = fadeIn(animationSpec = effectFloatSpring) +
                                        expandHorizontally(animationSpec = sizeSpring),
                                    exit = fadeOut(animationSpec = effectFloatSpring) +
                                        shrinkHorizontally(animationSpec = sizeSpring)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = contentColor,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (onSearchClick != null) {
                val searchShape = RoundedCornerShape(
                    topStart = 12.dp,
                    bottomStart = 12.dp,
                    topEnd = 28.dp,
                    bottomEnd = 28.dp
                )
                Surface(
                    onClick = {
                        haptics.tap()
                        onSearchClick()
                    },
                    modifier = Modifier
                        .width(54.dp)
                        .fillMaxHeight(),
                    shape = searchShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shadowElevation = 2.dp
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Поиск",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, widthDp = 412, heightDp = 390)
@Composable
fun ExpressiveDockRedesignPreview() {
    val greenMonet = darkColorScheme(
        primary = Color(0xFF8CD6A4),
        onPrimary = Color(0xFF00391D),
        primaryContainer = Color(0xFF0A522D),
        onPrimaryContainer = Color(0xFFA7F3BF),
        secondaryContainer = Color(0xFF284D37),
        onSecondaryContainer = Color(0xFFC6EBD0),
        background = Color(0xFF111411),
        surface = Color(0xFF111411),
        onSurface = Color(0xFFE1E3DF),
        onSurfaceVariant = Color(0xFFC1C9C0),
        surfaceContainer = Color(0xFF1D211D),
        surfaceContainerHigh = Color(0xFF232823),
        surfaceContainerHighest = Color(0xFF2F352F),
        outlineVariant = Color(0xFF414942),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005)
    )
    MaterialTheme(colorScheme = greenMonet) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Вариант 1: M3 Expressive Expanding Pill Dock
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Вариант 1: Капсула с раскрытием активного таба",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(62.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 6.dp,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.height(46.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
                                    Text("Расписание", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                            IconButton(onClick = {}) {
                                Icon(Icons.Rounded.Home, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box {
                                IconButton(onClick = {}) {
                                    Icon(Icons.Rounded.EditNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 8.dp, end = 8.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                            IconButton(onClick = {}) {
                                Icon(Icons.Rounded.Grade, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                // Вариант 2: Сбалансированная капсула (все подписи)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Вариант 2: Сбалансированная капсула (все подписи)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 6.dp,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val items = listOf(
                                Triple("Главная", Icons.Rounded.Home, false),
                                Triple("Уроки", Icons.Rounded.CalendarToday, true),
                                Triple("ДЗ", Icons.Rounded.EditNote, false),
                                Triple("Оценки", Icons.Rounded.Grade, false)
                            )
                            items.forEach { (label, icon, active) ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .height(30.dp)
                                            .width(56.dp)
                                            .clip(CircleShape)
                                            .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Вариант 3: M3 Expressive Morphing Connected Dock (без общей оболочки, зазор 4dp, морфинг углов и цвета)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Вариант 3: M3 Connected Morphing Dock (сегменты + бейджи)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Главная (внешний левый край 28dp, внутренний 12dp)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = 12.dp, bottomEnd = 12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Home, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                            }
                        }
                        // Активный таб — полная пилюля в primary + onPrimary (расширенный)
                        Surface(
                            modifier = Modifier
                                .weight(2.1f)
                                .fillMaxHeight(),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            shadowElevation = 4.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Уроки", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
                            }
                        }
                        // Задания (внутренний 12dp + бейдж)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.EditNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 8.dp, end = 10.dp)
                                        .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                        Text("3", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onError)
                                    }
                                }
                            }
                        }
                        // Оценки (внешний правый край 28dp, внутренний 12dp)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 28.dp, bottomEnd = 28.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Grade, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, widthDp = 412, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun SegmentedDockWithSearchPreview() {
    ru.mesh.expressive.ui.theme.MeshExpressiveTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveFloatingDock(
                    currentTab = MainTab.DASHBOARD,
                    onTabSelected = {},
                    onSearchClick = {}
                )
                ExpressiveFloatingDock(
                    currentTab = MainTab.HOMEWORK,
                    onTabSelected = {},
                    onSearchClick = {}
                )
            }
        }
    }
}
