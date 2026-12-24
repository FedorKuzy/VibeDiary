package ru.mesh.expressive.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.*
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import ru.mesh.expressive.data.remote.RegionRegistry
import ru.mesh.expressive.service.CdzAutoFinishService
import ru.mesh.expressive.ui.theme.ExpressiveBottomSheetShape
import ru.mesh.expressive.ui.theme.MeshExpressiveTheme
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.expressiveSheetSegmentShape
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.MarksNotificationManager
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestExecutionWebViewDialog(viewModel: MeshMainViewModel) {
    val activeUrl by viewModel.activeTestExecutionUrl.collectAsState()
    val activeTitle by viewModel.activeTestExecutionTitle.collectAsState()
    val activeWorkId by viewModel.activeTestExecutionWorkId.collectAsState()
    val activePrefillAnswers by viewModel.activeTestPrefillAnswers.collectAsState()
    val questPackQueue by viewModel.questPackQueue.collectAsState()
    val questPackTotalCount by viewModel.questPackTotalCount.collectAsState()
    val profile by viewModel.studentProfile.collectAsState()
    val context = LocalContext.current

    if (activeUrl != null) {
        val targetUrl = activeUrl!!
        var progress by remember { mutableIntStateOf(0) }
        var isPageLoading by remember { mutableStateOf(true) }
        var webViewRef by remember { mutableStateOf<WebView?>(null) }
        var loadErrorText by remember(targetUrl) { mutableStateOf<String?>(null) }
        var autoDnsProxyRetried by remember(targetUrl) { mutableStateOf(false) }
        val coroutineScope = rememberCoroutineScope()

        DisposableEffect(targetUrl) {
            onDispose {
                ru.mesh.expressive.util.WebViewDnsProxy.disable()
            }
        }
        val pendingAutofillNonceRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
        val pendingAutoFinishNonceRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
        val pendingWebChatNonceRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
        val pendingPackageNonceRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
        val pendingNativeListNonceRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
        val pendingQuestCollectNonceRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
        val pendingNativeSubmitMap = remember { java.util.concurrent.ConcurrentHashMap<String, List<String>>() }
        var cachedTasksStructure by remember(targetUrl) { mutableStateOf("") }
        var pendingWebChatExport by remember { mutableStateOf<PendingCdzExportData?>(null) }
        var savedPackageResult by remember { mutableStateOf<ru.mesh.expressive.util.CdzSavedPackageResult?>(null) }

        var isBuildingPackage by remember(targetUrl) { mutableStateOf(false) }
        var isCollectingPackItem by remember(targetUrl) { mutableStateOf(false) }
        var showAutofillDialog by remember { mutableStateOf(false) }
        var initialAutofillText by remember(targetUrl, activePrefillAnswers) {
            mutableStateOf(activePrefillAnswers.orEmpty())
        }
        var confirmAnswersEnabled by remember { mutableStateOf(viewModel.sessionManager.cdzConfirmAnswers) }
        var systemStyleEnabled by remember { mutableStateOf(viewModel.sessionManager.cdzSystemStyleEnabled) }
        var webDarkCssEnabled by remember { mutableStateOf(false) }
        var nativeListTasks by remember(targetUrl) { mutableStateOf<List<CdzNativeTaskUi>>(emptyList()) }
        var nativeImageUriByTag by remember(targetUrl) { mutableStateOf<Map<String, Uri>>(emptyMap()) }
        var isLoadingNativeList by remember(targetUrl) { mutableStateOf(false) }
        val draftScopeKey = remember(targetUrl, activeTitle) {
            "${targetUrl.substringBefore("?")}|${activeTitle.orEmpty()}"
        }
        val nativeDraftsMap = remember(draftScopeKey, activePrefillAnswers) {
            mutableStateMapOf<String, String>().apply {
                putAll(viewModel.sessionManager.getCdzDraftsMap(draftScopeKey))
                val prefill = activePrefillAnswers
                if (!prefill.isNullOrBlank()) {
                    CdzAnswerParser.parseAnswers(prefill).forEach { parsed ->
                        if (!containsKey(parsed.taskNumber) || get(parsed.taskNumber).isNullOrBlank()) {
                            put(parsed.taskNumber, parsed.rawAnswer)
                        }
                    }
                }
            }
        }
        val nativeSubmittedTasks = remember(targetUrl) { mutableStateListOf<String>() }
        var showTimerDialog by remember { mutableStateOf(false) }
        var pendingTimerMinutes by remember { mutableStateOf<Int?>(null) }
        val timerRemainingSeconds by CdzAutoFinishService.remainingSeconds.collectAsState()
        val isAutoFinishingInBackground by CdzAutoFinishService.isFinishingInProgress.collectAsState()
        val pendingFinishToken by CdzAutoFinishService.pendingFinishToken.collectAsState()
        var showOverflowMenu by remember { mutableStateOf(false) }

        val colorScheme = MaterialTheme.colorScheme
        val isDarkSystemTheme = colorScheme.background.luminance() < 0.5f
        val latestWebDarkCssEnabled by rememberUpdatedState(webDarkCssEnabled)
        val latestSystemStyleEnabled by rememberUpdatedState(systemStyleEnabled)
        val latestIsDarkTheme by rememberUpdatedState(isDarkSystemTheme)
        val latestColorScheme by rememberUpdatedState(colorScheme)

        val timerNotifPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            val mins = pendingTimerMinutes
            pendingTimerMinutes = null
            if (mins != null) {
                CdzAutoFinishService.start(context, mins, activeTitle.orEmpty())
                val msg = if (granted) {
                    "Таймер ЦДЗ запущен на $mins мин (работает в фоне)"
                } else {
                    "Таймер ЦДЗ запущен на $mins мин (работает в фоне; разрешите уведомления для статуса)"
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }

        val startAutoFinishTimer: (Int) -> Unit = { mins ->
            val clampedMins = mins.coerceIn(1, 180)
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                MarksNotificationManager.hasNotificationPermission(context)
            ) {
                CdzAutoFinishService.start(context, clampedMins, activeTitle.orEmpty())
                Toast.makeText(
                    context,
                    "Таймер ЦДЗ запущен на $clampedMins мин (работает в фоне)",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                pendingTimerMinutes = clampedMins
                timerNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val closeExecutionAndCleanup: () -> Unit = {
            CdzAutoFinishService.cancel(context)
            viewModel.closeTestExecution()
        }

        val readClipboardText: () -> String = {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cm?.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
                } else {
                    ""
                }
            }.getOrDefault("")
        }

        val triggerWebChatExtraction = {
            val wv = webViewRef
            if (wv == null) {
                Toast.makeText(context, "Страница ЦДЗ ещё загружается", Toast.LENGTH_SHORT).show()
            } else {
                val nonce = UUID.randomUUID().toString()
                pendingWebChatNonceRef.set(nonce)
                wv.evaluateJavascript(buildCdzExtractionJs(nonce), null)
            }
        }

        val triggerPackageCollageExtraction = {
            val wv = webViewRef
            if (wv == null) {
                Toast.makeText(context, "Страница ЦДЗ ещё загружается", Toast.LENGTH_SHORT).show()
            } else if (!isBuildingPackage) {
                isBuildingPackage = true
                Toast.makeText(context, "Собираем все задания и коллажи...", Toast.LENGTH_SHORT).show()
                val nonce = UUID.randomUUID().toString()
                pendingPackageNonceRef.set(nonce)
                wv.evaluateJavascript(buildCdzExtractionJs(nonce), null)
            }
        }

        val triggerNativeListExtraction = {
            val wv = webViewRef
            if (wv == null) {
                Toast.makeText(context, "Страница ЦДЗ ещё загружается", Toast.LENGTH_SHORT).show()
            } else {
                isLoadingNativeList = true
                val nonce = UUID.randomUUID().toString()
                pendingNativeListNonceRef.set(nonce)
                wv.evaluateJavascript(buildCdzExtractionJs(nonce), null)
            }
        }

        val triggerCollectToPack: () -> Unit = {
            val wv = webViewRef
            if (wv == null) {
                Toast.makeText(context, "Страница ЦДЗ ещё загружается", Toast.LENGTH_SHORT).show()
            } else if (!isCollectingPackItem) {
                isCollectingPackItem = true
                val nonce = UUID.randomUUID().toString()
                pendingQuestCollectNonceRef.set(nonce)
                wv.evaluateJavascript(buildCdzExtractionJs(nonce), null)
            }
        }

        LaunchedEffect(pendingFinishToken, targetUrl) {
            val token = pendingFinishToken ?: return@LaunchedEffect
            if (!CdzAutoFinishService.consumeFinishToken(token)) return@LaunchedEffect
            val wv = webViewRef
            if (wv != null) {
                runCatching {
                    wv.onResume()
                    wv.resumeTimers()
                }
                val nonce = UUID.randomUUID().toString()
                pendingAutoFinishNonceRef.set(nonce)
                wv.evaluateJavascript(buildCdzAutoFinishJs(nonce), null)
            } else {
                CdzAutoFinishService.markCompleted(context, triggered = false)
                Toast.makeText(context, "Время вышло, но страница ЦДЗ не готова", Toast.LENGTH_SHORT).show()
            }
        }

        LaunchedEffect(webViewRef, systemStyleEnabled, isPageLoading, questPackQueue.isEmpty()) {
            if (systemStyleEnabled && questPackQueue.isEmpty() && !isPageLoading && webViewRef != null && nativeListTasks.isEmpty()) {
                delay(350L)
                triggerNativeListExtraction()
            }
        }

        LaunchedEffect(webViewRef, targetUrl, isPageLoading, questPackQueue.size) {
            if (questPackQueue.isEmpty() || isPageLoading || webViewRef == null) return@LaunchedEffect
            val wv = webViewRef ?: return@LaunchedEffect
            delay(750L)
            repeat(6) { attempt ->
                if (questPackQueue.isEmpty()) return@LaunchedEffect
                if (attempt == 1) {
                    wv.evaluateJavascript(buildCdzTryClickStartJs(), null)
                    delay(1200L)
                }
                if (!isCollectingPackItem) {
                    isCollectingPackItem = true
                    val nonce = UUID.randomUUID().toString()
                    pendingQuestCollectNonceRef.set(nonce)
                    wv.evaluateJavascript(buildCdzExtractionJs(nonce), null)
                }
                delay(1100L)
            }
        }

        LaunchedEffect(webViewRef, webDarkCssEnabled, isDarkSystemTheme, colorScheme) {
            val wv = webViewRef ?: return@LaunchedEffect
            applyCdzSystemStyleToWebView(
                webView = wv,
                enabled = webDarkCssEnabled,
                isDarkTheme = isDarkSystemTheme,
                colorScheme = colorScheme
            )
        }

        Dialog(
            onDismissRequest = closeExecutionAndCleanup,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            androidx.activity.compose.BackHandler {
                closeExecutionAndCleanup()
            }
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                containerColor = MaterialTheme.colorScheme.background.copy(alpha = 1f),
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = activeTitle ?: "Выполнение задания",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        navigationIcon = {
                            ExpressiveIconButton(tooltipText = "Закрыть", onClick = closeExecutionAndCleanup) {
                                Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                            }
                        },
                        actions = {
                            ExpressiveIconButton(
                                tooltipText = "Коллаж (по 4 фото), фото, .txt и промпт в буфер",
                                onClick = { triggerPackageCollageExtraction() }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = "Коллаж и промпт ЦДЗ",
                                    tint = if (isBuildingPackage) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                )
                            }
                            ExpressiveIconButton(tooltipText = "Подставить ответы", onClick = {
                                if (initialAutofillText.isBlank()) {
                                    initialAutofillText = readClipboardText()
                                }
                                showAutofillDialog = true
                            }) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Подставить ответы")
                            }
                            ExpressiveIconButton(
                                tooltipText = if (systemStyleEnabled) "Вернуться в веб-версию МЭШ" else "Системный стиль (список)",
                                onClick = {
                                    val next = !systemStyleEnabled
                                    systemStyleEnabled = next
                                    viewModel.sessionManager.cdzSystemStyleEnabled = next
                                    if (next) {
                                        triggerNativeListExtraction()
                                    }
                                    Toast.makeText(
                                        context,
                                        if (next) "Системный список ЦДЗ включён" else "Веб-версия ЦДЗ включена",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ViewAgenda,
                                    contentDescription = "Системный стиль ЦДЗ",
                                    tint = if (systemStyleEnabled) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                )
                            }
                            ExpressiveIconButton(
                                tooltipText = if (timerRemainingSeconds != null) {
                                    "Таймер ЦДЗ: ${formatTimerDuration(timerRemainingSeconds ?: 0)}"
                                } else {
                                    "Добавить время выполнения ЦДЗ"
                                },
                                onClick = { showTimerDialog = true }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = "Добавить время выполнения ЦДЗ",
                                    tint = if (timerRemainingSeconds != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        LocalContentColor.current
                                    }
                                )
                            }
                            Box {
                                ExpressiveIconButton(tooltipText = "Ещё", onClick = { showOverflowMenu = true }) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "Ещё")
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (systemStyleEnabled) "Веб-версия МЭШ" else "Системный стиль (список)"
                                            )
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.ViewAgenda, contentDescription = null) },
                                        trailingIcon = if (systemStyleEnabled) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                        } else null,
                                        onClick = {
                                            showOverflowMenu = false
                                            val next = !systemStyleEnabled
                                            systemStyleEnabled = next
                                            viewModel.sessionManager.cdzSystemStyleEnabled = next
                                            if (next) triggerNativeListExtraction()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Цветовая адаптация веб-страницы") },
                                        leadingIcon = { Icon(Icons.Rounded.DarkMode, contentDescription = null) },
                                        trailingIcon = if (webDarkCssEnabled) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                        } else null,
                                        onClick = {
                                            showOverflowMenu = false
                                            webDarkCssEnabled = !webDarkCssEnabled
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Добавить этот тест в пакет") },
                                        leadingIcon = { Icon(Icons.Rounded.Assignment, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            triggerCollectToPack()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Коллаж (по 4 фото) + .txt + промпт") },
                                        leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            triggerPackageCollageExtraction()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Решить в веб-чате (без ключа)") },
                                        leadingIcon = { Icon(Icons.Rounded.OpenInBrowser, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            triggerWebChatExtraction()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Обновить") },
                                        leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            webViewRef?.reload()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Открыть в браузере") },
                                        leadingIcon = { Icon(Icons.Rounded.OpenInBrowser, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            try {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                                                context.startActivity(intent)
                                            } catch (_: Exception) {}
                                        }
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    if (isAutoFinishingInBackground) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Завершаем ЦДЗ (нажимаем кнопки подтверждения)...",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { CdzAutoFinishService.cancel(context) },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("Стоп", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    if (timerRemainingSeconds != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Автозавершение через ${formatTimerDuration(timerRemainingSeconds ?: 0)} (фон активен)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalButton(
                                    onClick = { CdzAutoFinishService.addSeconds(context, 60) },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("+1 мин", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(
                                    onClick = { CdzAutoFinishService.cancel(context) },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("Отмена", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    if (questPackQueue.isNotEmpty()) {
                        val stepNum = (questPackTotalCount - questPackQueue.size + 1).coerceAtLeast(1)
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Сбор пакета ($stepNum/${questPackTotalCount.coerceAtLeast(stepNum)}): ${activeTitle.orEmpty()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalButton(
                                    onClick = {
                                        webViewRef?.evaluateJavascript(buildCdzTryClickStartJs(), null)
                                        triggerCollectToPack()
                                    },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("Собрать", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(
                                    onClick = { viewModel.skipCurrentQueuedQuest() },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("Пропустить", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(
                                    onClick = { viewModel.cancelQuestPackCollection() },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("Стоп", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    } else if (!activePrefillAnswers.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Ответы из пакета загружены — проверьте и вставьте в тест",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        val parsed = CdzAnswerParser.parseAnswers(initialAutofillText)
                                        val wv = webViewRef
                                        if (parsed.isEmpty()) {
                                            showAutofillDialog = true
                                        } else if (wv == null) {
                                            Toast.makeText(context, "Страница ЦДЗ ещё загружается", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val nonce = UUID.randomUUID().toString()
                                            pendingAutofillNonceRef.set(nonce)
                                            wv.evaluateJavascript(
                                                buildCdzAutofillJs(
                                                    nonce = nonce,
                                                    answers = parsed,
                                                    confirmAnswers = confirmAnswersEnabled
                                                ),
                                                null
                                            )
                                        }
                                    },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("Подставить", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    webViewRef = this
                                    layoutParams = android.view.ViewGroup.LayoutParams(
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                    )

                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        loadWithOverviewMode = true
                                        useWideViewPort = true
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        setSupportMultipleWindows(true)
                                        javaScriptCanOpenWindowsAutomatically = true
                                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                        userAgentString = settings.userAgentString
                                            .replace("; wv", "")
                                            .replace("wv)", ")")
                                    }

                                    // Setup cookies strictly matching official LessonMaterial WebView
                                    val cookieManager = CookieManager.getInstance()
                                    cookieManager.setAcceptCookie(true)
                                    cookieManager.setAcceptThirdPartyCookies(this, true)

                                    addJavascriptInterface(
                                        object {
                                            @JavascriptInterface
                                            fun onTasksExtracted(nonce: String?, payloadJson: String?) {
                                                val expectedPackage = pendingPackageNonceRef.get()
                                                if (!nonce.isNullOrBlank() && nonce == expectedPackage) {
                                                    pendingPackageNonceRef.compareAndSet(expectedPackage, null)
                                                    coroutineScope.launch {
                                                        try {
                                                            val pkgRes = buildAndSaveCdzCollagePackage(
                                                                context = ctx,
                                                                rawPayloadJson = payloadJson,
                                                                fallbackTitle = activeTitle.orEmpty(),
                                                                fallbackUrl = targetUrl
                                                            )
                                                            pkgRes.onSuccess { resultPkg ->
                                                                withContext(Dispatchers.Main) {
                                                                    cachedTasksStructure = resultPkg.promptText
                                                                    val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                                    clipboard.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", resultPkg.promptText))
                                                                    savedPackageResult = resultPkg
                                                                }
                                                            }.onFailure { err ->
                                                                withContext(Dispatchers.Main) {
                                                                    Toast.makeText(
                                                                        ctx,
                                                                        err.message ?: "Не удалось собрать пакет ЦДЗ",
                                                                        Toast.LENGTH_SHORT
                                                                    ).show()
                                                                }
                                                            }
                                                        } finally {
                                                            withContext(Dispatchers.Main) {
                                                                isBuildingPackage = false
                                                            }
                                                        }
                                                    }
                                                    return
                                                }

                                                val expectedWebChat = pendingWebChatNonceRef.get()
                                                if (!nonce.isNullOrBlank() && nonce == expectedWebChat) {
                                                    pendingWebChatNonceRef.compareAndSet(expectedWebChat, null)
                                                    coroutineScope.launch {
                                                        val extracted = extractCdzPayloadExportData(
                                                            context = ctx,
                                                            rawPayloadJson = payloadJson,
                                                            fallbackTitle = activeTitle.orEmpty(),
                                                            fallbackUrl = targetUrl
                                                        )
                                                        extracted.onSuccess { exportData ->
                                                            withContext(Dispatchers.Main) {
                                                                cachedTasksStructure = exportData.formattedText
                                                                val prompt = buildWebChatSolvePrompt(exportData.formattedText)
                                                                val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                                clipboard.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", prompt))
                                                                pendingWebChatExport = exportData
                                                            }
                                                        }.onFailure { err ->
                                                            withContext(Dispatchers.Main) {
                                                                Toast.makeText(
                                                                    ctx,
                                                                    err.message ?: "Не удалось извлечь задания",
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                            }
                                                        }
                                                    }
                                                    return
                                                }

                                                val expectedNative = pendingNativeListNonceRef.get()
                                                if (!nonce.isNullOrBlank() && nonce == expectedNative) {
                                                    pendingNativeListNonceRef.compareAndSet(expectedNative, null)
                                                    val rawJson = payloadJson.orEmpty()
                                                    coroutineScope.launch(Dispatchers.IO) {
                                                        val parsedTasks = parseNativeCdzTasksFromPayload(rawJson)
                                                        val imgsJson = runCatching {
                                                            org.json.JSONObject(rawJson).optJSONArray("images")
                                                        }.getOrNull()
                                                        val imgUris = if (imgsJson != null && imgsJson.length() > 0) {
                                                            prepareCdzImagesForClipboard(ctx, imgsJson, targetUrl)
                                                                .prepared.associate { it.tag to it.uri }
                                                        } else emptyMap()
                                                        withContext(Dispatchers.Main) {
                                                            nativeListTasks = parsedTasks
                                                            if (imgUris.isNotEmpty()) nativeImageUriByTag = imgUris
                                                            isLoadingNativeList = false
                                                        }
                                                    }
                                                    return
                                                }

                                                val expectedQuestCollect = pendingQuestCollectNonceRef.get()
                                                if (!nonce.isNullOrBlank() && nonce == expectedQuestCollect) {
                                                    pendingQuestCollectNonceRef.compareAndSet(expectedQuestCollect, null)
                                                    coroutineScope.launch {
                                                        try {
                                                            val extracted = extractCdzPayloadExportData(
                                                                context = ctx,
                                                                rawPayloadJson = payloadJson,
                                                                fallbackTitle = activeTitle.orEmpty(),
                                                                fallbackUrl = targetUrl
                                                            )
                                                            extracted.onSuccess { exportData ->
                                                                val isAutoQueue = viewModel.questPackQueue.value.isNotEmpty()
                                                                if (isAutoQueue && exportData.taskCount <= 0) {
                                                                    return@onSuccess
                                                                }
                                                                val imageBytesList = withContext(Dispatchers.IO) {
                                                                    exportData.preparedImages.mapNotNull { img ->
                                                                        val b = runCatching {
                                                                            ctx.contentResolver.openInputStream(img.uri)?.use { it.readBytes() }
                                                                        }.getOrNull() ?: return@mapNotNull null
                                                                        ru.mesh.expressive.util.QuestPackImage(
                                                                            fileName = img.fileName,
                                                                            tag = img.tag,
                                                                            bytes = b,
                                                                            taskNumbers = img.taskNumbers
                                                                        )
                                                                    }
                                                                }
                                                                val resolvedId = activeWorkId ?: "${targetUrl.substringBefore("?")}|${exportData.title}"
                                                                val entry = ru.mesh.expressive.util.QuestPackEntry(
                                                                    workId = resolvedId,
                                                                    title = exportData.title.ifBlank { activeTitle.orEmpty() },
                                                                    launchUrl = targetUrl,
                                                                    taskCount = exportData.taskCount,
                                                                    formattedTasksText = exportData.formattedText,
                                                                    images = imageBytesList
                                                                )
                                                                withContext(Dispatchers.Main) {
                                                                    viewModel.recordCollectedQuestEntryAndAdvance(entry)
                                                                    if (!isAutoQueue) {
                                                                        Toast.makeText(
                                                                            ctx,
                                                                            "Добавлено в пакет: ${entry.title} (заданий: ${entry.taskCount})",
                                                                            Toast.LENGTH_SHORT
                                                                        ).show()
                                                                    }
                                                                }
                                                            }.onFailure { err ->
                                                                if (viewModel.questPackQueue.value.isEmpty()) {
                                                                    withContext(Dispatchers.Main) {
                                                                        Toast.makeText(
                                                                            ctx,
                                                                            err.message ?: "Задания на странице не найдены",
                                                                            Toast.LENGTH_SHORT
                                                                        ).show()
                                                                    }
                                                                }
                                                            }
                                                        } finally {
                                                            withContext(Dispatchers.Main) {
                                                                isCollectingPackItem = false
                                                            }
                                                        }
                                                    }
                                                    return
                                                }
                                            }

                                            @JavascriptInterface
                                            fun onAutofillCompleted(nonce: String?, filledCount: Int, totalCount: Int) {
                                                val expected = pendingAutofillNonceRef.get()
                                                val submittedNums = if (!nonce.isNullOrBlank()) pendingNativeSubmitMap.remove(nonce) else null
                                                if (submittedNums != null) {
                                                    coroutineScope.launch(Dispatchers.Main) {
                                                        if (filledCount > 0) {
                                                            submittedNums.forEach { n ->
                                                                if (n !in nativeSubmittedTasks) nativeSubmittedTasks.add(n)
                                                            }
                                                            Toast.makeText(ctx, "Ответы отправлены в МЭШ ($filledCount)", Toast.LENGTH_SHORT).show()
                                                        } else {
                                                            Toast.makeText(ctx, "Не удалось автоматически подставить на странице — проверьте веб-версию", Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                }
                                                if (nonce.isNullOrBlank() || nonce != expected) return
                                                pendingAutofillNonceRef.compareAndSet(expected, null)
                                                coroutineScope.launch(Dispatchers.Main) {
                                                    val msg = if (filledCount > 0) {
                                                        "Подставлено полей/вариантов: $filledCount из $totalCount (проверьте перед отправкой)"
                                                    } else {
                                                        "Подходящие поля на странице не найдены — откройте подстановку для ручной проверки"
                                                    }
                                                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                                                }
                                            }

                                            @JavascriptInterface
                                            fun onAutoFinishResult(nonce: String?, clicked: Boolean) {
                                                val expected = pendingAutoFinishNonceRef.get()
                                                if (nonce.isNullOrBlank() || nonce != expected) return
                                                pendingAutoFinishNonceRef.compareAndSet(expected, null)
                                                CdzAutoFinishService.markCompleted(ctx, clicked)
                                                coroutineScope.launch(Dispatchers.Main) {
                                                    val msg = if (clicked) {
                                                        "Время вышло: тест завершён"
                                                    } else {
                                                        "Время вышло, но кнопка завершения не найдена"
                                                    }
                                                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        },
                                        "MeshCdzBridge"
                                    )

                                val token = viewModel.sessionManager.authToken?.replace("Bearer ", "")?.trim() ?: ""
                                val contingentGuid = profile.contingentGuid.trim()

                                val activeRegion = viewModel.sessionManager.getActiveRegion()
                                val cookieOps = mutableListOf<Pair<String, String>>()
                                if (token.isNotBlank()) {
                                    val rolePair = if (activeRegion.isCollege) "2:32" else "2:1"
                                    val cookieTargets = listOf(
                                        activeRegion.apiSchoolUrl,
                                        activeRegion.apiBaseUrl,
                                        "https://school.mos.ru",
                                        "https://uchebnik.mos.ru"
                                    ).distinct()
                                    val cookieList = buildList {
                                        add("aupd_token=$token")
                                        add("aupd_current_role=$rolePair")
                                        if (contingentGuid.isNotBlank()) {
                                            add("student_person_id=$contingentGuid")
                                        }
                                    }
                                    cookieTargets.forEach { targetUrlStr ->
                                        val targetHost = Uri.parse(targetUrlStr).host.orEmpty().lowercase()
                                        val cookieDomain = listOf(
                                            "mos.ru",
                                            "mosreg.ru",
                                            "tatar.ru",
                                            "admoblkaluga.ru",
                                            "05edu.ru",
                                            "72to.ru",
                                            "yanao.ru",
                                            "edu35.ru",
                                            "mso51.ru",
                                            "tvobr.ru",
                                            "edurb.ru"
                                        ).firstOrNull { root ->
                                            targetHost == root || targetHost.endsWith(".$root")
                                        }?.let { ".$it" }
                                        val domainAttr = if (cookieDomain != null) "Domain=$cookieDomain; " else ""
                                        // Очищаем auth_token и token (и с Domain, и host-only), чтобы test_player.js не уводил на /catalogue?waitingForLogin
                                        cookieOps.add(targetUrlStr to "auth_token=; Path=/; Max-Age=0")
                                        cookieOps.add(targetUrlStr to "token=; Path=/; Max-Age=0")
                                        if (domainAttr.isNotEmpty()) {
                                            cookieOps.add(targetUrlStr to "auth_token=; ${domainAttr}Path=/; Max-Age=0")
                                            cookieOps.add(targetUrlStr to "token=; ${domainAttr}Path=/; Max-Age=0")
                                        }
                                        cookieList.forEach { cookie ->
                                            cookieOps.add(targetUrlStr to "$cookie; ${domainAttr}Path=/; Secure")
                                        }
                                    }
                                }

                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                            val reqUri = request?.url ?: return false
                                            val scheme = reqUri.scheme.orEmpty().lowercase()
                                            if (scheme == "http" || scheme == "https") {
                                                return false
                                            }
                                            if (scheme in setOf("file", "content", "javascript", "data", "intent")) {
                                                return true
                                            }
                                            return try {
                                                val intent = Intent(Intent.ACTION_VIEW, reqUri).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                ctx.startActivity(intent)
                                                true
                                            } catch (_: Exception) {
                                                true
                                            }
                                        }

                                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                            isPageLoading = true
                                            loadErrorText = null
                                            pendingAutofillNonceRef.set(null)
                                            pendingAutoFinishNonceRef.set(null)
                                            pendingWebChatNonceRef.set(null)
                                            pendingPackageNonceRef.set(null)
                                            isBuildingPackage = false
                                            view?.evaluateJavascript(buildCdzNetworkHookJs(), null)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            isPageLoading = false
                                            view?.evaluateJavascript(buildCdzNetworkHookJs(), null)
                                            if (view != null) {
                                                applyCdzSystemStyleToWebView(
                                                    webView = view,
                                                    enabled = latestWebDarkCssEnabled,
                                                    isDarkTheme = latestIsDarkTheme,
                                                    colorScheme = latestColorScheme
                                                )
                                                if (latestSystemStyleEnabled) {
                                                    view.postDelayed({ triggerNativeListExtraction() }, 650L)
                                                }
                                            }
                                        }

                                        override fun onReceivedSslError(
                                            view: WebView?,
                                            handler: SslErrorHandler?,
                                            error: SslError?
                                        ) {
                                            handler?.cancel()
                                            isPageLoading = false
                                            val failedHost = error?.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                                            loadErrorText = "Ошибка SSL-сертификата${if (!failedHost.isNullOrBlank()) " для $failedHost" else ""}. Проверьте дату/время или подключение."
                                        }

                                    override fun onReceivedHttpError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        errorResponse: WebResourceResponse?
                                    ) {
                                        val status = errorResponse?.statusCode ?: 0
                                        if (status >= 400) {
                                            ru.mesh.expressive.util.RegionDiagnosticsLog.log(
                                                "CDZ_WEBVIEW",
                                                "HTTP $status on ${request?.url?.host.orEmpty()}${request?.url?.encodedPath.orEmpty()}"
                                            )
                                            if (request?.isForMainFrame == true) {
                                                isPageLoading = false
                                                loadErrorText = "Сервер МЭШ вернул HTTP $status для ${request.url.host ?: "страницы"}"
                                            }
                                        }
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            isPageLoading = false
                                            val desc = error?.description?.toString().orEmpty()
                                            val code = error?.errorCode ?: -1
                                            val host = request.url?.host.orEmpty()
                                            ru.mesh.expressive.util.RegionDiagnosticsLog.log(
                                                "CDZ_WEBVIEW",
                                                "onReceivedError code=$code desc=$desc host=$host"
                                            )
                                            val isNameLookupErr = code == ERROR_HOST_LOOKUP ||
                                                desc.contains("ERR_NAME_NOT_RESOLVED", ignoreCase = true)
                                            if (isNameLookupErr && !autoDnsProxyRetried) {
                                                autoDnsProxyRetried = true
                                                if (viewModel.sessionManager.bypassVpnForNetwork) {
                                                    ru.mesh.expressive.MeshApplication.bindPhysicalNetwork(ctx.applicationContext)
                                                }
                                                if (ru.mesh.expressive.util.WebViewDnsProxy.enableIfSupported(ctx)) {
                                                    loadErrorText = null
                                                    isPageLoading = true
                                                    view?.post { view.reload() }
                                                    return
                                                }
                                            }
                                            loadErrorText = when {
                                                isNameLookupErr ->
                                                    "Не удалось разрешить адрес $host ($desc). Если включён VPN или «Частный DNS» (DoT), добавьте приложение в исключения VPN или временно отключите Частный DNS в настройках Android."
                                                desc.contains("ERR_ACCESS_DENIED", ignoreCase = true) ||
                                                    desc.contains("ERR_TIMED_OUT", ignoreCase = true) ||
                                                    desc.contains("ERR_CONNECTION", ignoreCase = true) ->
                                                    "Нет доступа к ${host.ifBlank { "серверу МЭШ" }} ($desc). Если включён VPN или блокировщик сети, добавьте приложение в исключения и повторите попытку."
                                                desc.isNotBlank() ->
                                                    "Не удалось открыть страницу: $desc"
                                                else ->
                                                    "Не удалось открыть страницу (код $code)"
                                            }
                                        }
                                    }
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                        if (newProgress >= 100) isPageLoading = false
                                    }

                                    override fun onCreateWindow(
                                        view: WebView?,
                                        isDialog: Boolean,
                                        isUserGesture: Boolean,
                                        resultMsg: android.os.Message?
                                    ): Boolean {
                                        val mainView = view ?: return false
                                        val hitExtra = mainView.hitTestResult.extra
                                        if (!hitExtra.isNullOrBlank() &&
                                            (hitExtra.startsWith("http://") || hitExtra.startsWith("https://"))
                                        ) {
                                            mainView.loadUrl(hitExtra)
                                            return false
                                        }
                                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                        val tempWebView = WebView(mainView.context)
                                        var handled = false
                                        val forwardToMain: (String?) -> Unit = { newUrl ->
                                            if (!handled && !newUrl.isNullOrBlank() && newUrl != "about:blank") {
                                                handled = true
                                                mainView.post { mainView.loadUrl(newUrl) }
                                                tempWebView.post { tempWebView.destroy() }
                                            }
                                        }
                                        tempWebView.webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(
                                                wv: WebView?,
                                                request: WebResourceRequest?
                                            ): Boolean {
                                                val reqUrl = request?.url?.toString()
                                                forwardToMain(reqUrl)
                                                return true
                                            }

                                            override fun onPageStarted(
                                                wv: WebView?,
                                                url: String?,
                                                favicon: Bitmap?
                                            ) {
                                                forwardToMain(url)
                                            }
                                        }
                                        transport.webView = tempWebView
                                        resultMsg.sendToTarget()
                                        return true
                                    }
                                }

                                if (cookieOps.isEmpty()) {
                                    loadUrl(targetUrl)
                                } else {
                                    var remaining = cookieOps.size
                                    var started = false
                                    val triggerLoad = {
                                        if (!started) {
                                            started = true
                                            cookieManager.flush()
                                            loadUrl(targetUrl)
                                        }
                                    }
                                    cookieOps.forEach { (u, c) ->
                                        cookieManager.setCookie(u, c) {
                                            remaining -= 1
                                            if (remaining <= 0) {
                                                triggerLoad()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    )

                    if (loadErrorText != null) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Страница не загрузилась",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = loadErrorText!!,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(onClick = {
                                        loadErrorText = null
                                        webViewRef?.reload()
                                    }) {
                                        Text("Повторить")
                                    }
                                    OutlinedButton(onClick = {
                                        try {
                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                                            context.startActivity(intent)
                                        } catch (_: Exception) {}
                                    }) {
                                        Text("В браузере")
                                    }
                                }
                            }
                        }
                    }

                        if (isPageLoading && progress < 100) {
                            LinearProgressIndicator(
                                progress = { progress / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (systemStyleEnabled && questPackQueue.isEmpty() && loadErrorText == null) {
                            CdzNativeListView(
                                tasks = nativeListTasks,
                                imageUriByTag = nativeImageUriByTag,
                                draftMap = nativeDraftsMap,
                                submittedTasks = nativeSubmittedTasks.toSet(),
                                isLoading = isLoadingNativeList || isPageLoading,
                                sessionManager = viewModel.sessionManager,
                                onRefreshTasks = triggerNativeListExtraction,
                                onSwitchToWebView = {
                                    systemStyleEnabled = false
                                    viewModel.sessionManager.cdzSystemStyleEnabled = false
                                },
                                onDraftUpdated = {
                                    viewModel.sessionManager.saveCdzDraftsMap(draftScopeKey, nativeDraftsMap.toMap())
                                },
                                onSubmitSingleTask = { taskNum, parsedList ->
                                    val wv = webViewRef
                                    if (wv == null) {
                                        Toast.makeText(context, "Страница ЦДЗ ещё не готова", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val nonce = UUID.randomUUID().toString()
                                        pendingNativeSubmitMap[nonce] = listOf(taskNum)
                                        wv.evaluateJavascript(
                                            buildCdzAutofillJs(nonce, parsedList, confirmAnswers = true),
                                            null
                                        )
                                    }
                                },
                                onSubmitAllFilled = { parsedAll ->
                                    val wv = webViewRef
                                    if (wv == null) {
                                        Toast.makeText(context, "Страница ЦДЗ ещё не готова", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val nonce = UUID.randomUUID().toString()
                                        pendingNativeSubmitMap[nonce] = parsedAll.map { it.taskNumber }
                                        wv.evaluateJavascript(
                                            buildCdzAutofillJs(nonce, parsedAll, confirmAnswers = true),
                                            null
                                        )
                                    }
                                },
                                onFinishTest = {
                                    val wv = webViewRef
                                    if (wv != null) {
                                        val nonce = UUID.randomUUID().toString()
                                        pendingAutoFinishNonceRef.set(nonce)
                                        wv.evaluateJavascript(buildCdzAutoFinishJs(nonce), null)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            if (showAutofillDialog) {
                CdzAnswerAutofillDialog(
                    initialText = initialAutofillText,
                    onReadClipboard = readClipboardText,
                    onOpenWebChat = {
                        showAutofillDialog = false
                        triggerWebChatExtraction()
                    },
                    defaultConfirmAnswers = confirmAnswersEnabled,
                    onApplyAnswers = { parsedAnswers, confirmAnswers ->
                        confirmAnswersEnabled = confirmAnswers
                        viewModel.sessionManager.cdzConfirmAnswers = confirmAnswers
                        showAutofillDialog = false
                        val wv = webViewRef
                        if (wv == null) {
                            Toast.makeText(context, "Страница ЦДЗ ещё не загружена", Toast.LENGTH_SHORT).show()
                        } else {
                            val nonce = UUID.randomUUID().toString()
                            pendingAutofillNonceRef.set(nonce)
                            wv.evaluateJavascript(
                                buildCdzAutofillJs(
                                    nonce = nonce,
                                    answers = parsedAnswers,
                                    confirmAnswers = confirmAnswers
                                ),
                                null
                            )
                        }
                    },
                    onDismiss = { showAutofillDialog = false }
                )
            }

            if (showTimerDialog) {
                CdzExecutionTimerDialog(
                    remainingSeconds = timerRemainingSeconds,
                    onSetMinutes = { mins ->
                        startAutoFinishTimer(mins)
                    },
                    onAddMinutes = { extraMins ->
                        CdzAutoFinishService.addSeconds(context, extraMins * 60)
                        Toast.makeText(context, "Добавлено +$extraMins мин", Toast.LENGTH_SHORT).show()
                    },
                    onCancelTimer = {
                        CdzAutoFinishService.cancel(context)
                        Toast.makeText(context, "Таймер ЦДЗ остановлен", Toast.LENGTH_SHORT).show()
                    },
                    onDismiss = { showTimerDialog = false }
                )
            }
        }

        pendingWebChatExport?.let { webChatData ->
            CdzWebChatPickerDialog(
                exportData = webChatData,
                onCopyImagesAndPrompt = {
                    val promptText = buildWebChatSolvePrompt(webChatData.formattedText)
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", promptText))
                    Toast.makeText(context, "Промпт скопирован в буфер", Toast.LENGTH_SHORT).show()
                },
                onSaveImagesToGallery = {
                    coroutineScope.launch {
                        val saved = saveCollagesOnlyForExportData(context, webChatData)
                        val msg = if (saved > 0) {
                            "Сохранено коллажей в галерею: $saved шт. (Pictures/MeshExpressive)"
                        } else {
                            "Не удалось сохранить коллажи"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                onSelectChat = { target ->
                    val promptText = buildWebChatSolvePrompt(webChatData.formattedText)
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", promptText))
                    pendingWebChatExport = null
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
                    }.onFailure {
                        Toast.makeText(context, "Не удалось открыть ${target.displayName}", Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { pendingWebChatExport = null }
            )
        }

        savedPackageResult?.let { pkgResult ->
            CdzPackageReadyDialog(
                result = pkgResult,
                onCopyPromptAgain = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", pkgResult.promptText))
                    Toast.makeText(context, "Промпт скопирован в буфер", Toast.LENGTH_SHORT).show()
                },
                onOpenWebChat = { target ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", pkgResult.promptText))
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
                    }.onFailure {
                        Toast.makeText(context, "Не удалось открыть ${target.displayName}", Toast.LENGTH_SHORT).show()
                    }
                },
                onOpenAutofill = {
                    savedPackageResult = null
                    val clip = readClipboardText()
                    if (clip.isNotBlank()) initialAutofillText = clip
                    showAutofillDialog = true
                },
                onDismiss = { savedPackageResult = null }
            )
        }
    }
}

@Composable
fun AiCopyTasksIcon(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(26.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Assignment,
            contentDescription = "Скопировать задания",
            modifier = Modifier
                .size(20.dp)
                .align(Alignment.TopStart)
        )
        Box(
            modifier = Modifier
                .size(13.dp)
                .align(Alignment.BottomEnd)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(9.dp)
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun AiCopyTasksIconPreview() {
    MaterialTheme {
        Surface(modifier = Modifier.padding(16.dp)) {
            AiCopyTasksIcon()
        }
    }
}

private data class PreparedCdzImage(
    val uri: Uri,
    val fileName: String,
    val tag: String = "",
    val taskNumbers: List<String> = emptyList()
)

private data class PendingCdzExportData(
    val title: String = "",
    val formattedText: String,
    val taskCount: Int,
    val preparedImages: List<PreparedCdzImage>,
    val failedCount: Int
)

private val cdzImageOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
}

private suspend fun extractCdzPayloadExportData(
    context: Context,
    rawPayloadJson: String?,
    fallbackTitle: String,
    fallbackUrl: String,
    skipImages: Boolean = false
): Result<PendingCdzExportData> {
    if (rawPayloadJson.isNullOrBlank() || rawPayloadJson == "null") {
        return Result.failure(IllegalArgumentException("Не удалось извлечь задания со страницы"))
    }
    val root = runCatching { JSONObject(rawPayloadJson) }.getOrNull()
        ?: return Result.failure(IllegalArgumentException("Ошибка разбора данных со страницы"))

    val tasksArr = root.optJSONArray("tasks")
    val rawText = root.optString("rawText", "")
    if ((tasksArr == null || tasksArr.length() == 0) && rawText.isBlank()) {
        return Result.failure(IllegalStateException("На текущей странице задания не найдены"))
    }

    val imageDescriptors = root.optJSONArray("images") ?: JSONArray()
    val pageUrl = root.optString("url").ifBlank { fallbackUrl }
    val imagePrepResult = if (skipImages) {
        PreparedCdzImagesResult(emptyList(), emptyList())
    } else {
        withContext(Dispatchers.IO) {
            prepareCdzImagesForClipboard(context, imageDescriptors, pageUrl)
        }
    }
    val preparedImages = imagePrepResult.prepared

    val title = root.optString("title").ifBlank { fallbackTitle }
    val tasksGsonArray = tasksArr?.let {
        runCatching { com.google.gson.JsonParser.parseString(it.toString()).asJsonArray }.getOrNull()
    }
    val formattedText = formatStructuredCdzText(
        title = title,
        tasks = tasksGsonArray,
        rawText = rawText,
        copiedImagesCount = preparedImages.size,
        failedImageLinks = imagePrepResult.failedLinks
    )
    return Result.success(
        PendingCdzExportData(
            title = title,
            formattedText = formattedText,
            taskCount = tasksArr?.length() ?: 0,
            preparedImages = preparedImages,
            failedCount = imagePrepResult.failedLinks.size
        )
    )
}

private suspend fun saveCollagesOnlyForExportData(
    context: Context,
    exportData: PendingCdzExportData
): Int = withContext(Dispatchers.IO) {
    val inputs = exportData.preparedImages.mapIndexedNotNull { idx, img ->
        val bytes = runCatching {
            context.contentResolver.openInputStream(img.uri)?.use { it.readBytes() }
        }.getOrNull()
        if (bytes != null && bytes.isNotEmpty()) {
            ru.mesh.expressive.util.CdzCollageImageInput(
                bytes = bytes,
                fileName = img.fileName,
                tag = img.tag.ifBlank { "Изображение ${idx + 1}" },
                taskNumbers = img.taskNumbers,
                optionLabel = ru.mesh.expressive.util.CdzCollageAndPackageHelper.inferOptionLabelFromTag(img.tag)
            )
        } else {
            null
        }
    }
    val allLabels = ru.mesh.expressive.util.CdzCollageAndPackageHelper.buildCellLabels(inputs)
    val groups = ru.mesh.expressive.util.CdzCollageAndPackageHelper.chunkIntoCollageGroups(inputs, maxPerCollage = 4)
    val stamp = System.currentTimeMillis()
    var saved = 0
    var offset = 0
    groups.forEachIndexed { gIdx, grp ->
        val groupLabels = allLabels.subList(offset, (offset + grp.size).coerceAtMost(allLabels.size))
        val gen = ru.mesh.expressive.util.CdzCollageAndPackageHelper.renderPhotoCollage(
            group = grp,
            startGlobalIndex = offset,
            collageIndex = gIdx + 1,
            totalCollages = groups.size,
            stamp = stamp,
            precomputedLabels = groupLabels
        ) ?: return@forEachIndexed
        offset += grp.size
        try {
            val out = java.io.ByteArrayOutputStream()
            gen.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            if (ru.mesh.expressive.util.CdzCollageAndPackageHelper.saveCollageToGallery(
                    context = context,
                    bytes = out.toByteArray(),
                    fileName = gen.fileName
                ) != null
            ) {
                saved++
            }
        } finally {
            gen.bitmap.recycle()
        }
    }
    saved
}

private suspend fun buildAndSaveCdzCollagePackage(
    context: Context,
    rawPayloadJson: String?,
    fallbackTitle: String,
    fallbackUrl: String
): Result<ru.mesh.expressive.util.CdzSavedPackageResult> = withContext(Dispatchers.IO) {
    val exportData = extractCdzPayloadExportData(
        context = context,
        rawPayloadJson = rawPayloadJson,
        fallbackTitle = fallbackTitle,
        fallbackUrl = fallbackUrl
    ).getOrElse { return@withContext Result.failure(it) }

    val stamp = System.currentTimeMillis()
    ru.mesh.expressive.util.CdzCollageAndPackageHelper.cleanupLegacyLooseOriginals(context)
    val collageInputs = mutableListOf<ru.mesh.expressive.util.CdzCollageImageInput>()

    exportData.preparedImages.forEachIndexed { idx, img ->
        val bytes = runCatching {
            context.contentResolver.openInputStream(img.uri)?.use { it.readBytes() }
        }.getOrNull()
        if (bytes != null && ru.mesh.expressive.util.CdzCollageAndPackageHelper.isUsableRasterImage(bytes)) {
            collageInputs += ru.mesh.expressive.util.CdzCollageImageInput(
                bytes = bytes,
                fileName = img.fileName,
                tag = img.tag.ifBlank { "Изображение ${idx + 1}" },
                taskNumbers = img.taskNumbers,
                optionLabel = ru.mesh.expressive.util.CdzCollageAndPackageHelper.inferOptionLabelFromTag(img.tag)
            )
        }
    }

    val originalsZipName = if (collageInputs.isNotEmpty()) {
        ru.mesh.expressive.util.CdzCollageAndPackageHelper.saveOriginalsZipToDownloads(
            context = context,
            fileName = "cdz_originals_$stamp.zip",
            items = collageInputs
        )
    } else {
        null
    }

    val allCellLabels = ru.mesh.expressive.util.CdzCollageAndPackageHelper.buildCellLabels(collageInputs)
    val groups = ru.mesh.expressive.util.CdzCollageAndPackageHelper.chunkIntoCollageGroups(collageInputs, maxPerCollage = 4)
    val collageCellGroups = mutableListOf<List<String>>()
    val collageNames = mutableListOf<String>()
    var collageSaved = 0
    var globalOffset = 0

    groups.forEachIndexed { gIdx, group ->
        val groupLabels = allCellLabels.subList(
            globalOffset,
            (globalOffset + group.size).coerceAtMost(allCellLabels.size)
        )
        val generated = ru.mesh.expressive.util.CdzCollageAndPackageHelper.renderPhotoCollage(
            group = group,
            startGlobalIndex = globalOffset,
            collageIndex = gIdx + 1,
            totalCollages = groups.size,
            stamp = stamp,
            precomputedLabels = groupLabels
        ) ?: return@forEachIndexed
        globalOffset += group.size
        collageCellGroups += generated.cellLabels
        try {
            val pngOut = java.io.ByteArrayOutputStream()
            generated.bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
            val savedUri = ru.mesh.expressive.util.CdzCollageAndPackageHelper.saveCollageToGallery(
                context = context,
                bytes = pngOut.toByteArray(),
                fileName = generated.fileName,
                mimeType = "image/png"
            )
            if (savedUri != null) {
                collageSaved++
                collageNames += generated.fileName
            }
        } finally {
            generated.bitmap.recycle()
        }
    }

    val promptText = ru.mesh.expressive.util.CdzCollageAndPackageHelper.buildAiPackagePrompt(
        formattedTasksText = exportData.formattedText,
        collageCellGroups = collageCellGroups,
        originalImagesCount = collageInputs.size
    )
    val txtContent = ru.mesh.expressive.util.CdzCollageAndPackageHelper.buildTxtFileContent(
        title = exportData.title,
        promptText = promptText
    )
    val txtName = ru.mesh.expressive.util.CdzCollageAndPackageHelper.saveTasksTextFileToDownloads(
        context = context,
        fileName = "cdz_tasks_$stamp.txt",
        content = txtContent
    )

    Result.success(
        ru.mesh.expressive.util.CdzSavedPackageResult(
            taskCount = exportData.taskCount,
            originalSavedCount = collageInputs.size,
            collageSavedCount = collageSaved,
            collageNames = collageNames,
            originalsZipName = originalsZipName,
            txtFileName = txtName,
            promptText = promptText
        )
    )
}

@Composable
private fun CdzPackageReadyDialog(
    result: ru.mesh.expressive.util.CdzSavedPackageResult,
    onCopyPromptAgain: () -> Unit,
    onOpenWebChat: (CdzWebChatTarget) -> Unit,
    onOpenAutofill: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        icon = {
            Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Пакет ЦДЗ готов", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (result.collageSavedCount > 0) {
                        "Промпт скопирован в буфер обмена — просто вставьте в любой чат ИИ и прикрепите коллажи из галереи."
                    } else {
                        "Картинок в заданиях нет, поэтому пустой коллаж не создавался. Промпт уже в буфере обмена."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Собрано заданий: ${result.taskCount}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (result.collageSavedCount > 0) {
                            Text(
                                text = "Коллажи в Галерее (по 4 фото): ${result.collageSavedCount} -> Pictures/MeshExpressive",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (!result.originalsZipName.isNullOrBlank()) {
                            Text(
                                text = "Оригиналы (${result.originalSavedCount} шт. в ZIP): Downloads/MeshExpressive/${result.originalsZipName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!result.txtFileName.isNullOrBlank()) {
                            Text(
                                text = "Текстовый файл: Downloads/MeshExpressive/${result.txtFileName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onCopyPromptAgain,
                        shape = PillShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Промпт", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenAutofill,
                        shape = PillShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Подставить", maxLines = 1)
                    }
                }

                Text(
                    text = "Быстро открыть чат ИИ в браузере:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        CdzWebChatTarget.DEEPSEEK,
                        CdzWebChatTarget.CHATGPT,
                        CdzWebChatTarget.GEMINI
                    ).forEach { target ->
                        OutlinedButton(
                            onClick = { onOpenWebChat(target) },
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(target.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, shape = PillShape) {
                Text("Готово")
            }
        }
    )
}

enum class CdzWebChatTarget(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val url: String
) {
    CHATGPT("chatgpt", "ChatGPT", "chat.openai / chatgpt.com", "https://chatgpt.com/"),
    DEEPSEEK("deepseek", "DeepSeek", "Бесплатный чат DeepSeek", "https://chat.deepseek.com/"),
    GEMINI("gemini", "Gemini", "Google Gemini в браузере", "https://gemini.google.com/app"),
    ALICE("alice", "Алиса (Yandex)", "YandexGPT на русском", "https://alice.yandex.ru/"),
    QWEN("qwen", "Qwen Chat", "Бесплатный Qwen без регистрации", "https://chat.qwen.ai/");
}

fun buildWebChatSolvePrompt(formattedTasksText: String): String = buildString {
    appendLine("Реши школьные задания ЦДЗ. В САМОМ КОНЦЕ ответа выведи ТОЛЬКО готовые ответы внутри одного моноширинного блока кода (```text ... ```) без звёздочек, LaTeX и пояснений — одна строка на номер:")
    appendLine("```text")
    appendLine("1) a")
    appendLine("2) b, c")
    appendLine("3) 1-b, 2-a")
    appendLine("4) слово1; слово2")
    appendLine("5) 42")
    appendLine("```")
    appendLine()
    append(formattedTasksText)
}

@Composable
private fun CdzWebChatPickerDialog(
    exportData: PendingCdzExportData,
    onCopyImagesAndPrompt: () -> Unit,
    onSaveImagesToGallery: () -> Unit,
    onSelectChat: (CdzWebChatTarget) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
        icon = {
            Icon(
                imageVector = Icons.Rounded.OpenInBrowser,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Веб-чат ИИ (без ключа)", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val summaryText = if (exportData.taskCount > 0) {
                    "Промпт (заданий: ${exportData.taskCount}) скопирован в буфер обмена. Выберите чат, вставьте текст, а полученный список «1) a» верните в «Подставить ответы»."
                } else {
                    "Текст заданий скопирован в буфер обмена. Выберите веб-чат и вставьте промпт."
                }
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (exportData.preparedImages.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "В задании найдены фото (${exportData.preparedImages.size} шт.)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onSaveImagesToGallery,
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("В галерею", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onCopyImagesAndPrompt,
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("В буфер", maxLines = 1)
                                }
                            }
                        }
                    }
                }

                CdzWebChatTarget.entries.forEach { target ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectChat(target) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = target.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = target.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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

private data class PreparedCdzImagesResult(
    val prepared: List<PreparedCdzImage>,
    val failedLinks: List<Pair<String, String>>
)

private fun prepareCdzImagesForClipboard(
    context: Context,
    imagesArray: JSONArray,
    refererUrl: String
): PreparedCdzImagesResult {
    if (imagesArray.length() == 0) return PreparedCdzImagesResult(emptyList(), emptyList())
    val dir = File(context.cacheDir, "cdz_clipboard").apply {
        mkdirs()
        // Чистим устаревшие временные изображения (> 1 часа)
        val cutoff = System.currentTimeMillis() - 3600_000L
        listFiles()?.forEach { f -> if (f.lastModified() < cutoff) runCatching { f.delete() } }
    }

    val result = mutableListOf<PreparedCdzImage>()
    val failedLinks = mutableListOf<Pair<String, String>>()
    val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull()
    val limit = minOf(imagesArray.length(), 32)
    val stamp = System.currentTimeMillis()
    val browserUa = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    for (i in 0 until limit) {
        val item = imagesArray.optJSONObject(i) ?: continue
        val dataUrl = item.optString("dataUrl", "")
        val url = item.optString("url", "")
        val tag = item.optString("tag", "Изображение ${i + 1}").ifBlank { "Изображение ${i + 1}" }
        val taskNumbers = buildList {
            val arr = item.optJSONArray("tasks")
            if (arr != null) {
                for (ti in 0 until arr.length()) {
                    val v = arr.opt(ti)?.toString()?.trim().orEmpty()
                    if (v.isNotBlank()) add(v)
                }
            }
        }

        var bytes: ByteArray? = null
        var ext = "png"

        if (dataUrl.startsWith("data:", ignoreCase = true) && dataUrl.contains(";base64,")) {
            val mimePart = dataUrl.substringAfter("data:").substringBefore(";base64,").lowercase()
            val b64 = dataUrl.substringAfter(";base64,").trim()
            ext = mimeToExt(mimePart)
            bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
        }

        if (bytes == null && url.startsWith("https://")) {
            try {
                val parsedUri = Uri.parse(url)
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Referer", refererUrl)
                    .header("User-Agent", browserUa)
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                if (RegionRegistry.isKnownSchoolHost(parsedUri.host.orEmpty())) {
                    val cookies = listOfNotNull(
                        cookieManager?.getCookie(url)?.takeIf { it.isNotBlank() },
                        cookieManager?.getCookie(refererUrl)?.takeIf { it.isNotBlank() },
                        cookieManager?.getCookie("https://uchebnik.mos.ru")?.takeIf { it.isNotBlank() },
                        cookieManager?.getCookie("https://school.mos.ru")?.takeIf { it.isNotBlank() }
                    ).firstOrNull()
                    if (!cookies.isNullOrBlank()) {
                        reqBuilder.header("Cookie", cookies)
                    }
                }
                cdzImageOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (resp.isSuccessful && !contentType.contains("text/html")) {
                        ext = mimeToExt(contentType, fallbackUrl = url)
                        bytes = resp.body?.bytes()
                    }
                }
            } catch (_: Exception) {
            }
        }

        val finalBytes = bytes
        var saved = false
        val isSvgMimeOrUrl = ext.equals("svg", ignoreCase = true) ||
            url.substringBefore('?').endsWith(".svg", ignoreCase = true) ||
            dataUrl.startsWith("data:image/svg", ignoreCase = true)
        if (!isSvgMimeOrUrl &&
            finalBytes != null &&
            ru.mesh.expressive.util.CdzCollageAndPackageHelper.isUsableRasterImage(finalBytes)
        ) {
            val file = File(dir, "cdz_img_${stamp}_${i + 1}.$ext")
            try {
                file.writeBytes(finalBytes)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                result.add(
                    PreparedCdzImage(
                        uri = uri,
                        fileName = file.name,
                        tag = tag,
                        taskNumbers = taskNumbers
                    )
                )
                saved = true
            } catch (_: Exception) {
            }
        }
        val skippedTinyOrSvg = isSvgMimeOrUrl || (finalBytes != null && !ru.mesh.expressive.util.CdzCollageAndPackageHelper.isTextOrVectorPayload(finalBytes))
        if (!saved && !skippedTinyOrSvg && (url.startsWith("http://") || url.startsWith("https://"))) {
            failedLinks.add(tag to url)
        }
    }
    return PreparedCdzImagesResult(prepared = result, failedLinks = failedLinks)
}

private fun mimeToExt(mime: String, fallbackUrl: String = ""): String {
    return when {
        mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
        mime.contains("webp") -> "webp"
        mime.contains("gif") -> "gif"
        mime.contains("png") -> "png"
        fallbackUrl.contains(".jpg", ignoreCase = true) || fallbackUrl.contains(".jpeg", ignoreCase = true) -> "jpg"
        fallbackUrl.contains(".webp", ignoreCase = true) -> "webp"
        fallbackUrl.contains(".gif", ignoreCase = true) -> "gif"
        else -> "png"
    }
}

private fun formatOptionLabel(index: Int): String {
    return if (index < 26) {
        ('a' + index).toString()
    } else {
        (index + 1).toString()
    }
}

private fun humanizeAnswerType(rawType: String): String {
    return when (rawType) {
        "answer/single" -> "Выбор одного варианта"
        "answer/multiple" -> "Выбор нескольких вариантов"
        "answer/number" -> "Числовой ответ"
        "answer/number/interval" -> "Числовой интервал"
        "answer/string" -> "Краткий текстовый ответ"
        "answer/string/multiple" -> "Несколько текстовых ответов"
        "answer/free" -> "Свободный развёрнутый ответ"
        "answer/order" -> "Установление порядка"
        "answer/order/multiple" -> "Упорядочивание по группам"
        "answer/groups" -> "Распределение по группам"
        "answer/match" -> "Сопоставление (пары)"
        "answer/match/timeline" -> "Хронология / сопоставление дат"
        "answer/match/rebus" -> "Ребус / сопоставление"
        "answer/table" -> "Заполнение таблицы"
        "answer/grid" -> "Сетка / таблица"
        "answer/inline/choice/single" -> "Выбор в тексте (выпадающие списки)"
        "answer/gap/match/text" -> "Заполнение пропусков из списка"
        "answer/gap/text/input" -> "Ввод ответа в пропуски текста"
        "answer/color/match" -> "Цветовое выделение текста"
        "answer/gap/match/text/image" -> "Сопоставление текста и изображения"
        "answer/text/line_highlighting/match" -> "Выделение фрагментов текста"
        "answer/gap/match/background/image" -> "Метки на изображении"
        "answer/gap/match/background/image/selection" -> "Выбор областей на изображении"
        else -> rawType.ifBlank { "Задание" }
    }
}

private fun com.google.gson.JsonObject.str(key: String): String {
    val el = get(key) ?: return ""
    return if (el.isJsonNull) "" else runCatching { el.asString }.getOrDefault("")
}

private fun com.google.gson.JsonObject.arr(key: String): com.google.gson.JsonArray? {
    val el = get(key) ?: return null
    return if (el.isJsonArray) el.asJsonArray else null
}

private fun com.google.gson.JsonObject.obj(key: String): com.google.gson.JsonObject? {
    val el = get(key) ?: return null
    return if (el.isJsonObject) el.asJsonObject else null
}

private fun Color.toCssHex(): String {
    return String.format(Locale.US, "#%06X", this.toArgb() and 0xFFFFFF)
}

internal fun buildCdzSystemStyleJs(
    enabled: Boolean,
    isDarkTheme: Boolean,
    bgHex: String,
    surfaceHex: String,
    surfaceVariantHex: String,
    primaryHex: String,
    onPrimaryHex: String,
    onSurfaceHex: String,
    onSurfaceVariantHex: String,
    outlineHex: String
): String {
    if (!enabled) {
        return """
            (function() {
                function clearDoc(doc) {
                    if (!doc) return;
                    try {
                        var el = doc.getElementById('vibe-cdz-system-style');
                        if (el && el.parentNode) el.parentNode.removeChild(el);
                        if (doc.documentElement) {
                            doc.documentElement.removeAttribute('data-vibe-system-style');
                        }
                    } catch (e) {}
                }
                function visit(win, depth) {
                    if (!win || depth > 3) return;
                    try {
                        win.__meshSystemStyleCss = null;
                        clearDoc(win.document);
                        var frames = win.document ? win.document.querySelectorAll('iframe') : [];
                        for (var i = 0; i < frames.length; i++) {
                            try {
                                if (frames[i].contentWindow) visit(frames[i].contentWindow, depth + 1);
                            } catch (e) {}
                        }
                    } catch (e) {}
                }
                visit(window, 0);
            })();
        """.trimIndent()
    }

    val formulaFilterCss = if (isDarkTheme) {
        "img[data-tex], img[data-latex], .katex img { filter: invert(0.92) hue-rotate(180deg) !important; }"
    } else {
        ""
    }
    val colorSchemeVal = if (isDarkTheme) "dark" else "light"
    val css = """
        :root {
            color-scheme: $colorSchemeVal !important;
            --vibe-bg: $bgHex;
            --vibe-surface: $surfaceHex;
            --vibe-surface-var: $surfaceVariantHex;
            --vibe-primary: $primaryHex;
            --vibe-on-primary: $onPrimaryHex;
            --vibe-text: $onSurfaceHex;
            --vibe-muted: $onSurfaceVariantHex;
            --vibe-outline: $outlineHex;
        }
        html, body {
            background: var(--vibe-bg) !important;
            background-color: var(--vibe-bg) !important;
            color: var(--vibe-text) !important;
            font-family: system-ui, -apple-system, Roboto, "Segoe UI", sans-serif !important;
        }
        main, aside, header, footer, [role="dialog"], [role="alertdialog"],
        [class*="layout" i], [class*="Layout"], [class*="wrapper" i], [class*="Wrapper"],
        [class*="header" i], [class*="Header"], [class*="modal" i], [class*="Modal"],
        [class*="card" i]:not([data-color]):not([class*="color" i]),
        [class*="Card"]:not([data-color]),
        [class*="question" i]:not([class*="highlight" i]),
        [class*="Question"]:not([class*="highlight" i]) {
            background-color: var(--vibe-surface) !important;
            color: var(--vibe-text) !important;
            border-color: var(--vibe-outline) !important;
        }
        h1, h2, h3, h4, h5, p, label, li, th, td {
            color: var(--vibe-text) !important;
        }
        a {
            color: var(--vibe-primary) !important;
        }
        input:not([type="checkbox"]):not([type="radio"]):not([type="range"]),
        textarea, select {
            background-color: var(--vibe-surface-var) !important;
            color: var(--vibe-text) !important;
            border: 1.5px solid var(--vibe-outline) !important;
            border-radius: 12px !important;
        }
        input::placeholder, textarea::placeholder {
            color: var(--vibe-muted) !important;
            opacity: 0.85 !important;
        }
        button[aria-selected="true"], [role="tab"][aria-selected="true"],
        [class*="active" i][role="tab"], button[type="submit"] {
            background-color: var(--vibe-primary) !important;
            color: var(--vibe-on-primary) !important;
            border-color: var(--vibe-primary) !important;
        }
        $formulaFilterCss
    """.trimIndent()
    val safeCssLiteral = CdzAnswerParser.quoteJsString(css)

    return """
        (function() {
            var CSS_TEXT = $safeCssLiteral;
            function applyToWin(win, depth) {
                if (!win || depth > 3) return;
                try {
                    var doc = win.document;
                    if (!doc) return;
                    win.__meshSystemStyleCss = CSS_TEXT;
                    var head = doc.head || doc.documentElement;
                    if (head) {
                        var styleEl = doc.getElementById('vibe-cdz-system-style');
                        if (!styleEl) {
                            styleEl = doc.createElement('style');
                            styleEl.id = 'vibe-cdz-system-style';
                            head.appendChild(styleEl);
                        }
                        if (styleEl.textContent !== CSS_TEXT) {
                            styleEl.textContent = CSS_TEXT;
                        }
                        if (doc.documentElement) {
                            doc.documentElement.setAttribute('data-vibe-system-style', '1');
                        }
                    }
                    if (!win.__meshSystemStyleObserved && head && typeof MutationObserver !== 'undefined') {
                        win.__meshSystemStyleObserved = true;
                        var obs = new MutationObserver(function() {
                            if (win.__meshSystemStyleCss && !doc.getElementById('vibe-cdz-system-style')) {
                                var s = doc.createElement('style');
                                s.id = 'vibe-cdz-system-style';
                                s.textContent = win.__meshSystemStyleCss;
                                (doc.head || doc.documentElement).appendChild(s);
                            }
                        });
                        obs.observe(head, { childList: true });
                    }
                    var frames = doc.querySelectorAll('iframe');
                    for (var i = 0; i < frames.length; i++) {
                        try {
                            if (frames[i].contentWindow) applyToWin(frames[i].contentWindow, depth + 1);
                        } catch (e) {}
                    }
                } catch (e) {}
            }
            applyToWin(window, 0);
        })();
    """.trimIndent()
}

private fun applyCdzSystemStyleToWebView(
    webView: WebView,
    enabled: Boolean,
    isDarkTheme: Boolean,
    colorScheme: ColorScheme
) {
    runCatching {
        webView.settings.isAlgorithmicDarkeningAllowed = enabled && isDarkTheme
        webView.setBackgroundColor(
            if (enabled) colorScheme.background.toArgb() else android.graphics.Color.WHITE
        )
    }
    val js = buildCdzSystemStyleJs(
        enabled = enabled,
        isDarkTheme = isDarkTheme,
        bgHex = colorScheme.background.toCssHex(),
        surfaceHex = colorScheme.surfaceContainerLow.toCssHex(),
        surfaceVariantHex = colorScheme.surfaceContainerHigh.toCssHex(),
        primaryHex = colorScheme.primary.toCssHex(),
        onPrimaryHex = colorScheme.onPrimary.toCssHex(),
        onSurfaceHex = colorScheme.onSurface.toCssHex(),
        onSurfaceVariantHex = colorScheme.onSurfaceVariant.toCssHex(),
        outlineHex = colorScheme.outlineVariant.toCssHex()
    )
    webView.evaluateJavascript(js, null)
}

internal fun cleanCdzPromptNoise(raw: String): String {
    if (raw.isBlank()) return ""
    val noiseLineRegex = Regex(
        "^(?iu)(?:загрузка|загружаем|идет\\s+загрузка|идёт\\s+загрузка|загрузка\\s+данных|загрузка\\.{2,}|подождите(?:\\s+пожалуйста)?|пожалуйста,?\\s+подождите|loading(?:\\.{2,})?|выход|вопросы|ответить|проверить|далее|следующее(?:\\s+задание)?|предыдущее(?:\\s+задание)?|назад|завершить(?:\\s+тест|\\s+тестирование)?|очистить|сбросить|подтвердить|сохранить|показать\\s+подсказку|осталось\\s+времени|(?:формат\\s+ввода\\s*:\\s*)?nolimits)[\\s.!…:]*$"
    )
    val cleanedLines = raw.lineSequence()
        .map { line ->
            line.trim()
                .replace(
                    Regex("^(?iu)(?:(?:загрузка|загружаем|идет\\s+загрузка|идёт\\s+загрузка|загрузка\\s+данных|подождите(?:\\s+пожалуйста)?|loading)[.!…:\\s]+)(?=[А-ЯЁA-Z0-9«\"'(])"),
                    ""
                )
                .replace(
                    Regex("(?iu)(?:^|\\s)(?:загрузка|загружаем|идёт\\s+загрузка|идет\\s+загрузка|loading)(?:\\.{2,}|…)"),
                    " "
                )
                .replace(
                    Regex("(?iu)\\s+(?:ответить|проверить|далее|завершить(?:\\s+тест)?|загрузка|loading|(?:формат\\s+ввода\\s*:\\s*)?nolimits)[.!…:\\s]*$"),
                    ""
                )
                .trim()
        }
        .filterNot { line ->
            line.isNotEmpty() && noiseLineRegex.matches(line)
        }
        .joinToString("\n")
    return cleanedLines
        .replace(Regex("[ \\t]{2,}"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
}

internal fun formatStructuredCdzText(
    title: String,
    tasks: com.google.gson.JsonArray?,
    rawText: String,
    copiedImagesCount: Int,
    failedImageLinks: List<Pair<String, String>> = emptyList()
): String {
    val cleanTitle = cleanCdzPromptNoise(title)
    val cleanRawText = cleanCdzPromptNoise(rawText)
    val sb = StringBuilder()
    if (cleanTitle.isNotBlank()) {
        sb.appendLine("Задания ЦДЗ: $cleanTitle")
    } else {
        sb.appendLine("Задания ЦДЗ")
    }
    if (copiedImagesCount > 0) {
        sb.appendLine("Изображения в буфере обмена: $copiedImagesCount шт.")
    }

    if (tasks != null && tasks.size() > 0) {
        for (i in 0 until tasks.size()) {
            val t = tasks[i]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val num = t.str("number").takeIf { it.isNotBlank() } ?: (i + 1).toString()
            val groupTitle = cleanCdzPromptNoise(t.str("groupTitle"))
            val rawType = t.str("answerType").trim()
            val typeLabel = humanizeAnswerType(rawType)

            sb.appendLine()
            sb.append("--- Задание $num [$typeLabel] ---")
            if (groupTitle.isNotBlank()) {
                sb.append(" (Блок: $groupTitle)")
            }
            sb.appendLine()

            val text = cleanCdzPromptNoise(t.str("text"))
            if (text.isNotBlank()) {
                sb.appendLine("Условие:")
                sb.appendLine(text)
            }

            val imgTags = t.arr("imageTags")
            if (imgTags != null && imgTags.size() > 0) {
                val labels = imgTags.mapNotNull { el ->
                    if (el.isJsonNull) null else runCatching { el.asString }.getOrNull()?.takeIf { it.isNotBlank() }
                }
                if (labels.isNotEmpty()) {
                    sb.appendLine("Изображения: ${labels.joinToString(", ")}")
                }
            }

            // 1. Обычные варианты (single, multiple, order, gap/match, ...)
            val options = t.arr("options")
            if (options != null && options.size() > 0) {
                sb.appendLine("Варианты ответа:")
                for (oIdx in 0 until options.size()) {
                    val optStr = formatOptionElement(options[oIdx])
                    if (optStr.isNotBlank()) {
                        sb.appendLine("${formatOptionLabel(oIdx)}) $optStr")
                    }
                }
            }

            // 2. Сопоставление (match, timeline, rebus)
            val matching = t.obj("matching")
            if (matching != null) {
                val leftArr = matching.arr("left")
                val rightArr = matching.arr("right")
                val leftLabel = matching.str("leftLabel").ifBlank { "Левая часть" }
                val rightLabel = matching.str("rightLabel").ifBlank { "Правая часть" }
                if (leftArr != null && leftArr.size() > 0) {
                    sb.appendLine("$leftLabel:")
                    for (lIdx in 0 until leftArr.size()) {
                        val s = formatOptionElement(leftArr[lIdx])
                        if (s.isNotBlank()) sb.appendLine("${lIdx + 1}) $s")
                    }
                }
                if (rightArr != null && rightArr.size() > 0) {
                    sb.appendLine("$rightLabel:")
                    for (rIdx in 0 until rightArr.size()) {
                        val s = formatOptionElement(rightArr[rIdx])
                        if (s.isNotBlank()) sb.appendLine("${formatOptionLabel(rIdx)}) $s")
                    }
                }
            }

            // 3. Распределение по группам (answer/groups)
            val groupsObj = t.obj("groupsData")
            if (groupsObj != null) {
                val cats = groupsObj.arr("categories")
                val items = groupsObj.arr("items")
                if (cats != null && cats.size() > 0) {
                    sb.appendLine("Группы / категории:")
                    for (cIdx in 0 until cats.size()) {
                        sb.appendLine("${cIdx + 1}) ${formatOptionElement(cats[cIdx])}")
                    }
                }
                if (items != null && items.size() > 0) {
                    sb.appendLine("Элементы для распределения:")
                    for (eIdx in 0 until items.size()) {
                        sb.appendLine("${formatOptionLabel(eIdx)}) ${formatOptionElement(items[eIdx])}")
                    }
                }
            }

            // 4. Несколько последовательностей (order/multiple)
            val orderGroups = t.arr("orderGroups")
            if (orderGroups != null && orderGroups.size() > 0) {
                sb.appendLine("Группы для упорядочивания:")
                for (gIdx in 0 until orderGroups.size()) {
                    val grp = orderGroups[gIdx]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val grpTitle = grp.str("title").ifBlank { "Группа ${gIdx + 1}" }
                    sb.appendLine("  $grpTitle:")
                    val gOpts = grp.arr("options")
                    if (gOpts != null) {
                        for (oIdx in 0 until gOpts.size()) {
                            sb.appendLine("  ${formatOptionLabel(oIdx)}) ${formatOptionElement(gOpts[oIdx])}")
                        }
                    }
                }
            }

            // 5. Пропуски и выпадающие списки (inline_choice, gap_match, gap_keyboard)
            val gaps = t.arr("gaps")
            if (gaps != null && gaps.size() > 0) {
                sb.appendLine("Позиции / пропуски:")
                for (gIdx in 0 until gaps.size()) {
                    val gap = gaps[gIdx]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val posNum = runCatching { gap.get("positionIndex")?.asInt }.getOrNull() ?: (gIdx + 1)
                    val gOpts = gap.arr("options")
                    if (gOpts != null && gOpts.size() > 0) {
                        val rendered = (0 until gOpts.size()).mapNotNull { oIdx ->
                            val v = formatOptionElement(gOpts[oIdx])
                            if (v.isNotBlank()) "${formatOptionLabel(oIdx)}) $v" else null
                        }
                        sb.appendLine("  Пропуск $posNum: ${rendered.joinToString(" | ")}")
                    } else {
                        sb.appendLine("  Пропуск $posNum: [текстовый ввод]")
                    }
                }
            }

            // 6. Таблица / сетка (table, grid)
            val tableData = t.obj("tableData")
            if (tableData != null) {
                val rows = tableData.arr("rows")
                if (rows != null && rows.size() > 0) {
                    sb.appendLine("Таблица ответа:")
                    for (rIdx in 0 until rows.size()) {
                        val row = rows[rIdx]?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                        val cellsStr = (0 until row.size()).joinToString(" | ") { cIdx ->
                            val cEl = row[cIdx]
                            val valStr = if (cEl != null && !cEl.isJsonNull) runCatching { cEl.asString }.getOrDefault("") else ""
                            valStr.trim().ifBlank { "-" }
                        }
                        sb.appendLine("  | $cellsStr |")
                    }
                }
                val cellSelects = tableData.arr("cellOptions")
                if (cellSelects != null && cellSelects.size() > 0) {
                    sb.appendLine("Варианты для ячеек:")
                    for (sIdx in 0 until cellSelects.size()) {
                        val cs = cellSelects[sIdx]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        val coord = cs.str("cell").ifBlank { "#${sIdx + 1}" }
                        val optsArr = cs.arr("options") ?: continue
                        val rendered = (0 until optsArr.size()).mapNotNull { oIdx ->
                            val v = formatOptionElement(optsArr[oIdx])
                            if (v.isNotBlank()) "${formatOptionLabel(oIdx)}) $v" else null
                        }
                        if (rendered.isNotEmpty()) {
                            sb.appendLine("  Ячейка $coord: ${rendered.joinToString(" | ")}")
                        }
                    }
                }
            }

            // 7. Зоны на изображении
            val imageGaps = t.arr("imageGaps")
            if (imageGaps != null && imageGaps.size() > 0) {
                sb.appendLine("Зоны на изображении:")
                for (zIdx in 0 until imageGaps.size()) {
                    val zone = imageGaps[zIdx]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val label = zone.str("label").ifBlank { "Зона ${zIdx + 1}" }
                    sb.appendLine("  $label")
                }
            }

            val inputRule = t.str("inputRule").trim()
            if (inputRule.isNotBlank() &&
                !inputRule.equals("no_limits", ignoreCase = true) &&
                !inputRule.equals("nolimits", ignoreCase = true) &&
                !inputRule.equals("no limits", ignoreCase = true)
            ) {
                sb.appendLine("Формат ввода: $inputRule")
            }
        }
    } else if (cleanRawText.isNotBlank()) {
        sb.appendLine()
        sb.appendLine(cleanRawText)
    }

    if (failedImageLinks.isNotEmpty()) {
        sb.appendLine()
        sb.appendLine("Ссылки на изображения (не удалось прикрепить в буфер):")
        failedImageLinks.forEach { (tag, url) ->
            sb.appendLine("- $tag: $url")
        }
    }

    sb.appendLine()
    sb.appendLine("Реши все задания выше${if (copiedImagesCount > 0) " (фото приложены в коллажах — учитывай их)" else ""}.")
    sb.appendLine("В САМОМ КОНЦЕ выведи готовые ответы ВНУТРИ ОДНОГО МОНОШИРИННОГО БЛОКА КОДА (```text ... ```), по одной строке на задание, без **жирного шрифта**, без $ и посторонних знаков:")
    sb.appendLine("```text")
    sb.appendLine("1) a")
    sb.appendLine("2) b, c")
    sb.appendLine("3) 1-b, 2-a")
    sb.appendLine("4) слово1; слово2")
    sb.appendLine("5) 42")
    sb.appendLine("```")
    return sb.toString().trim()
}

private fun formatOptionElement(opt: com.google.gson.JsonElement?): String {
    if (opt == null || opt.isJsonNull) return ""
    return if (opt.isJsonObject) {
        val obj = opt.asJsonObject
        val text = cleanCdzPromptNoise(obj.str("text"))
        val imgTag = obj.str("imageTag").trim()
        when {
            text.isNotBlank() && imgTag.isNotBlank() -> "$text [$imgTag]"
            text.isNotBlank() -> text
            imgTag.isNotBlank() -> "[$imgTag]"
            else -> ""
        }
    } else {
        cleanCdzPromptNoise(runCatching { opt.asString }.getOrDefault(""))
    }
}

private fun buildCdzNetworkHookJs(): String {
    return """
        (function() {
            if (window.__meshFetchHooked) return;
            window.__meshFetchHooked = true;

            function countChallengeTasks(obj) {
                if (!obj || typeof obj !== 'object') return 0;
                var total = 0;
                var groups = obj.challenge_test_groups || obj.test_groups || obj.groups;
                if (Array.isArray(groups)) {
                    for (var g = 0; g < groups.length; g++) {
                        var gr = groups[g];
                        if (!gr || typeof gr !== 'object') continue;
                        if (Array.isArray(gr.challenge_tasks)) total += gr.challenge_tasks.length;
                        else if (Array.isArray(gr.tasks)) total += gr.tasks.length;
                    }
                }
                if (Array.isArray(obj.challenge_tasks)) total += obj.challenge_tasks.length;
                if (Array.isArray(obj.tasks)) total += obj.tasks.length;
                return total;
            }

            function hasChallengeTasks(obj) {
                return countChallengeTasks(obj) > 0;
            }

            function extractChallengeScopeKey(url) {
                var u = String(url || '').split('?')[0];
                var m = u.match(/\/challenge\/([^\/?#]+)/);
                return m ? m[1] : u;
            }

            function tryCaptureChallengePayload(url, rawText) {
                try {
                    if (!rawText || typeof rawText !== 'string') return;
                    var trimmed = rawText.trim();
                    if (trimmed.charAt(0) !== '{' && trimmed.charAt(0) !== '[') return;
                    var u = String(url || '');
                    var isChallengeApi = u.indexOf('/webtests/exam/rest/secure/challenge/') !== -1 ||
                        u.indexOf('/exam/rest/secure/challenge/') !== -1 ||
                        u.indexOf('/challenge/') !== -1;
                    if (!isChallengeApi && trimmed.indexOf('challenge_test_groups') === -1) return;
                    var parsed = JSON.parse(trimmed);
                    var candidate = (parsed && parsed.data && hasChallengeTasks(parsed.data))
                        ? parsed.data
                        : ((parsed && parsed.payload && hasChallengeTasks(parsed.payload))
                            ? parsed.payload
                            : ((parsed && parsed.attempt && hasChallengeTasks(parsed.attempt))
                                ? parsed.attempt
                                : ((parsed && parsed.result && hasChallengeTasks(parsed.result))
                                    ? parsed.result
                                    : parsed)));
                    var newCount = countChallengeTasks(candidate);
                    if (newCount > 0) {
                        var newScope = extractChallengeScopeKey(u);
                        var prevScope = window.__meshCapturedChallengeScope || '';
                        var prevCount = (prevScope && newScope && prevScope !== newScope)
                            ? 0
                            : (window.__meshCapturedChallengeCount || 0);
                        if (newCount >= prevCount) {
                            window.__meshCapturedChallengeJson = candidate;
                            window.__meshCapturedChallengeUrl = u;
                            window.__meshCapturedChallengeCount = newCount;
                            window.__meshCapturedChallengeScope = newScope;
                        }
                    }
                } catch (e) {}
            }

            if (typeof window.fetch === 'function') {
                var origFetch = window.fetch;
                window.fetch = function(input, init) {
                    var reqUrl = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                    return origFetch.apply(this, arguments).then(function(response) {
                        try {
                            var respUrl = (response && response.url) ? response.url : reqUrl;
                            if (respUrl && respUrl.indexOf('/challenge/') !== -1 && response && response.clone) {
                                response.clone().text().then(function(txt) {
                                    tryCaptureChallengePayload(respUrl, txt);
                                }).catch(function() {});
                            }
                        } catch (e) {}
                        return response;
                    });
                };
            }

            if (window.XMLHttpRequest && XMLHttpRequest.prototype) {
                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(method, url) {
                    this.__meshReqUrl = url ? String(url) : '';
                    return origOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function() {
                    var xhr = this;
                    if (!xhr.__meshLoadHooked) {
                        xhr.__meshLoadHooked = true;
                        xhr.addEventListener('load', function() {
                            try {
                                var respUrl = xhr.responseURL || xhr.__meshReqUrl || '';
                                if (respUrl && respUrl.indexOf('/challenge/') !== -1) {
                                    if (xhr.responseType === '' || xhr.responseType === 'text') {
                                        tryCaptureChallengePayload(respUrl, xhr.responseText);
                                    } else if (xhr.responseType === 'json' && xhr.response) {
                                        tryCaptureChallengePayload(respUrl, JSON.stringify(xhr.response));
                                    }
                                }
                            } catch (e) {}
                        });
                    }
                    return origSend.apply(this, arguments);
                };
            }
        })();
    """.trimIndent()
}

private fun buildCdzExtractionJs(nonce: String): String {
    val safeNonce = JSONObject.quote(nonce)
    return """
        (function() {
            var NONCE = $safeNonce;
            var DOLLAR = String.fromCharCode(36);
            var ORIGIN = window.location.origin || 'https://uchebnik.mos.ru';

            function resolveUrl(u) {
                if (!u) return '';
                var s = String(u).trim();
                if (!s) return '';
                if (s.indexOf('data:') === 0 || s.indexOf('http://') === 0 || s.indexOf('https://') === 0) return s;
                if (s.indexOf('//') === 0) return window.location.protocol + s;
                if (s.charAt(0) === '/') return ORIGIN + s;
                return ORIGIN + '/' + s;
            }

            function stripHtml(raw) {
                if (raw === null || raw === undefined) return '';
                var str = String(raw);
                if (!str) return '';
                var div = document.createElement('div');
                div.innerHTML = str;

                var katexAnns = div.querySelectorAll('annotation[encoding="application/x-tex"]');
                for (var k = 0; k < katexAnns.length; k++) {
                    var katexRoot = katexAnns[k].closest('.katex') || katexAnns[k].parentElement;
                    var texVal = (katexAnns[k].textContent || '').trim();
                    if (katexRoot && texVal) {
                        katexRoot.replaceWith(document.createTextNode(' ' + DOLLAR + texVal + DOLLAR + ' '));
                    }
                }

                var imgs = div.querySelectorAll('img');
                for (var i = 0; i < imgs.length; i++) {
                    var alt = imgs[i].getAttribute('data-tex') || imgs[i].getAttribute('data-latex') || imgs[i].getAttribute('alt') || '';
                    if (alt) {
                        imgs[i].replaceWith(document.createTextNode(' ' + alt + ' '));
                    }
                }
                return (div.innerText || div.textContent || '').replace(/\s+/g, ' ').trim();
            }

            var imageRegistry = [];
            var imageMap = {};
            function isIgnoredImageUrl(absUrl) {
                if (!absUrl) return true;
                var lower = String(absUrl).toLowerCase();
                if (lower.indexOf('data:image/svg') === 0) return true;
                var cleanPath = lower.split('?')[0].split('#')[0];
                if (cleanPath.slice(-4) === '.svg') return true;
                if (/(?:favicon|spinner|loader|skeleton|avatar|emoji|logo\.|\/icons\/|\/assets\/icons)/i.test(lower)) {
                    return true;
                }
                return false;
            }
            function registerImage(rawUrl, taskNum) {
                var abs = resolveUrl(rawUrl);
                if (!abs || isIgnoredImageUrl(abs)) return '';
                if (!imageMap[abs]) {
                    var idx = imageRegistry.length + 1;
                    imageMap[abs] = { url: abs, index: idx, tag: 'Изображение ' + idx, tasks: [] };
                    imageRegistry.push(imageMap[abs]);
                }
                if (taskNum !== undefined && taskNum !== null && imageMap[abs].tasks.indexOf(taskNum) === -1) {
                    imageMap[abs].tasks.push(taskNum);
                }
                return imageMap[abs].tag;
            }

            function collectHtmlImages(rawHtml, taskNum, targetTags) {
                if (!rawHtml || String(rawHtml).indexOf('<img') === -1) return;
                var div = document.createElement('div');
                div.innerHTML = String(rawHtml);
                var imgs = div.querySelectorAll('img');
                for (var i = 0; i < imgs.length; i++) {
                    var src = imgs[i].getAttribute('src');
                    if (src && !imgs[i].getAttribute('data-tex') && !imgs[i].getAttribute('data-latex')) {
                        var tag = registerImage(src, taskNum);
                        if (tag && targetTags.indexOf(tag) === -1) targetTags.push(tag);
                    }
                }
            }

            function extractContentBlocks(blocks, taskNum, targetTags) {
                if (!Array.isArray(blocks)) return '';
                var out = [];
                for (var i = 0; i < blocks.length; i++) {
                    var b = blocks[i];
                    if (!b) continue;
                    var bType = b.type || '';
                    if (bType === 'content/math' || (!bType && (b.tex || b.latex || b.formula))) {
                        var tex = stripHtml(b.content || b.tex || b.latex || b.formula || '');
                        if (tex) out.push(DOLLAR + tex + DOLLAR);
                    } else if (bType === 'content/atomic' || b.atomic_type) {
                        var aType = (b.atomic_type || 'file').toLowerCase();
                        var mediaUrl = b.relative_url || b.url || b.file_url || b.preview_url || '';
                        var desc = stripHtml(b.description || b.title || b.name || '');
                        if (aType === 'image' && mediaUrl) {
                            var tag = registerImage(mediaUrl, taskNum);
                            if (tag && targetTags.indexOf(tag) === -1) targetTags.push(tag);
                            out.push('[' + tag + (desc ? ': ' + desc : '') + ']');
                        } else if (desc) {
                            out.push('[' + aType + ': ' + desc + ']');
                        }
                    } else if (bType === 'content/table' && b.table) {
                        out.push(formatTableObject(b.table, null, taskNum, targetTags).markdown);
                    } else if (bType === 'content/link') {
                        var lText = stripHtml(b.text || b.title || '');
                        var lUrl = b.url || '';
                        if (lText || lUrl) out.push((lText ? lText + ' ' : '') + lUrl);
                    } else {
                        var rawHtml = b.text || b.html || b.content || b.value || '';
                        collectHtmlImages(rawHtml, taskNum, targetTags);
                        var txt = stripHtml(rawHtml);
                        if (txt) out.push(txt);
                    }
                }
                return out.join(' ').trim();
            }

            function extractOptionRich(opt, taskNum, targetTags) {
                if (opt === null || opt === undefined) return { text: '', imageTag: '' };
                if (typeof opt === 'string' || typeof opt === 'number') {
                    return { text: stripHtml(opt), imageTag: '' };
                }
                var parts = [];
                var imgTag = '';

                var rawText = opt.text || opt.label || opt.title || opt.value || opt.name || opt.answer || opt.description || opt.html || opt.caption || '';
                if (rawText) {
                    collectHtmlImages(rawText, taskNum, targetTags);
                    var cleaned = stripHtml(rawText);
                    if (cleaned) parts.push(cleaned);
                }
                if (Array.isArray(opt.question_elements) && opt.question_elements.length > 0) {
                    var qElTxt = extractContentBlocks(opt.question_elements, taskNum, targetTags);
                    if (qElTxt && parts.indexOf(qElTxt) === -1) parts.push(qElTxt);
                }
                var optTex = opt.tex || opt.latex || opt.formula || opt.math || '';
                if (optTex) {
                    var cleanedTex = stripHtml(optTex);
                    if (cleanedTex && parts.indexOf(cleanedTex) === -1) parts.push(DOLLAR + cleanedTex + DOLLAR);
                }
                if (Array.isArray(opt.content) && opt.content.length > 0) {
                    var cTxt = extractContentBlocks(opt.content, taskNum, targetTags);
                    if (cTxt && parts.indexOf(cTxt) === -1) parts.push(cTxt);
                } else if (typeof opt.content === 'string') {
                    collectHtmlImages(opt.content, taskNum, targetTags);
                    var sc = stripHtml(opt.content);
                    if (sc && parts.indexOf(sc) === -1) parts.push(sc);
                }
                if (opt.date_interval) {
                    var di = opt.date_interval;
                    var fromStr = formatDateItem(di.start || di.from || di);
                    var toStr = di.end || di.to ? formatDateItem(di.end || di.to) : '';
                    var dStr = toStr ? (fromStr + ' - ' + toStr) : fromStr;
                    if (dStr) parts.push(dStr);
                }
                if (opt.atomic && opt.atomic.relative_url) {
                    imgTag = registerImage(opt.atomic.relative_url, taskNum);
                    if (imgTag && targetTags.indexOf(imgTag) === -1) targetTags.push(imgTag);
                }
                var directUrl = opt.relative_url || opt.preview_url || opt.file_url || opt.image_url || '';
                if (!imgTag && directUrl) {
                    imgTag = registerImage(directUrl, taskNum);
                    if (imgTag && targetTags.indexOf(imgTag) === -1) targetTags.push(imgTag);
                }
                if (Array.isArray(opt.files)) {
                    for (var f = 0; f < opt.files.length; f++) {
                        var fileObj = opt.files[f];
                        if (fileObj && (fileObj.relative_url || fileObj.preview_url || fileObj.file_url)) {
                            var fTag = registerImage(fileObj.relative_url || fileObj.preview_url || fileObj.file_url, taskNum);
                            if (fTag && targetTags.indexOf(fTag) === -1) targetTags.push(fTag);
                            if (!imgTag) imgTag = fTag;
                        }
                    }
                }
                return { text: parts.join(' ').trim(), imageTag: imgTag };
            }

            function formatDateItem(d) {
                if (!d || typeof d !== 'object') return '';
                var chunks = [];
                if (d.day !== null && d.day !== undefined && d.day !== '') chunks.push(String(d.day).padStart(2, '0'));
                if (d.month !== null && d.month !== undefined && d.month !== '') chunks.push(String(d.month).padStart(2, '0'));
                if (d.year !== null && d.year !== undefined && d.year !== '') chunks.push(String(d.year) + (d.before_our_era ? ' до н.э.' : ''));
                return chunks.join('.');
            }

            function formatTableObject(table, cellTypes, taskNum, targetTags) {
                if (!table || typeof table !== 'object') return { rows: [], cellOptions: [], markdown: '' };
                var rowCount = table.rows || 0;
                var colCount = table.columns || 0;
                var cells = table.cells || {};
                var rowsOut = [];
                var cellOptionsOut = [];
                var mdLines = [];

                var rowKeys = Object.keys(cells).map(Number).sort(function(a, b) { return a - b; });
                if (rowCount === 0 && rowKeys.length > 0) rowCount = rowKeys[rowKeys.length - 1] + 1;

                for (var r = 0; r < rowCount; r++) {
                    var rowCells = cells[r] || cells[String(r)] || {};
                    var colKeys = Object.keys(rowCells).map(Number).sort(function(a, b) { return a - b; });
                    var maxC = colCount || (colKeys.length > 0 ? colKeys[colKeys.length - 1] + 1 : 0);
                    var rowArr = [];
                    for (var c = 0; c < maxC; c++) {
                        var cell = rowCells[c] || rowCells[String(c)];
                        var cType = cellTypes && cellTypes[r] ? cellTypes[r][c] : '';
                        var cellText = '';
                        if (cell) {
                            if (Array.isArray(cell.content) && cell.content.length > 0) {
                                cellText = extractContentBlocks(cell.content, taskNum, targetTags);
                            }
                            var tVal = stripHtml(cell.text || cell.value || '');
                            if (tVal) cellText = cellText ? (cellText + ' ' + tVal) : tVal;
                            if (Array.isArray(cell.options) && cell.options.length > 0) {
                                var parsedOpts = cell.options.map(function(o) { return extractOptionRich(o, taskNum, targetTags); });
                                cellOptionsOut.push({ cell: '[' + (r + 1) + ':' + (c + 1) + ']', options: parsedOpts });
                                if (!cellText) cellText = '[Выбор в [' + (r + 1) + ':' + (c + 1) + ']]';
                            }
                        }
                        if (!cellText && cType === 'manual_input') {
                            cellText = '[Ввод ' + (r + 1) + ':' + (c + 1) + ']';
                        }
                        rowArr.push(cellText || '');
                    }
                    rowsOut.push(rowArr);
                    mdLines.push('| ' + rowArr.map(function(v) { return v || '-'; }).join(' | ') + ' |');
                }
                return { rows: rowsOut, cellOptions: cellOptionsOut, markdown: mdLines.join('\n') };
            }

            function injectGapMarkers(rawText, answer, gapCounter) {
                var replaced = rawText;
                if (replaced.indexOf('%%') !== -1) {
                    while (replaced.indexOf('%%') !== -1) {
                        gapCounter.count++;
                        replaced = replaced.replace('%%', '[Пропуск ' + gapCounter.count + ']');
                    }
                }
                return replaced;
            }

            function extractQuestionText(task, num, targetTags) {
                var parts = [];
                var gapCounter = { count: 0 };
                var ans = task.answer || {};
                if (Array.isArray(task.question_elements)) {
                    for (var i = 0; i < task.question_elements.length; i++) {
                        var el = task.question_elements[i];
                        if (!el) continue;
                        var elType = el.type || '';
                        if (elType === 'content/math') {
                            var mTex = stripHtml(el.content || el.tex || el.latex || el.formula || '');
                            if (mTex) parts.push(DOLLAR + mTex + DOLLAR);
                        } else if (elType === 'content/atomic' || el.atomic_type) {
                            var aType = (el.atomic_type || 'file').toLowerCase();
                            var mediaUrl = el.relative_url || el.url || el.file_url || el.preview_url || '';
                            var desc = stripHtml(el.description || el.title || el.name || '');
                            if (aType === 'image' && mediaUrl) {
                                var tag = registerImage(mediaUrl, num);
                                if (tag && targetTags.indexOf(tag) === -1) targetTags.push(tag);
                                parts.push('[' + tag + (desc ? ': ' + desc : '') + ']');
                            } else if (desc) {
                                parts.push('[' + aType + ': ' + desc + ']');
                            }
                        } else if (elType === 'content/table' && el.table) {
                            var md = formatTableObject(el.table, null, num, targetTags).markdown;
                            if (md) parts.push(md);
                        } else if (elType === 'content/link') {
                            var lt = stripHtml(el.text || el.title || '');
                            var lu = el.url || '';
                            if (lt || lu) parts.push((lt ? lt + ' ' : '') + lu);
                        } else {
                            var raw = el.text || el.html || el.value || '';
                            if (Array.isArray(el.content) && el.content.length > 0) {
                                var nested = extractContentBlocks(el.content, num, targetTags);
                                if (nested) parts.push(injectGapMarkers(nested, ans, gapCounter));
                            } else if (typeof el.content === 'string' && !raw) {
                                raw = el.content;
                            }
                            if (raw) {
                                collectHtmlImages(raw, num, targetTags);
                                var cleaned = stripHtml(raw);
                                if (cleaned) parts.push(injectGapMarkers(cleaned, ans, gapCounter));
                            }
                            var formula = el.tex || el.latex || el.formula || el.alt || '';
                            if (formula) {
                                var cf = stripHtml(formula);
                                if (cf && parts.indexOf(cf) === -1) parts.push(DOLLAR + cf + DOLLAR);
                            }
                        }
                    }
                }
                if (parts.length === 0) {
                    var fbRaw = task.text || task.question || task.description || '';
                    collectHtmlImages(fbRaw, num, targetTags);
                    var fb = stripHtml(fbRaw);
                    if (fb) parts.push(injectGapMarkers(fb, ans, gapCounter));
                }
                return parts.join('\n').trim();
            }

            function buildStructuredTask(t, idx, groupTitle) {
                var num = String(idx + 1);
                var ans = t.answer || {};
                var aType = ans.type || t.answerType || '';
                var targetTags = [];

                var qText = extractQuestionText(t, num, targetTags);
                var item = {
                    number: num,
                    groupTitle: groupTitle || '',
                    answerType: aType,
                    text: qText
                };

                if (ans.text_input_rules) {
                    item.inputRule = String(ans.text_input_rules);
                }

                if (ans.background_image) {
                    var bgUrl = typeof ans.background_image === 'string'
                        ? ans.background_image
                        : (ans.background_image.relative_url || ans.background_image.url || ans.background_image.preview_url || '');
                    if (bgUrl) {
                        var bgTag = registerImage(bgUrl, num);
                        if (bgTag && targetTags.indexOf(bgTag) === -1) targetTags.push(bgTag);
                    }
                }

                var rawOpts = Array.isArray(ans.options) ? ans.options : [];
                if (aType === 'answer/match' || aType === 'answer/match/timeline' || aType === 'answer/match/rebus') {
                    var left = [];
                    var right = [];
                    for (var m = 0; m < rawOpts.length; m++) {
                        var o = rawOpts[m];
                        if (!o) continue;
                        var rich = extractOptionRich(o, num, targetTags);
                        if (o.type === 'option_type/match/source' || o.type === 'option_type/match/timeline/date') {
                            left.push(rich);
                        } else {
                            right.push(rich);
                        }
                    }
                    item.matching = {
                        leftLabel: ans.source_label || (aType === 'answer/match/timeline' ? 'Даты' : 'Левая часть'),
                        rightLabel: ans.target_label || (aType === 'answer/match/timeline' ? 'События' : 'Правая часть'),
                        left: left,
                        right: right
                    };
                } else if (aType === 'answer/groups') {
                    var cats = [];
                    var gItems = [];
                    for (var g = 0; g < rawOpts.length; g++) {
                        var go = rawOpts[g];
                        if (!go) continue;
                        var gRich = extractOptionRich(go, num, targetTags);
                        if (go.type === 'option_type/group') cats.push(gRich);
                        else gItems.push(gRich);
                    }
                    item.groupsData = { categories: cats, items: gItems };
                } else if (aType === 'answer/order/multiple' && Array.isArray(ans.group_options)) {
                    item.orderGroups = ans.group_options.map(function(grp, gi) {
                        var gTitle = stripHtml(grp.title || grp.text || grp.name || ('Группа ' + (gi + 1)));
                        var gOpts = Array.isArray(grp.options)
                            ? grp.options.map(function(o) { return extractOptionRich(o, num, targetTags); })
                            : [];
                        return { title: gTitle, options: gOpts };
                    });
                } else if (aType === 'answer/table') {
                    var tableOpt = rawOpts.find(function(o) { return o && o.table; }) || rawOpts[0];
                    if (tableOpt && tableOpt.table) {
                        item.tableData = formatTableObject(tableOpt.table, ans.cell_types, num, targetTags);
                    }
                } else if (aType === 'answer/grid' && Array.isArray(ans.cells)) {
                    var gridRowsMap = {};
                    var gridCellOpts = [];
                    for (var cIdx = 0; cIdx < ans.cells.length; cIdx++) {
                        var cell = ans.cells[cIdx];
                        if (!cell) continue;
                        var r = cell.row !== undefined ? cell.row : 0;
                        var c = cell.column !== undefined ? cell.column : 0;
                        if (!gridRowsMap[r]) gridRowsMap[r] = {};
                        var cTxt = stripHtml(cell.text || cell.value || '');
                        if (Array.isArray(cell.options) && cell.options.length > 0) {
                            gridCellOpts.push({
                                cell: '[' + (r + 1) + ':' + (c + 1) + ']',
                                options: cell.options.map(function(o) { return extractOptionRich(o, num, targetTags); })
                            });
                            if (!cTxt) cTxt = '[Выбор ' + (r + 1) + ':' + (c + 1) + ']';
                        } else if (!cTxt && cell.input_type === 'manual_input') {
                            cTxt = '[Ввод ' + (r + 1) + ':' + (c + 1) + ']';
                        }
                        gridRowsMap[r][c] = cTxt;
                    }
                    var gRowKeys = Object.keys(gridRowsMap).map(Number).sort(function(a, b) { return a - b; });
                    var gridRows = gRowKeys.map(function(rk) {
                        var ck = Object.keys(gridRowsMap[rk]).map(Number).sort(function(a, b) { return a - b; });
                        return ck.map(function(ci) { return gridRowsMap[rk][ci]; });
                    });
                    item.tableData = { rows: gridRows, cellOptions: gridCellOpts };
                } else {
                    if (rawOpts.length > 0) {
                        item.options = rawOpts.map(function(o) { return extractOptionRich(o, num, targetTags); });
                    }
                    if (Array.isArray(ans.text_position) && ans.text_position.length > 0) {
                        var sortedGaps = ans.text_position.slice().sort(function(a, b) { return (a.position || 0) - (b.position || 0); });
                        item.gaps = sortedGaps.map(function(tp, gi) {
                            var tpOpts = Array.isArray(tp.options)
                                ? tp.options.map(function(o) { return extractOptionRich(o, num, targetTags); })
                                : [];
                            return { positionIndex: gi + 1, options: tpOpts };
                        });
                    }
                    if (Array.isArray(ans.image_gaps_positions) && ans.image_gaps_positions.length > 0) {
                        item.imageGaps = ans.image_gaps_positions.map(function(zp, zi) {
                            var coords = zp.coordinates ? ('x=' + Math.round(zp.coordinates.x_coordinate || 0) + '%, y=' + Math.round(zp.coordinates.y_coordinate || 0) + '%') : '';
                            return { label: 'Зона ' + (zi + 1) + (coords ? ' (' + coords + ')' : '') };
                        });
                    }
                }

                if (targetTags.length > 0) {
                    item.imageTags = targetTags;
                }
                return item;
            }

            function collectCandidateDocsAndWindows() {
                var wins = [window];
                try {
                    var iframes = document.querySelectorAll('iframe');
                    for (var i = 0; i < iframes.length; i++) {
                        try {
                            if (iframes[i].contentWindow && iframes[i].contentDocument) {
                                wins.push(iframes[i].contentWindow);
                            }
                        } catch (e) {}
                    }
                } catch (e) {}
                return wins;
            }

            function findReduxStoreInWin(win) {
                var doc = win.document;
                if (!doc) return null;
                var root = doc.getElementById('app') || doc.getElementById('root') || doc.body;
                if (!root) return null;
                var keys = Object.keys(root);
                var startFiber = null;
                for (var i = 0; i < keys.length; i++) {
                    if (keys[i].indexOf('__reactContainer${'$'}') === 0 || keys[i].indexOf('__reactFiber${'$'}') === 0 || keys[i].indexOf('__reactInternalInstance${'$'}') === 0) {
                        startFiber = root[keys[i]];
                        break;
                    }
                }
                if (!startFiber) return null;
                if (startFiber.current && !startFiber.child) startFiber = startFiber.current;
                var queue = [startFiber];
                var visited = 0;
                while (queue.length > 0 && visited < 6000) {
                    var node = queue.shift();
                    visited++;
                    if (!node) continue;
                    var mp = node.memoizedProps;
                    if (mp) {
                        if (mp.store && typeof mp.store.getState === 'function') return mp.store;
                        if (mp.value && mp.value.store && typeof mp.value.store.getState === 'function') return mp.value.store;
                    }
                    var sn = node.stateNode;
                    if (sn && sn.store && typeof sn.store.getState === 'function') return sn.store;
                    if (node.child) queue.push(node.child);
                    if (node.sibling) queue.push(node.sibling);
                }
                return null;
            }

            function findAttemptInState(state) {
                if (!state || typeof state !== 'object') return null;
                if (state.PLAYER && state.PLAYER.challengeCurrentAttempt) return state.PLAYER.challengeCurrentAttempt;
                if (state.challengeCurrentAttempt) return state.challengeCurrentAttempt;
                if (state.challenge_test_groups || state.challenge_tasks) return state;
                var keys = Object.keys(state);
                for (var i = 0; i < keys.length; i++) {
                    var slice = state[keys[i]];
                    if (!slice || typeof slice !== 'object') continue;
                    if (slice.challengeCurrentAttempt) return slice.challengeCurrentAttempt;
                    if (slice.currentAttempt) return slice.currentAttempt;
                    if (slice.attempt && (slice.attempt.challenge_test_groups || slice.attempt.groups || slice.attempt.tasks)) return slice.attempt;
                    if (slice.challenge_test_groups || slice.challenge_tasks) return slice;
                }
                return null;
            }

            function extractTasksFromCapturedObject(obj) {
                if (!obj || typeof obj !== 'object') return [];
                var out = [];
                var groups = obj.challenge_test_groups || obj.test_groups || obj.groups;
                if (Array.isArray(groups) && groups.length > 0) {
                    var seq = 0;
                    for (var gIdx = 0; gIdx < groups.length; gIdx++) {
                        var g = groups[gIdx];
                        if (!g) continue;
                        var gTitle = g.title || g.name || '';
                        if (!gTitle && g.test_group_num !== undefined && g.test_group_num !== null) {
                            gTitle = 'Блок ' + g.test_group_num;
                        }
                        gTitle = gTitle ? stripHtml(gTitle) : '';
                        var gTasks = g.challenge_tasks || g.tasks || [];
                        if (Array.isArray(gTasks)) {
                            for (var tIdx = 0; tIdx < gTasks.length; tIdx++) {
                                var t = gTasks[tIdx];
                                if (!t) continue;
                                out.push(buildStructuredTask(t, seq, gTitle));
                                seq++;
                            }
                        }
                    }
                } else {
                    var flatTasks = obj.challenge_tasks || obj.tasks;
                    if (Array.isArray(flatTasks) && flatTasks.length > 0) {
                        for (var ti = 0; ti < flatTasks.length; ti++) {
                            if (flatTasks[ti]) out.push(buildStructuredTask(flatTasks[ti], ti, ''));
                        }
                    }
                }
                return out;
            }

            function countRawAttemptTasks(obj) {
                if (!obj || typeof obj !== 'object') return 0;
                var total = 0;
                var groups = obj.challenge_test_groups || obj.test_groups || obj.groups;
                if (Array.isArray(groups) && groups.length > 0) {
                    for (var gIdx = 0; gIdx < groups.length; gIdx++) {
                        var g = groups[gIdx];
                        if (!g) continue;
                        var gt = g.challenge_tasks || g.tasks;
                        if (Array.isArray(gt)) total += gt.length;
                    }
                    return total;
                }
                var flat = obj.challenge_tasks || obj.tasks;
                return Array.isArray(flat) ? flat.length : 0;
            }

            var candidateWindows = collectCandidateDocsAndWindows();
            var bestAttemptObj = null;
            var bestAttemptCount = 0;
            var source = 'none';

            for (var wi = 0; wi < candidateWindows.length; wi++) {
                try {
                    var captured = candidateWindows[wi].__meshCapturedChallengeJson;
                    if (typeof captured === 'string') {
                        captured = JSON.parse(captured);
                    }
                    if (captured) {
                        var capCount = countRawAttemptTasks(captured);
                        if (capCount > bestAttemptCount) {
                            bestAttemptCount = capCount;
                            bestAttemptObj = captured;
                            source = 'api_intercept';
                        }
                    }
                } catch (e) {}
            }

            for (var rwi = 0; rwi < candidateWindows.length; rwi++) {
                var store = findReduxStoreInWin(candidateWindows[rwi]);
                if (store) {
                    try {
                        var state = store.getState();
                        var attempt = findAttemptInState(state);
                        if (attempt) {
                            var rCount = countRawAttemptTasks(attempt);
                            if (rCount > bestAttemptCount) {
                                bestAttemptCount = rCount;
                                bestAttemptObj = attempt;
                                source = 'redux';
                            }
                        }
                    } catch (e) {}
                }
            }

            var tasks = bestAttemptObj ? extractTasksFromCapturedObject(bestAttemptObj) : [];

            function isLoadingOnlyText(txt) {
                var s = String(txt || '').replace(/\s+/g, ' ').trim().toLowerCase();
                if (!s) return true;
                return /^(?:загрузка|загружаем|идет загрузка|идёт загрузка|загрузка данных|подождите|пожалуйста, подождите|loading|please wait)[.!…:\s]*$/.test(s);
            }

            function stripLoadingPrefixSuffix(txt) {
                return String(txt || '')
                    .replace(/^\s*(?:(?:загрузка|загружаем|идет\s+загрузка|идёт\s+загрузка|подождите(?:\s+пожалуйста)?|loading)(?:[.!…:]+|\s+))(?=[А-ЯA-Z0-9«"'(])/i, '')
                    .replace(/\s+(?:загрузка|loading)(?:[.!…:\s]+)$/i, '')
                    .trim();
            }

            function isSubpartElement(el) {
                var cls = String(el.className || '') + ' ' + String(el.getAttribute('data-testid') || '');
                return /(?:title|header|stem|prompt|label|content|body|answer|option|variant|control|footer|actions|hint)/i.test(cls) &&
                    !/(?:card|item|task-item|taskItem|question-item|questionItem)/i.test(cls);
            }

            function isListWrapperElement(el, otherCandidates) {
                var cls = String(el.className || '') + ' ' + String(el.getAttribute('data-testid') || '');
                var explicitList = /(?:list|collection|container|wrapper|questions|tasks|all-tasks)/i.test(cls) &&
                    !/(?:card|item|single)/i.test(cls);
                var childCards = [];
                for (var i = 0; i < otherCandidates.length; i++) {
                    var other = otherCandidates[i];
                    if (other === el || !el.contains(other)) continue;
                    var isInsideAlreadyCounted = childCards.some(function(c) { return c.contains(other) || other.contains(c); });
                    if (isInsideAlreadyCounted) continue;
                    if (!isSubpartElement(other) || explicitList) {
                        var oTxt = (other.innerText || other.textContent || '').trim();
                        if (oTxt.length >= 20 || other.querySelector('img, input, textarea, select')) {
                            childCards.push(other);
                        }
                    }
                }
                return childCards.length >= 2;
            }

            function isInsideChromeContainer(el) {
                try {
                    return !!el.closest('nav, header, footer, [role="tablist"], [class*="pagination" i], [class*="Pagination"], [class*="stepper" i], [class*="Stepper"], [class*="task-nav" i], [class*="sidebar" i]');
                } catch (e) {
                    return false;
                }
            }

            function hasVisibleSpinner(docs) {
                for (var di = 0; di < docs.length; di++) {
                    try {
                        var loaders = docs[di].querySelectorAll('[role="progressbar"], [aria-busy="true"], [class*="spinner" i], [class*="Spinner"], [class*="loader" i], [class*="Loader"]');
                        for (var li = 0; li < loaders.length; li++) {
                            if (loaders[li].offsetParent !== null) return true;
                        }
                    } catch (e) {}
                }
                return false;
            }

            function collectVisibleDomTasks(stepLabelOverride) {
                var docs = collectCandidateDocsAndWindows().map(function(w) { return w.document; }).filter(Boolean);
                var selectors = [
                    '[data-testid*="question"]',
                    '[data-testid*="task"]',
                    '[class*="question"]',
                    '[class*="Question"]',
                    '[class*="task-item"]',
                    '[class*="TaskItem"]',
                    '[class*="taskCard" i]',
                    '[class*="questionCard" i]'
                ];
                var foundTasks = [];
                for (var docIdx = 0; docIdx < docs.length; docIdx++) {
                    var d = docs[docIdx];
                    var candidateSet = [];
                    for (var si = 0; si < selectors.length; si++) {
                        var found = d.querySelectorAll(selectors[si]);
                        for (var fi = 0; fi < found.length; fi++) {
                            var cel = found[fi];
                            if (cel && cel.offsetParent !== null && !isInsideChromeContainer(cel) && candidateSet.indexOf(cel) === -1) {
                                candidateSet.push(cel);
                            }
                        }
                    }
                    if (candidateSet.length === 0) continue;

                    var nonListCandidates = candidateSet.filter(function(el) {
                        return !isListWrapperElement(el, candidateSet);
                    });
                    var nodes = nonListCandidates.filter(function(el) {
                        return !nonListCandidates.some(function(other) { return other !== el && other.contains(el); });
                    });

                    nodes.forEach(function(el, idx) {
                        var clone = el.cloneNode(true);
                        var katexAnns = clone.querySelectorAll('annotation[encoding="application/x-tex"]');
                        for (var k = 0; k < katexAnns.length; k++) {
                            var kr = katexAnns[k].closest('.katex') || katexAnns[k].parentElement;
                            var tv = (katexAnns[k].textContent || '').trim();
                            if (kr && tv) kr.replaceWith(d.createTextNode(' ' + DOLLAR + tv + DOLLAR + ' '));
                        }
                        var noiseNodes = clone.querySelectorAll('script, style, noscript, svg, [role="progressbar"], [aria-busy="true"], [class*="spinner" i], [class*="Spinner"], [class*="loader" i], [class*="Loader"], [class*="skeleton" i], [class*="loading" i], [class*="Loading"], [class*="pagination" i], [class*="Pagination"], [class*="stepper" i], [class*="Stepper"], [class*="task-nav" i], [class*="timer" i], nav');
                        for (var ni = 0; ni < noiseNodes.length; ni++) {
                            try { noiseNodes[ni].remove(); } catch (e) {}
                        }
                        var btns = clone.querySelectorAll('button');
                        for (var bi = 0; bi < btns.length; bi++) {
                            var bt = (btns[bi].innerText || btns[bi].textContent || '').trim().toLowerCase();
                            if (/^(?:ответить|проверить|далее|назад|завершить|очистить|сбросить|подтвердить|сохранить|показать подсказку)[.!…]*$/.test(bt)) {
                                try { btns[bi].remove(); } catch (e) {}
                            }
                        }
                        var numStr = stepLabelOverride || String(idx + 1);
                        var imgs = el.querySelectorAll('img');
                        var tags = [];
                        for (var ii = 0; ii < imgs.length; ii++) {
                            var im = imgs[ii];
                            if (im.naturalWidth >= 80 && im.naturalHeight >= 80) {
                                var tg = registerImage(im.currentSrc || im.src, numStr);
                                if (tg && tags.indexOf(tg) === -1) tags.push(tg);
                            }
                        }
                        var rawNodeText = (clone.innerText || clone.textContent || '')
                            .replace(/\r\n/g, '\n')
                            .replace(/[ \t]+\n/g, '\n')
                            .replace(/\n[ \t]+/g, '\n')
                            .replace(/\n{3,}/g, '\n\n')
                            .replace(/[ \t]{2,}/g, ' ')
                            .trim();
                        var text = stripLoadingPrefixSuffix(rawNodeText);
                        if (!isLoadingOnlyText(text) || tags.length > 0) {
                            var finalTxt = isLoadingOnlyText(text) ? '' : text;
                            var domTask = { number: numStr, text: finalTxt };
                            if (tags.length > 0) domTask.imageTags = tags;
                            foundTasks.push(domTask);
                        }
                    });
                }
                if (stepLabelOverride && foundTasks.length > 1) {
                    var mergedTexts = [];
                    var mergedTags = [];
                    for (var mi = 0; mi < foundTasks.length; mi++) {
                        if (foundTasks[mi].text && mergedTexts.indexOf(foundTasks[mi].text) === -1) {
                            mergedTexts.push(foundTasks[mi].text);
                        }
                        var mTags = foundTasks[mi].imageTags || [];
                        for (var mti = 0; mti < mTags.length; mti++) {
                            if (mergedTags.indexOf(mTags[mti]) === -1) mergedTags.push(mTags[mti]);
                        }
                    }
                    var singleMerged = { number: stepLabelOverride, text: mergedTexts.join('\n') };
                    if (mergedTags.length > 0) singleMerged.imageTags = mergedTags;
                    return [singleMerged];
                }
                return foundTasks;
            }

            function collectNavButtonsAcrossDocs() {
                var docs = collectCandidateDocsAndWindows().map(function(w) { return w.document; }).filter(Boolean);
                var result = [];
                var seenLabels = {};
                for (var di = 0; di < docs.length; di++) {
                    var btns = docs[di].querySelectorAll(
                        '[role="tab"], [class*="pagination"] button, [class*="Pagination"] button, [class*="step"] button, [class*="Stepper"] button, [data-testid*="step"], [class*="task-nav"] button, [class*="navigation"] button'
                    );
                    for (var bi = 0; bi < btns.length; bi++) {
                        var btn = btns[bi];
                        if (!btn || btn.offsetParent === null) continue;
                        if (btn.closest('[class*="answer" i], [class*="option" i], [class*="variant" i], [data-testid*="answer"], [data-testid*="option"]')) continue;
                        var txt = (btn.innerText || btn.textContent || '').trim();
                        if (/^\d{1,2}$/.test(txt)) {
                            var nVal = parseInt(txt, 10);
                            if (nVal >= 1 && nVal <= 60 && !seenLabels[txt]) {
                                seenLabels[txt] = true;
                                result.push(btn);
                            }
                        }
                    }
                }
                return result;
            }

            function getDomTasksSignature(taskList) {
                if (!Array.isArray(taskList) || taskList.length === 0) return '';
                return taskList.map(function(t) {
                    return String(t.text || '').slice(0, 140) + '|' + String((t.imageTags || []).length);
                }).join('||');
            }

            function waitForStepTasks(prevSig, label) {
                var attempts = 0;
                function poll() {
                    attempts++;
                    var docs = collectCandidateDocsAndWindows().map(function(w) { return w.document; }).filter(Boolean);
                    var stepTasks = collectVisibleDomTasks(label);
                    var curSig = getDomTasksSignature(stepTasks);
                    var spinning = hasVisibleSpinner(docs);
                    var ready = stepTasks.length > 0 && !spinning && (curSig !== prevSig || attempts >= 4);
                    if (ready || attempts >= 12) {
                        return Promise.resolve(stepTasks);
                    }
                    return new Promise(function(res) { setTimeout(res, 80); }).then(poll);
                }
                return new Promise(function(res) { setTimeout(res, 90); }).then(poll);
            }

            function collectAllDomPagesIfNeeded() {
                if (tasks.length > 0) return Promise.resolve();
                var navButtons = collectNavButtonsAcrossDocs();

                if (navButtons.length >= 2 && navButtons.length <= 60) {
                    source = 'dom_paginated';
                    var activeBefore = navButtons.find(function(b) {
                        var cls = (b.className || '').toLowerCase();
                        return b.getAttribute('aria-selected') === 'true' || b.getAttribute('aria-current') || cls.indexOf('active') !== -1 || cls.indexOf('current') !== -1;
                    });
                    var stepIndex = 0;
                    var prevSig = getDomTasksSignature(collectVisibleDomTasks('init'));
                    var collectedByStep = {};
                    function visitNext() {
                        if (stepIndex >= navButtons.length) {
                            if (activeBefore && activeBefore.click) {
                                try { activeBefore.click(); } catch (e) {}
                            }
                            return Promise.resolve();
                        }
                        var btn = navButtons[stepIndex++];
                        var label = (btn.innerText || btn.textContent || '').trim();
                        try { btn.click(); } catch (e) {}
                        return waitForStepTasks(prevSig, label).then(function(stepTasks) {
                            if (stepTasks.length > 0 && !collectedByStep[label]) {
                                collectedByStep[label] = true;
                                prevSig = getDomTasksSignature(stepTasks);
                                for (var si = 0; si < stepTasks.length; si++) {
                                    tasks.push(stepTasks[si]);
                                }
                            }
                            return visitNext();
                        });
                    }
                    return visitNext();
                }

                var domTasks = collectVisibleDomTasks(null);
                if (domTasks.length > 0) {
                    source = 'dom';
                    tasks = domTasks;
                } else {
                    var allDocs = collectCandidateDocsAndWindows().map(function(w) { return w.document; }).filter(Boolean);
                    for (var ad = 0; ad < allDocs.length; ad++) {
                        var allDomImgs = allDocs[ad].querySelectorAll('img');
                        for (var di = 0; di < allDomImgs.length; di++) {
                            var dim = allDomImgs[di];
                            if (dim.complete && dim.naturalWidth >= 80 && dim.naturalHeight >= 80 && dim.src) {
                                registerImage(dim.currentSrc || dim.src, 1);
                            }
                        }
                    }
                }
                return Promise.resolve();
            }

            function fetchImageAsDataUrl(url) {
                var ctrl = (typeof AbortController !== 'undefined') ? new AbortController() : null;
                var timer = ctrl ? setTimeout(function() { try { ctrl.abort(); } catch (e) {} }, 5000) : null;
                var opts = ctrl ? { credentials: 'include', signal: ctrl.signal } : { credentials: 'include' };
                return fetch(url, opts).then(function(resp) {
                    if (timer) clearTimeout(timer);
                    if (!resp.ok) throw new Error('HTTP ' + resp.status);
                    return resp.blob();
                }).then(function(blob) {
                    if (blob && blob.type && blob.type.toLowerCase().indexOf('svg') !== -1) {
                        return '';
                    }
                    return new Promise(function(resolve) {
                        var reader = new FileReader();
                        reader.onloadend = function() { resolve(typeof reader.result === 'string' ? reader.result : ''); };
                        reader.onerror = function() { resolve(''); };
                        reader.readAsDataURL(blob);
                    });
                }).catch(function() {
                    return new Promise(function(resolve) {
                        try {
                            var img = new Image();
                            img.crossOrigin = 'anonymous';
                            img.onload = function() {
                                try {
                                    var w = img.naturalWidth || img.width;
                                    var h = img.naturalHeight || img.height;
                                    if (w < 64 || h < 64) { resolve(''); return; }
                                    var canvas = document.createElement('canvas');
                                    canvas.width = w;
                                    canvas.height = h;
                                    canvas.getContext('2d').drawImage(img, 0, 0);
                                    resolve(canvas.toDataURL('image/png'));
                                } catch (err) { resolve(''); }
                            };
                            img.onerror = function() { resolve(''); };
                            img.src = url;
                        } catch (e) { resolve(''); }
                    });
                });
            }

            collectAllDomPagesIfNeeded().then(function() {
                var limitedImages = imageRegistry.slice(0, 32);
                Promise.all(limitedImages.map(function(entry) {
                    if (entry.url.indexOf('data:') === 0) {
                        return Promise.resolve({ url: entry.url, dataUrl: entry.url, tag: entry.tag, tasks: entry.tasks });
                    }
                    return fetchImageAsDataUrl(entry.url).then(function(dataUrl) {
                        return { url: entry.url, dataUrl: dataUrl || '', tag: entry.tag, tasks: entry.tasks };
                    });
                })).then(function(resolvedImages) {
                    var payload = JSON.stringify({
                        title: document.title || '',
                        url: window.location.href || '',
                        source: source,
                        tasks: tasks,
                        images: resolvedImages,
                        rawText: tasks.length === 0 ? ((document.body && document.body.innerText) ? document.body.innerText.trim() : '') : ''
                    });
                    if (window.MeshCdzBridge && typeof window.MeshCdzBridge.onTasksExtracted === 'function') {
                        window.MeshCdzBridge.onTasksExtracted(NONCE, payload);
                    }
                }).catch(function() {
                    var payload = JSON.stringify({
                        title: document.title || '',
                        url: window.location.href || '',
                        source: source,
                        tasks: tasks,
                        images: limitedImages.map(function(e) { return { url: e.url, dataUrl: '', tag: e.tag, tasks: e.tasks }; }),
                        rawText: tasks.length === 0 ? ((document.body && document.body.innerText) ? document.body.innerText.trim() : '') : ''
                    });
                    if (window.MeshCdzBridge && typeof window.MeshCdzBridge.onTasksExtracted === 'function') {
                        window.MeshCdzBridge.onTasksExtracted(NONCE, payload);
                    }
                });
            });
        })();
    """.trimIndent()
}

private fun buildCdzTryClickStartJs(): String {
    return """
        (function() {
            function norm(s) { return String(s || '').replace(/\s+/g, ' ').trim().toLowerCase(); }
            var startKws = ['начать выполнение', 'начать тестирование', 'начать тест', 'начать попытку', 'продолжить выполнение', 'продолжить', 'начать'];
            var banKws = ['заверш', 'сдать', 'выйт', 'назад', 'отмен', 'удалить'];
            var docs = [document];
            try {
                var iframes = document.querySelectorAll('iframe');
                for (var i = 0; i < iframes.length; i++) {
                    if (iframes[i].contentDocument) docs.push(iframes[i].contentDocument);
                }
            } catch (e) {}
            for (var d = 0; d < docs.length; d++) {
                var btns = docs[d].querySelectorAll('button, [role="button"], a[role="button"]');
                for (var b = 0; b < btns.length; b++) {
                    var el = btns[b];
                    if (el.disabled) continue;
                    var r = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                    if (!r || r.width <= 0 || r.height <= 0) continue;
                    var t = norm(el.innerText || el.textContent || el.getAttribute('aria-label'));
                    if (!t || t.length > 40) continue;
                    if (banKws.some(function(k) { return t.indexOf(k) !== -1; })) continue;
                    if (startKws.some(function(k) { return t === k || t.indexOf(k) === 0; })) {
                        try { el.click(); return true; } catch (e) {}
                    }
                }
            }
            return false;
        })();
    """.trimIndent()
}
