@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package ru.mesh.expressive.feature.cdz

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Web
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import ru.mesh.expressive.ui.components.M3ConnectedButtonGroup
import androidx.compose.material3.AlertDialog
import ru.mesh.expressive.ui.components.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import ru.mesh.expressive.ui.components.FilledTonalButton
import androidx.compose.material3.Icon
import ru.mesh.expressive.ui.components.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import ru.mesh.expressive.ui.components.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import ru.mesh.expressive.ui.components.TextButton
import ru.mesh.expressive.ui.components.rememberM3PressMorphShape
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import ru.mesh.expressive.data.local.CdzCookieJar
import ru.mesh.expressive.data.repository.CdzSolveClient
import ru.mesh.expressive.ui.components.AiCopyTasksIcon
import ru.mesh.expressive.ui.components.ExpressiveIconButton
import ru.mesh.expressive.ui.components.LocalBlurredWallpaper
import ru.mesh.expressive.ui.components.M3CircularWavyLoader
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.ExpressiveHeroShape
import ru.mesh.expressive.ui.theme.PillShape

/**
 * Нативное окно ЦДЗ (порт MESHFOSS `CdzNativeScreen`) на Compose expressive.
 *
 * Экран не содержит сетевой логики: он рисует [CdzSolveViewModel] и вызывает
 * её команды. Так UI остаётся модульным, а прохождение попытки можно менять
 * независимо от вёрстки.
 */
@Composable
fun CdzNativeScreen(
    viewModel: CdzSolveViewModel,
    title: String = "ЦДЗ",
    pageUrl: String = CdzSolveClient.BASE,
    hasWallpaper: Boolean = false,
    prefillAnswersText: String? = null,
    autoApplyAndFinish: Boolean = false,
    magicAutoMode: Boolean = false,
    onAutoCompleted: (() -> Unit)? = null,
    onClose: () -> Unit,
    onOpenResult: (String) -> Unit,
    onOpenInBrowser: (() -> Unit)? = null,
    onOpenExternalBrowser: (() -> Unit)? = null,
    onOpenArchiveUrl: ((url: String, title: String) -> Unit)? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmStart by remember { mutableStateOf(false) }
    var eomAuthVisible by remember { mutableStateOf(false) }
    var timerDialogVisible by remember { mutableStateOf(false) }
    var archiveSheetVisible by remember { mutableStateOf(false) }

    LaunchedEffect(title) {
        viewModel.updateTestTitle(title)
    }

    LaunchedEffect(viewModel.requiresEomAuth) {
        if (viewModel.requiresEomAuth) {
            eomAuthVisible = true
        }
    }

    val effectiveMagicMode = magicAutoMode || CdzMagicAutoSession.batchMagicArmed
    val magicSessionKey = remember(pageUrl, prefillAnswersText, effectiveMagicMode) {
        "$pageUrl|${prefillAnswersText.orEmpty().hashCode()}|$effectiveMagicMode"
    }
    var magicAttemptStarted by remember(magicSessionKey) { mutableStateOf(false) }
    var magicProcessed by remember(magicSessionKey) { mutableStateOf(false) }
    var magicCancelled by remember(magicSessionKey) { mutableStateOf(false) }
    var magicBannerText by remember(magicSessionKey) { mutableStateOf<String?>(null) }
    var magicWaitingForResult by remember(magicSessionKey) { mutableStateOf(false) }
    var magicAutoCompletedFired by remember(magicSessionKey) { mutableStateOf(false) }

    LaunchedEffect(
        viewModel.phase,
        viewModel.busy,
        viewModel.tasks.size,
        prefillAnswersText,
        autoApplyAndFinish,
        effectiveMagicMode,
        magicCancelled,
    ) {
        val rawPrefill = prefillAnswersText?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (magicProcessed || magicCancelled) return@LaunchedEffect

        if (viewModel.phase == CdzPhase.Choice && !viewModel.busy && !magicAttemptStarted) {
            magicAttemptStarted = true
            magicBannerText = "Автоподстановка JSON: запускаем попытку..."
            viewModel.beginAttempt()
            return@LaunchedEffect
        }
        if (viewModel.phase == CdzPhase.Game && viewModel.tasks.isNotEmpty() && !viewModel.busy) {
            magicProcessed = true
            try {
                // Автоподстановка предзагруженного JSON: 100% без задержки
                val (parsed, injection) = viewModel.parseScriptAnswersWithAccuracy(
                    rawScript = rawPrefill,
                    minAccuracyPct = 100,
                    maxAccuracyPct = 100,
                    targetTasks = viewModel.tasks,
                )
                if (parsed.error != null || injection == null) {
                    magicBannerText = null
                    snackbar.showSnackbar("Автоподстановка: ${parsed.error ?: "проверьте формат ответов"}")
                    return@LaunchedEffect
                }

                val shouldFinish = autoApplyAndFinish || effectiveMagicMode
                if (magicCancelled) {
                    magicBannerText = null
                    return@LaunchedEffect
                }

                val smCdz = ru.mesh.expressive.data.local.SessionManager(context)
                val staggeredSec = if (smCdz.cdzStaggeredInsertEnabled) smCdz.cdzStaggeredDelaySec.coerceIn(0, 30) else 0
                magicBannerText = if (staggeredSec > 0) {
                    "Поэтапная вставка ответов (${injection.adjustedAnswers.size}, пауза ~${staggeredSec}с)..."
                } else {
                    "Автосдача: сохраняем ответы (${injection.adjustedAnswers.size})..."
                }
                val report = viewModel.applyAndSaveAiPreviewAnswers(
                    selectedAnswers = injection.adjustedAnswers,
                    delayPerTaskSec = staggeredSec,
                )
                when {
                    report.fatalError != null -> {
                        magicBannerText = null
                        snackbar.showSnackbar("Автоподстановка: ${report.fatalError}")
                    }
                    report.savedCount > 0 -> {
                        if (shouldFinish && !magicCancelled) {
                            magicBannerText = "Автосдача: отправляем тест..."
                            var waitTicks = 0
                            while (viewModel.busy && waitTicks < 50) {
                                delay(100L)
                                waitTicks++
                            }
                            if (!magicCancelled) {
                                magicWaitingForResult = true
                                viewModel.finishAttempt()
                            }
                        } else {
                            magicBannerText = null
                            snackbar.showSnackbar(
                                "Вставлено ответов: ${report.savedCount} из ${report.totalAttempted}"
                            )
                        }
                    }
                    else -> {
                        magicBannerText = null
                        val hint = report.warnings.firstOrNull() ?: "проверьте формат ответов"
                        snackbar.showSnackbar("Не удалось вставить ответы: $hint")
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                magicBannerText = null
                snackbar.showSnackbar("Автосдача: ${failure.message ?: "ошибка"}")
            }
        }
    }

    LaunchedEffect(viewModel.result, magicWaitingForResult, magicCancelled) {
        if (viewModel.result != null && magicWaitingForResult && !magicCancelled && !magicAutoCompletedFired) {
            magicAutoCompletedFired = true
            magicBannerText = null
            val explicitCallback = onAutoCompleted
            if (explicitCallback != null) {
                viewModel.dismissResult()
                explicitCallback()
            } else if (CdzMagicAutoSession.notifyCompleted()) {
                viewModel.dismissResult()
            }
        }
    }
    var aiSheetVisible by remember { mutableStateOf(false) }
    var aiPreparedAssets by remember(viewModel.attemptId) { mutableStateOf<CdzAiPreparedState?>(null) }
    var aiPreparingImages by remember { mutableStateOf(false) }
    var aiImageCount by remember(viewModel.attemptId, viewModel.tasks) { mutableIntStateOf(0) }
    var aiPromptMode by remember { mutableStateOf(CdzPromptMode.SCRIPT) }
    var aiScriptText by remember(viewModel.attemptId) { mutableStateOf("") }
    var aiApplyingScript by remember { mutableStateOf(false) }
    var aiReport by remember(viewModel.attemptId) { mutableStateOf<CdzAiBatchSaveReport?>(null) }
    var aiExportFeedback by remember { mutableStateOf<String?>(null) }
    var aiOnlyUnsolved by remember(viewModel.attemptId) { mutableStateOf(false) }
    var aiPreviewItems by remember(viewModel.attemptId) { mutableStateOf<List<CdzAiPreviewItem>>(emptyList()) }
    var aiDelayedPerTaskSec by remember(viewModel.attemptId) { mutableIntStateOf(60) }
    var pendingSingleTimingConfirm by remember(viewModel.attemptId) { mutableStateOf(false) }
    val unsolvedTasks = remember(viewModel.tasks, viewModel.saved, viewModel.draft) {
        viewModel.tasks.filterNot { viewModel.isDone(it.id) }
    }
    val hasPartialProgress = unsolvedTasks.isNotEmpty() && unsolvedTasks.size < viewModel.tasks.size
    val activeAiTasks = if (hasPartialProgress && aiOnlyUnsolved) unsolvedTasks else viewModel.tasks

    val jsonFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val loaded = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        if (loaded.isBlank()) {
            Toast.makeText(context, "Файл пустой или не удалось прочитать", Toast.LENGTH_SHORT).show()
        } else {
            aiScriptText = loaded
            val (parsedPreview, _) = buildPreviewItemsFromScript(loaded, viewModel.tasks, activeAiTasks)
            aiPreviewItems = parsedPreview
            viewModel.updateAiRecommendedTimingFromScript(loaded, activeAiTasks.size)
            aiReport = null
            Toast.makeText(context, "JSON загружен из файла", Toast.LENGTH_SHORT).show()
        }
    }

    fun refreshAiAssetsFor(targetTasks: List<CdzTask>) {
        val extracted = collectCdzImages(targetTasks)
        aiImageCount = extracted.imagesArray.length()
        aiPreparedAssets = null
        if (aiImageCount > 0 && !aiPreparingImages) {
            aiPreparingImages = true
            coroutineScope.launch {
                try {
                    aiPreparedAssets = prepareNativeCdzAiAssets(
                        context = context,
                        pageUrl = pageUrl,
                        tasks = targetTasks,
                        cookieHeader = viewModel.sessionCookieHeader(),
                    )
                } finally {
                    aiPreparingImages = false
                }
            }
        }
    }

    fun resultUrl(attemptId: Long) =
        "${CdzSolveClient.BASE}/exam/challenge/${viewModel.challengeCode}/attempt/$attemptId"

    LaunchedEffect(viewModel.message) {
        val text = viewModel.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeMessage()
    }

    fun requestClose() {
        if (viewModel.phase == CdzPhase.Game && viewModel.hasUnsaved) {
            confirmLeave = true
        } else {
            onClose()
        }
    }

    BackHandler { requestClose() }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = if (hasWallpaper) {
                Color.Transparent
            } else {
                MaterialTheme.colorScheme.background.copy(alpha = 1f)
            },
            topBar = {
                CdzHeader(
                    title = title,
                    showHistory = viewModel.phase != CdzPhase.Loading,
                    showArchive = viewModel.phase != CdzPhase.Game,
                    showCopyAi = viewModel.phase == CdzPhase.Game && viewModel.tasks.isNotEmpty(),
                    exportingAi = aiPreparingImages && !aiSheetVisible,
                    hasWallpaper = hasWallpaper,
                    onClose = ::requestClose,
                    onCopyForAi = {
                        aiExportFeedback = null
                        aiSheetVisible = true
                        refreshAiAssetsFor(activeAiTasks)
                    },
                    onHistory = viewModel::showHistory,
                    onArchive = { archiveSheetVisible = true },
                    onRefresh = viewModel::openChallenge,
                    onOpenInBrowser = onOpenInBrowser,
                    onOpenExternalBrowser = onOpenExternalBrowser,
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (viewModel.phase == CdzPhase.Game) {
                    val currentId = viewModel.tasks.getOrNull(viewModel.current)?.id
                    val currentSaved = currentId != null && viewModel.isDone(currentId)
                    ProvideOpaqueCdzSurfaces {
                        GameActions(
                            busy = viewModel.busy,
                            canPrev = viewModel.current > 0,
                            canNext = viewModel.current < viewModel.total - 1,
                            isCurrentSaved = currentSaved,
                            onPrev = { viewModel.selectTask(viewModel.current - 1) },
                            onNext = { viewModel.selectTask(viewModel.current + 1) },
                            onSave = viewModel::saveCurrent,
                        )
                    }
                }
            },
        ) { padding ->
        ProvideOpaqueCdzSurfaces {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                AnimatedVisibility(
                    visible = !magicBannerText.isNullOrBlank(),
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = magicBannerText.orEmpty(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        magicCancelled = true
                                        magicWaitingForResult = false
                                        magicBannerText = null
                                        CdzMagicAutoSession.notifyCancelled()
                                    },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Text("Отмена", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = viewModel.autoFinishActive && viewModel.phase == CdzPhase.Choice,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Таймер сдачи активен: ${formatCdzTimer(viewModel.autoFinishRemainingSec)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilledTonalButton(
                                    onClick = { timerDialogVisible = true },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Text("Продлить / изменить", style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.cancelAutoFinish() },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Text("Отменить", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    AnimatedContent(
                        targetState = viewModel.phase,
                        transitionSpec = { cdzPhaseTransition() },
                        label = "cdzPhase",
                        modifier = Modifier.fillMaxSize(),
                    ) { phase ->
                        when (phase) {
                            CdzPhase.Loading -> LoadingPanel(
                                error = viewModel.error,
                                requiresEomAuth = viewModel.requiresEomAuth,
                                onAuthenticateEom = { eomAuthVisible = true },
                                onRetry = viewModel::openChallenge,
                                onOpenInBrowser = onOpenInBrowser,
                            )
                            CdzPhase.Choice -> ChoicePanel(
                                viewModel = viewModel,
                                onAuthenticateEom = { eomAuthVisible = true },
                                onContinue = viewModel::beginAttempt,
                                onStart = { confirmStart = true },
                                onHistory = viewModel::showHistory,
                                onArchive = { archiveSheetVisible = true },
                                onOpenInBrowser = onOpenInBrowser,
                            )
                            CdzPhase.Game -> GamePanel(
                                viewModel = viewModel,
                                onFinish = { confirmFinish = true },
                                onTimerClick = { timerDialogVisible = true },
                                onOpenInBrowser = onOpenInBrowser,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmStart) {
        AlertDialog(
            onDismissRequest = { confirmStart = false },
            shape = ExpressiveHeroShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text("Начать попытку?") },
            text = {
                Text(
                    if (viewModel.attemptCount > 0) {
                        "У вас уже было попыток: ${viewModel.attemptCount}. Новая начнётся сразу после подтверждения."
                    } else {
                        "Новая попытка начнётся сразу после подтверждения."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmStart = false
                        viewModel.beginAttempt()
                    },
                    shape = PillShape,
                ) { Text("Начать") }
            },
            dismissButton = {
                TextButton(onClick = { confirmStart = false }) { Text("Отмена") }
            },
        )
    }

    if (confirmFinish) {
        CdzConfirmFinishDialog(
            done = viewModel.solvedCount,
            total = viewModel.total,
            hasUnsaved = viewModel.hasUnsaved,
            onConfirm = {
                confirmFinish = false
                viewModel.finishAttempt()
            },
            onDismiss = { confirmFinish = false },
        )
    }

    if (confirmLeave) {
        CdzConfirmLeaveDialog(
            onConfirm = {
                confirmLeave = false
                onClose()
            },
            onDismiss = { confirmLeave = false },
        )
    }

    viewModel.result?.let { result ->
        AlertDialog(
            onDismissRequest = {
                viewModel.dismissResult()
                onClose()
            },
            shape = ExpressiveHeroShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Попытка завершена") },
            text = {
                Text(
                    if (result.score >= 0 && result.max >= 0) {
                        "Результат: ${result.score} из ${result.max}."
                    } else {
                        "Ответы отправлены на проверку."
                    }
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (viewModel.attemptId > 0L) {
                        TextButton(onClick = {
                            val attempt = viewModel.attemptId
                            viewModel.dismissResult()
                            onOpenResult(resultUrl(attempt))
                            onClose()
                        }) { Text("Результат") }
                    }
                    TextButton(onClick = {
                        viewModel.dismissResult()
                        onClose()
                    }) { Text("Закрыть") }
                }
            },
        )
    }

    if (viewModel.historyVisible) {
        AlertDialog(
            onDismissRequest = viewModel::dismissHistory,
            shape = ExpressiveHeroShape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("История попыток") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (viewModel.historyLoading) {
                        M3CircularWavyLoader(size = 24.dp)
                    }
                    val error = viewModel.historyError
                    when {
                        error != null && viewModel.historyAttempts.isEmpty() -> {
                            Text(error, color = MaterialTheme.colorScheme.error)
                        }
                        viewModel.historyAttempts.isEmpty() && !viewModel.historyLoading -> {
                            Text("Завершённых попыток пока нет.")
                        }
                        else -> {
                            viewModel.historyAttempts.forEach { entry ->
                                HistoryRow(
                                    entry = entry,
                                    onClick = {
                                        viewModel.dismissHistory()
                                        onOpenResult(resultUrl(entry.attemptId))
                                        onClose()
                                    },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        viewModel.dismissHistory()
                        archiveSheetVisible = true
                    }) {
                        Text("Архив ЦДЗ")
                    }
                    TextButton(onClick = viewModel::dismissHistory) {
                        Text("Закрыть")
                    }
                }
            },
        )
    }

    ProvideOpaqueCdzSurfaces {
        CdzAiAssistantSheet(
            visible = aiSheetVisible,
            taskCount = viewModel.tasks.size,
            unsolvedCount = unsolvedTasks.size,
            onlyUnsolved = aiOnlyUnsolved,
            onOnlyUnsolvedChange = { enabled ->
                aiOnlyUnsolved = enabled
                aiExportFeedback = null
                val nextTasks = if (hasPartialProgress && enabled) unsolvedTasks else viewModel.tasks
                refreshAiAssetsFor(nextTasks)
            },
                imageCount = aiImageCount,
                preparedImagesCount = aiPreparedAssets?.preparedImages?.size ?: 0,
                preparingImages = aiPreparingImages,
                promptMode = aiPromptMode,
                onPromptModeChange = { aiPromptMode = it },
                exportFeedback = aiExportFeedback,
                onExport = { mode, destination ->
                    coroutineScope.launch {
                        val status = performCdzAiExport(
                            context = context,
                            title = title,
                            tasks = activeAiTasks,
                            mode = mode,
                            assets = aiPreparedAssets,
                            destination = destination,
                            studentClassName = viewModel.studentClassName,
                        )
                        aiExportFeedback = status
                        Toast.makeText(context, status, Toast.LENGTH_SHORT).show()
                    }
                },
                scriptText = aiScriptText,
                onScriptTextChange = {
                    aiScriptText = it
                    if (it.isBlank()) {
                        aiPreviewItems = emptyList()
                        viewModel.clearAiRecommendedTiming()
                    } else {
                        val (parsedPreview, _) = buildPreviewItemsFromScript(it, viewModel.tasks, activeAiTasks)
                        aiPreviewItems = parsedPreview
                        viewModel.updateAiRecommendedTimingFromScript(it, activeAiTasks.size)
                    }
                    if (aiReport != null) aiReport = null
                },
                onPasteScript = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val pasted = clipboard.primaryClip
                        ?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)
                        ?.coerceToText(context)
                        ?.toString()
                        .orEmpty()
                    if (pasted.isBlank()) {
                        Toast.makeText(context, "В буфере обмена нет текста", Toast.LENGTH_SHORT).show()
                    } else {
                        aiScriptText = pasted
                        val (parsedPreview, _) = buildPreviewItemsFromScript(pasted, viewModel.tasks, activeAiTasks)
                        aiPreviewItems = parsedPreview
                        viewModel.updateAiRecommendedTimingFromScript(pasted, activeAiTasks.size)
                        aiReport = null
                    }
                },
                onPickJsonFile = {
                    runCatching {
                        jsonFilePickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }.onFailure {
                        Toast.makeText(context, "Не удалось открыть выбор файла", Toast.LENGTH_SHORT).show()
                    }
                },
                onClearScript = {
                    aiScriptText = ""
                    aiPreviewItems = emptyList()
                    aiReport = null
                    viewModel.clearAiRecommendedTiming()
                },
                applyingScript = aiApplyingScript,
                previewItems = aiPreviewItems,
                onTogglePreviewItem = { taskId ->
                    aiPreviewItems = aiPreviewItems.map { item ->
                        if (item.taskId == taskId && item.answerJson != null) {
                            item.copy(selected = !item.selected)
                        } else item
                    }
                },
                delayedPerTaskSec = aiDelayedPerTaskSec,
                onDelayedPerTaskSecChange = { aiDelayedPerTaskSec = it },
                delayedSendStatus = viewModel.delayedSendStatus,
                aiTimingBadgeText = if (viewModel.hasAiRecommendedTime) {
                    CdzHumanTimingHelper.formatHumanTimeBadge(
                        minutes = viewModel.aiRecommendedMinutes,
                        className = viewModel.studentClassName,
                        isAiExplicit = viewModel.aiTimingIsExplicit,
                    )
                } else {
                    null
                },
                onApplyScript = {
                    val selectedItems = aiPreviewItems.filter { it.selected && it.answerJson != null }
                    val selectedMap = selectedItems.associate { it.taskId to it.answerJson!! }
                    if (aiApplyingScript || (selectedMap.isEmpty() && aiScriptText.isBlank())) {
                        return@CdzAiAssistantSheet
                    }
                    val hasValidAnswers = selectedMap.isNotEmpty() ||
                        parseAiScriptResponse(aiScriptText, activeAiTasks).let {
                            it.error == null && it.answersByTaskId.isNotEmpty()
                        }
                    if (hasValidAnswers) {
                        pendingSingleTimingConfirm = true
                    } else {
                        aiApplyingScript = true
                        aiReport = null
                        coroutineScope.launch {
                            try {
                                val smCdz = ru.mesh.expressive.data.local.SessionManager(context)
                                val staggeredSec = if (smCdz.cdzStaggeredInsertEnabled) smCdz.cdzStaggeredDelaySec.coerceIn(0, 30) else 0
                                aiReport = viewModel.applyAndSaveAiScriptAnswers(
                                    rawScript = aiScriptText,
                                    targetTasks = activeAiTasks,
                                    delayPerTaskSec = staggeredSec
                                )
                            } finally {
                                aiApplyingScript = false
                            }
                        }
                    }
                },
                onApplyScriptDelayed = {
                    val selectedItems = aiPreviewItems.filter { it.selected && it.answerJson != null }
                    val selectedMap = selectedItems.associate { it.taskId to it.answerJson!! }
                    val confidenceMap = selectedItems.associate { it.taskId to it.confidence.label }
                    if (aiApplyingScript || (selectedMap.isEmpty() && aiScriptText.isBlank())) {
                        return@CdzAiAssistantSheet
                    }
                    aiApplyingScript = true
                    aiReport = null
                    coroutineScope.launch {
                        try {
                            val res = if (selectedMap.isNotEmpty()) {
                                viewModel.applyAndSaveAiPreviewAnswers(
                                    selectedAnswers = selectedMap,
                                    delayPerTaskSec = aiDelayedPerTaskSec,
                                    confidenceByTaskId = confidenceMap,
                                )
                            } else {
                                viewModel.applyAndSaveAiScriptAnswers(
                                    rawScript = aiScriptText,
                                    targetTasks = activeAiTasks,
                                    delayPerTaskSec = aiDelayedPerTaskSec,
                                )
                            }
                            aiReport = res
                            if (res.fatalError == null && res.savedCount > 0) {
                                Toast.makeText(
                                    context,
                                    "Сохранено ответов: ${res.savedCount} из ${res.totalAttempted}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        } finally {
                            aiApplyingScript = false
                        }
                    }
                },
                onOpenInBrowser = onOpenInBrowser,
            report = aiReport,
            onDismiss = { aiSheetVisible = false },
        )
    }

    if (pendingSingleTimingConfirm) {
        val suggestedEstimate = remember(aiScriptText, activeAiTasks.size, viewModel.studentClassName) {
            viewModel.computeSuggestedHumanTiming(aiScriptText, activeAiTasks.size)
        }
        val confirmEntry = CdzTimingConfirmEntry(
            index = 0,
            title = title.ifBlank { "ЦДЗ" },
            taskCountHint = activeAiTasks.size,
            aiMinutes = suggestedEstimate.baseMinutes,
            isAiExplicit = suggestedEstimate.source == HumanTimeSource.AI_EXPLICIT,
            selectedMinutes = if (viewModel.hasAiRecommendedTime) {
                viewModel.aiRecommendedMinutes
            } else {
                suggestedEstimate.baseMinutes
            },
        )
        CdzHumanTimingConfirmDialog(
            entries = listOf(confirmEntry),
            studentClassName = viewModel.studentClassName,
            isBatchMode = false,
            onConfirm = { selectedMapByIndex ->
                pendingSingleTimingConfirm = false
                val chosenMinutes = selectedMapByIndex[0] ?: 0
                val selectedItems = aiPreviewItems.filter { it.selected && it.answerJson != null }
                val selectedMap = selectedItems.associate { it.taskId to it.answerJson!! }
                val confidenceMap = selectedItems.associate { it.taskId to it.confidence.label }
                if (aiApplyingScript || (selectedMap.isEmpty() && aiScriptText.isBlank())) {
                    return@CdzHumanTimingConfirmDialog
                }
                aiApplyingScript = true
                aiReport = null
                coroutineScope.launch {
                    try {
                        val res = if (selectedMap.isNotEmpty()) {
                            viewModel.applyAndSaveAiPreviewAnswers(
                                selectedAnswers = selectedMap,
                                delayPerTaskSec = 0,
                                confidenceByTaskId = confidenceMap,
                            )
                        } else {
                            val smCdz = ru.mesh.expressive.data.local.SessionManager(context)
                            val staggeredSec = if (smCdz.cdzStaggeredInsertEnabled) smCdz.cdzStaggeredDelaySec.coerceIn(0, 30) else 0
                            viewModel.applyAndSaveAiScriptAnswers(
                                rawScript = aiScriptText,
                                targetTasks = activeAiTasks,
                                delayPerTaskSec = staggeredSec
                            )
                        }
                        aiReport = res
                        if (res.fatalError == null && res.savedCount > 0) {
                            if (chosenMinutes > 0) {
                                val jitteredSec = viewModel.setAiRecommendedMinutes(
                                    minutes = chosenMinutes,
                                    isExplicit = suggestedEstimate.source == HumanTimeSource.AI_EXPLICIT &&
                                        chosenMinutes == suggestedEstimate.baseMinutes,
                                )
                                aiSheetVisible = false
                                viewModel.startAutoFinishHumanSeconds(
                                    totalSeconds = jitteredSec.toLong(),
                                    testTitle = title,
                                )
                                Toast.makeText(
                                    context,
                                    "Ответы сохранены (${res.savedCount}/${res.totalAttempted}) · ИИ-таймер: ${formatCdzTimer(jitteredSec.toLong())}",
                                    Toast.LENGTH_LONG,
                                ).show()
                            } else {
                                viewModel.clearAiRecommendedTiming()
                                Toast.makeText(
                                    context,
                                    "Сохранено ответов: ${res.savedCount} из ${res.totalAttempted}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    } finally {
                        aiApplyingScript = false
                    }
                }
            },
            onDismiss = { pendingSingleTimingConfirm = false },
        )
    }

    if (eomAuthVisible) {
        CdzEomAuthDialog(
            entryUrl = viewModel.eomAuthEntryUrl,
            seedCookies = viewModel::seedEomWebViewCookies,
            onCompleted = { capturedCookies ->
                eomAuthVisible = false
                viewModel.onEomAuthCompleted(capturedCookies)
            },
            onOpenInBrowser = onOpenInBrowser?.let { openInBrowser ->
                {
                    eomAuthVisible = false
                    openInBrowser()
                }
            },
            onDismiss = { eomAuthVisible = false },
        )
    }

    if (timerDialogVisible) {
        val onTimerStartedMinimize: () -> Unit = {
            Toast.makeText(
                context,
                "Таймер сдачи запущен в фоне — тест свёрнут",
                Toast.LENGTH_SHORT,
            ).show()
            onClose()
        }
        CdzAutoFinishTimerDialog(
            isActive = viewModel.autoFinishActive,
            remainingSec = viewModel.autoFinishRemainingSec,
            taskCount = viewModel.total,
            aiRecommendedSeconds = viewModel.aiRecommendedSeconds,
            aiRecommendedMinutes = viewModel.aiRecommendedMinutes,
            aiTimingIsExplicit = viewModel.aiTimingIsExplicit,
            studentClassName = viewModel.studentClassName,
            onStartPerTask = { perTaskSec ->
                timerDialogVisible = false
                viewModel.startAutoFinishPerTask(
                    perTaskSeconds = perTaskSec,
                    taskCount = viewModel.total,
                    testTitle = title,
                    onStarted = onTimerStartedMinimize,
                )
            },
            onStartInterval = { h, m, s ->
                timerDialogVisible = false
                viewModel.startAutoFinishIn(
                    hours = h,
                    minutes = m,
                    seconds = s,
                    testTitle = title,
                    onStarted = onTimerStartedMinimize,
                )
            },
            onStartAtTime = { h, m, s ->
                timerDialogVisible = false
                viewModel.startAutoFinishAtTime(
                    hourOfDay = h,
                    minute = m,
                    second = s,
                    testTitle = title,
                    onStarted = onTimerStartedMinimize,
                )
            },
            onExtendTimer = { extraSec ->
                viewModel.extendAutoFinish(extraSec)
                Toast.makeText(
                    context,
                    "Таймер продлён на +${(extraSec / 60L).coerceAtLeast(1L)} мин",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onCancelTimer = {
                viewModel.cancelAutoFinish()
                timerDialogVisible = false
            },
            onDismiss = { timerDialogVisible = false },
        )
    }

    if (archiveSheetVisible) {
        ProvideOpaqueCdzSurfaces {
            CdzHistoryArchiveSheet(
                historyStore = viewModel.archiveStore,
                onOpenUrl = { url, recordTitle ->
                    archiveSheetVisible = false
                    if (onOpenArchiveUrl != null) {
                        onOpenArchiveUrl(url, recordTitle)
                    } else {
                        viewModel.openChallengeUrl(url, recordTitle)
                    }
                },
                onOpenResult = { url, _ ->
                    archiveSheetVisible = false
                    onOpenResult(url)
                    onClose()
                },
                onDismiss = { archiveSheetVisible = false },
            )
        }
    }
    }
}

/**
 * Хедер нативного экрана ЦДЗ в стиле хедера приложения:
 * закруглённый низ 24.dp, surfaceContainer, кнопка выхода слева и действия справа
 * (экспорт заданий с фото для ИИ, история, обновить, открыть в браузере).
 */
@Composable
internal fun CdzHeader(
    title: String,
    showHistory: Boolean,
    showArchive: Boolean = false,
    showCopyAi: Boolean,
    exportingAi: Boolean = false,
    applyStatusBarPadding: Boolean = true,
    hasWallpaper: Boolean = false,
    onClose: () -> Unit,
    onCopyForAi: () -> Unit,
    onHistory: () -> Unit,
    onArchive: () -> Unit = {},
    onRefresh: () -> Unit,
    onOpenInBrowser: (() -> Unit)? = null,
    onOpenExternalBrowser: (() -> Unit)? = null,
) {
    val headerShape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    val blurredWallpaper = LocalBlurredWallpaper.current
    val headerContainerColor = MaterialTheme.colorScheme.surfaceContainer.let { base ->
        when {
            hasWallpaper && blurredWallpaper.androidBitmap != null && base.alpha >= 0.99f -> base.copy(alpha = 0.78f)
            hasWallpaper -> base
            else -> base.copy(alpha = 1f)
        }
    }

    Surface(
        shape = headerShape,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (hasWallpaper) {
                    Modifier.cardBackdropBlur(headerShape)
                } else {
                    Modifier
                }
            )
            .background(headerContainerColor, headerShape),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (applyStatusBarPadding) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsTopHeight(WindowInsets.statusBars)
                )
            }
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    Text(
                        text = title.ifBlank { "ЦДЗ" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    ExpressiveIconButton(
                        tooltipText = "Выйти",
                        onClick = onClose,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Выйти")
                    }
                },
                actions = {
                    if (showCopyAi) {
                        ExpressiveIconButton(
                            tooltipText = "Коллажи и JSON-ответы",
                            enabled = !exportingAi,
                            onClick = onCopyForAi,
                        ) {
                            if (exportingAi) {
                                M3CircularWavyLoader(size = 20.dp)
                            } else {
                                AiCopyTasksIcon()
                            }
                        }
                    }
                    Box {
                        ExpressiveIconButton(
                            tooltipText = "Ещё действия",
                            onClick = { overflowMenuExpanded = true },
                        ) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = "Ещё действия",
                            )
                        }
                        MaterialTheme(
                            shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(16.dp)),
                        ) {
                            DropdownMenu(
                                expanded = overflowMenuExpanded,
                                onDismissRequest = { overflowMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null)
                                    },
                                    text = { Text("Обновить") },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        onRefresh()
                                    },
                                )
                                if (showHistory) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(Icons.Rounded.History, contentDescription = null)
                                        },
                                        text = { Text("История попыток") },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            onHistory()
                                        },
                                    )
                                }
                                if (showArchive) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Inventory2, contentDescription = null)
                                        },
                                        text = { Text("Архив и статистика ЦДЗ") },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            onArchive()
                                        },
                                    )
                                }
                                if (onOpenInBrowser != null) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Web, contentDescription = null)
                                        },
                                        text = { Text("Встроенный браузер") },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            onOpenInBrowser()
                                        },
                                    )
                                }
                                if (onOpenExternalBrowser != null) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Public, contentDescription = null)
                                        },
                                        text = { Text("Внешний браузер") },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            onOpenExternalBrowser()
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        }
    }
}

@Composable
private fun ProvideOpaqueCdzSurfaces(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val opaqueScheme = remember(scheme) { scheme.withOpaqueSurfaces() }
    MaterialTheme(colorScheme = opaqueScheme, content = content)
}

private fun ColorScheme.withOpaqueSurfaces(): ColorScheme = copy(
    surfaceContainerLowest = surfaceContainerLowest.copy(alpha = 1f),
    surfaceContainerLow = surfaceContainerLow.copy(alpha = 1f),
    surfaceContainer = surfaceContainer.copy(alpha = 1f),
    surfaceContainerHigh = surfaceContainerHigh.copy(alpha = 1f),
    surfaceContainerHighest = surfaceContainerHighest.copy(alpha = 1f),
    surfaceVariant = surfaceVariant.copy(alpha = 1f),
    primaryContainer = primaryContainer.copy(alpha = 1f),
    secondaryContainer = secondaryContainer.copy(alpha = 1f),
    tertiaryContainer = tertiaryContainer.copy(alpha = 1f),
    errorContainer = errorContainer.copy(alpha = 1f),
)

@Composable
private fun CdzCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
    ) {
        content()
    }
}

@Composable
private fun HistoryRow(
    entry: CdzHistoryEntry,
    onClick: () -> Unit,
) {
    val number = entry.number.takeIf { it > 0 }?.toString() ?: "?"
    val date = entry.startedAt.take(16).replace('T', ' ')
    val got = if (entry.score >= 0) historyScore(entry.score) else "—"
    val max = if (entry.maxScore >= 0) historyScore(entry.maxScore) else "—"
    Surface(
        onClick = onClick,
        shape = ExpressiveCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = number,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$got / $max",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = date,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun historyScore(value: Double): String =
    if (value.isFinite() && value % 1.0 == 0.0) value.toInt().toString() else value.toString()

@Composable
private fun LoadingPanel(
    error: String?,
    requiresEomAuth: Boolean = false,
    onAuthenticateEom: (() -> Unit)? = null,
    onRetry: () -> Unit,
    onOpenInBrowser: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ExpressiveHeroShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (error == null) {
                    M3CircularWavyLoader(size = 56.dp)
                    Text(
                        text = "Готовим задание",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Проверяем попытки на сервере…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Text(
                        text = "Не удалось открыть",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    if (requiresEomAuth && onAuthenticateEom != null) {
                        Button(
                            onClick = onAuthenticateEom,
                            shape = PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text("Войти и открыть ЦДЗ", fontWeight = FontWeight.SemiBold)
                        }
                        FilledTonalButton(
                            onClick = onRetry,
                            shape = PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Text("Повторить", fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Button(
                            onClick = onRetry,
                            shape = PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text("Повторить", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (onOpenInBrowser != null) {
                        FilledTonalButton(
                            onClick = onOpenInBrowser,
                            shape = PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text("Встроенный браузер", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoicePanel(
    viewModel: CdzSolveViewModel,
    onAuthenticateEom: (() -> Unit)? = null,
    onContinue: () -> Unit,
    onStart: () -> Unit,
    onHistory: () -> Unit,
    onArchive: (() -> Unit)? = null,
    onOpenInBrowser: (() -> Unit)? = null,
) {
    val archiveCount = remember(viewModel.phase) { viewModel.archiveStore.listRecords().size }
    CdzChoicePanelContent(
        attemptCount = viewModel.attemptCount,
        allowedTries = viewModel.allowedTries,
        hasLastAttempt = viewModel.lastAttemptId != null,
        busy = viewModel.busy,
        error = viewModel.error,
        attemptError = viewModel.attemptError,
        requiresEomAuth = viewModel.requiresEomAuth,
        archiveCount = archiveCount,
        onAuthenticateEom = onAuthenticateEom,
        onContinue = onContinue,
        onStart = onStart,
        onHistory = onHistory,
        onArchive = onArchive,
        onRetry = viewModel::openChallenge,
        onOpenInBrowser = onOpenInBrowser,
    )
}

@Composable
internal fun CdzChoicePanelContent(
    attemptCount: Int,
    allowedTries: Int = 0,
    hasLastAttempt: Boolean,
    busy: Boolean,
    error: String?,
    attemptError: String? = null,
    requiresEomAuth: Boolean = false,
    archiveCount: Int = 0,
    onAuthenticateEom: (() -> Unit)? = null,
    onContinue: () -> Unit,
    onStart: () -> Unit,
    onHistory: () -> Unit,
    onArchive: (() -> Unit)? = null,
    onRetry: () -> Unit,
    onOpenInBrowser: (() -> Unit)? = null,
) {
    val attemptsExhausted = allowedTries > 0 && attemptCount >= allowedTries && !hasLastAttempt
    val statusLine = when {
        attemptCount > 0 && hasLastAttempt && allowedTries > 0 ->
            "Попыток: $attemptCount из $allowedTries · есть незавершённая"
        attemptCount > 0 && hasLastAttempt -> "Попыток: $attemptCount · есть незавершённая"
        attemptsExhausted -> "Попытки исчерпаны ($attemptCount из $allowedTries)"
        attemptCount > 0 && allowedTries > 0 -> "Предыдущих попыток: $attemptCount из $allowedTries"
        attemptCount > 0 -> "Предыдущих попыток: $attemptCount"
        else -> "Черновик сохраняется на устройстве"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ExpressiveHeroShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Assignment,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Попытка ЦДЗ",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = statusLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = if (hasLastAttempt) onContinue else onStart,
                        enabled = !busy && !attemptsExhausted,
                        shape = PillShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(
                            text = when {
                                attemptsExhausted -> "Попытки исчерпаны"
                                hasLastAttempt -> "Продолжить попытку"
                                attemptCount > 0 -> "Начать новую попытку"
                                else -> "Начать попытку"
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    if (hasLastAttempt) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onStart,
                                enabled = !busy,
                                shape = PillShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Новая", fontWeight = FontWeight.Medium)
                            }
                            OutlinedButton(
                                onClick = onHistory,
                                enabled = !busy,
                                shape = PillShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("История")
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = onHistory,
                            enabled = !busy,
                            shape = PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("История попыток")
                        }
                    }

                    if (onArchive != null) {
                        FilledTonalButton(
                            onClick = onArchive,
                            enabled = !busy,
                            shape = PillShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Inventory2,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (archiveCount > 0) {
                                    "Архив и статистика ЦДЗ ($archiveCount)"
                                } else {
                                    "Архив и статистика ЦДЗ"
                                },
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                if (busy) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        M3CircularWavyLoader(size = 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Проверяем попытки на сервере…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        val displayedError = attemptError ?: error
        displayedError?.let { errorMessage ->
            CdzCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(errorMessage, color = MaterialTheme.colorScheme.error)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (requiresEomAuth && onAuthenticateEom != null) {
                            Button(onClick = onAuthenticateEom, shape = PillShape) {
                                Text("Войти")
                            }
                        }
                        if (attemptError != null && !attemptsExhausted) {
                            TextButton(onClick = if (hasLastAttempt) onContinue else onStart) {
                                Text("Повторить")
                            }
                        } else if (error != null) {
                            TextButton(onClick = onRetry) {
                                Text("Повторить")
                            }
                        }
                        if (onOpenInBrowser != null) {
                            FilledTonalButton(onClick = onOpenInBrowser, shape = PillShape) {
                                Text("Открыть во встроенном браузере")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GamePanel(
    viewModel: CdzSolveViewModel,
    onFinish: () -> Unit,
    onTimerClick: () -> Unit,
    onOpenInBrowser: (() -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    val scrollState = rememberScrollState()
    LaunchedEffect(viewModel.current, viewModel.total) {
        if (viewModel.total <= 0) return@LaunchedEffect
        val target = viewModel.current.coerceIn(0, viewModel.total - 1)
        val layoutInfo = listState.layoutInfo
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return@LaunchedEffect
        val viewportStart = layoutInfo.viewportStartOffset
        val viewportEnd = layoutInfo.viewportEndOffset
        val itemInfo = visible.firstOrNull { it.index == target }
        val isFullyVisible = itemInfo != null &&
            itemInfo.offset >= viewportStart &&
            (itemInfo.offset + itemInfo.size) <= viewportEnd
        if (!isFullyVisible) {
            val firstVisibleIdx = visible.first().index
            val scrollTarget = if (target < firstVisibleIdx || (itemInfo != null && itemInfo.offset < viewportStart)) {
                (target - 1).coerceAtLeast(0)
            } else {
                (target - 2).coerceAtLeast(0)
            }
            listState.animateScrollToItem(scrollTarget)
        }
    }
    LaunchedEffect(viewModel.current) {
        // При смене задания возвращаемся к началу вопроса, иначе свайп
        // оставляет пользователя в середине предыдущего текста.
        scrollState.scrollTo(0)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        CdzGameTopStrip(
            total = viewModel.total,
            current = viewModel.current,
            listState = listState,
            isDone = { index -> viewModel.tasks.getOrNull(index)?.let { viewModel.isDone(it.id) } == true },
            isAnswered = { index -> viewModel.tasks.getOrNull(index)?.let { viewModel.isAnswered(it.id) } == true },
            onSelectTask = viewModel::selectTask,
            autoFinishActive = viewModel.autoFinishActive,
            autoFinishRemainingSec = viewModel.autoFinishRemainingSec,
            aiRecommendedMinutes = viewModel.aiRecommendedMinutes,
            onTimerClick = onTimerClick,
            onFinish = onFinish,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState)
                .swipeCdzTasks(
                    onPrev = {
                        if (viewModel.current > 0) {
                            viewModel.selectTask(viewModel.current - 1)
                        }
                    },
                    onNext = {
                        if (viewModel.current < viewModel.total - 1) {
                            viewModel.selectTask(viewModel.current + 1)
                        }
                    },
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AnimatedContent(
                targetState = viewModel.current,
                transitionSpec = {
                    cdzTaskTransition(if (targetState >= initialState) 1 else -1)
                },
                label = "cdzTask",
                modifier = Modifier.fillMaxWidth(),
            ) { index ->
                val task = viewModel.tasks.getOrNull(index)
                if (task == null) {
                    Text("Ошибка", color = MaterialTheme.colorScheme.error)
                } else {
                    val answer = viewModel.answerOf(task.id)
                    val inline = isInlineChoice(task.type)

                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CdzCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (inline) {
                                    CdzInlineChoiceContent(
                                        task = task,
                                        answer = answer,
                                        onChanged = { next ->
                                            viewModel.updateAnswer(task.id, next)
                                        },
                                    )
                                } else if (isGapTextInput(task.type)) {
                                    CdzGapTextQuestionContent(
                                        task = task,
                                        answer = answer,
                                    )
                                } else {
                                    CdzQuestionContent(
                                        elements = task.question,
                                        onDownloadVideo = viewModel::downloadTaskMedia,
                                    )
                                }
                            }
                        }
                        if (!inline) {
                            CdzCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text = "Ваш ответ",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    CdzAnswerContent(
                                        task = task,
                                        answer = answer,
                                        onChanged = { next ->
                                            viewModel.updateAnswer(task.id, next)
                                        },
                                        onOpenInBrowser = onOpenInBrowser,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskNumberChip(
    number: Int,
    current: Boolean,
    done: Boolean,
    answered: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val width by animateDpAsState(
        targetValue = if (current) 48.dp else 38.dp,
        animationSpec = CdzMotion.spatialFastDp(),
        label = "taskChipWidth",
    )
    val corner by animateDpAsState(
        targetValue = if (current) 19.dp else 12.dp,
        animationSpec = CdzMotion.spatialFastDp(),
        label = "taskChipCorner",
    )
    val container by animateColorAsState(
        targetValue = when {
            current -> MaterialTheme.colorScheme.primary
            done -> MaterialTheme.colorScheme.primaryContainer
            answered -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = CdzMotion.effectsFastColor(),
        label = "taskChipContainer",
    )
    val content by animateColorAsState(
        targetValue = when {
            current -> MaterialTheme.colorScheme.onPrimary
            done -> MaterialTheme.colorScheme.onPrimaryContainer
            answered -> MaterialTheme.colorScheme.onTertiaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CdzMotion.effectsFastColor(),
        label = "taskChipContent",
    )
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        shape = RoundedCornerShape(corner),
        color = container,
        contentColor = content,
        modifier = Modifier
            .width(width)
            .height(38.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
internal fun CdzGameTopStrip(
    total: Int,
    current: Int,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    isDone: (Int) -> Boolean,
    isAnswered: (Int) -> Boolean,
    onSelectTask: (Int) -> Unit,
    autoFinishActive: Boolean = false,
    autoFinishRemainingSec: Long = 0L,
    aiRecommendedMinutes: Int = 0,
    onTimerClick: () -> Unit = {},
    onFinish: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val fadeStart = listState.canScrollBackward
        val fadeEnd = listState.canScrollForward
        LazyRow(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    if (fadeStart || fadeEnd) {
                        val fadeWidth = 20.dp.toPx().coerceAtMost(size.width * 0.25f)
                        if (fadeStart) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, Color.Black),
                                    startX = 0f,
                                    endX = fadeWidth,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        if (fadeEnd) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color.Black, Color.Transparent),
                                    startX = (size.width - fadeWidth).coerceAtLeast(0f),
                                    endX = size.width,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(end = 4.dp),
        ) {
            items(total) { index ->
                TaskNumberChip(
                    number = index + 1,
                    current = index == current,
                    done = isDone(index),
                    answered = isAnswered(index),
                    onClick = { onSelectTask(index) },
                )
            }
        }
        val hasAiTimerHint = !autoFinishActive && aiRecommendedMinutes > 0
        FilledTonalButton(
            onClick = onTimerClick,
            shape = PillShape,
            contentPadding = PaddingValues(
                horizontal = if (autoFinishActive || hasAiTimerHint) 12.dp else 10.dp,
                vertical = 0.dp,
            ),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = when {
                    autoFinishActive -> MaterialTheme.colorScheme.primaryContainer
                    hasAiTimerHint -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = when {
                    autoFinishActive -> MaterialTheme.colorScheme.onPrimaryContainer
                    hasAiTimerHint -> MaterialTheme.colorScheme.onSecondaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            ),
            modifier = Modifier.height(38.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = "Таймер завершения",
                modifier = Modifier.size(16.dp),
            )
            if (autoFinishActive) {
                Spacer(Modifier.width(5.dp))
                Text(
                    text = formatCdzTimer(autoFinishRemainingSec),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
            } else if (hasAiTimerHint) {
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "~${aiRecommendedMinutes}м",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        FilledTonalButton(
            onClick = onFinish,
            shape = PillShape,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
            modifier = Modifier.height(38.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.DoneAll,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Сдать",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun formatCdzTimer(totalSec: Long): String {
    val safe = totalSec.coerceAtLeast(0L)
    val h = safe / 3600L
    val m = (safe % 3600L) / 60L
    val s = safe % 60L
    return if (h > 0L) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CdzAutoFinishTimerDialog(
    isActive: Boolean,
    remainingSec: Long,
    taskCount: Int = 1,
    aiRecommendedSeconds: Int = 0,
    aiRecommendedMinutes: Int = 0,
    aiTimingIsExplicit: Boolean = false,
    studentClassName: String? = null,
    onStartPerTask: (Int) -> Unit = {},
    onStartInterval: (Int, Int, Int) -> Unit,
    onStartAtTime: (Int, Int, Int) -> Unit,
    onExtendTimer: ((Long) -> Unit)? = null,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit,
) {
    val hasAiRecommendation = aiRecommendedSeconds > 0
    var mode by remember(hasAiRecommendation) {
        mutableStateOf(if (hasAiRecommendation) "INTERVAL" else "PER_TASK")
    }
    val defaultTargetCal = remember {
        java.util.Calendar.getInstance().apply {
            add(java.util.Calendar.MINUTE, 5)
        }
    }
    var perTaskMin by remember { mutableIntStateOf(1) }
    var perTaskInput by remember { mutableStateOf("1") }
    var hoursText by remember(mode, aiRecommendedSeconds) {
        mutableStateOf(
            if (mode == "INTERVAL") {
                if (hasAiRecommendation) (aiRecommendedSeconds / 3600).toString() else "0"
            } else {
                defaultTargetCal.get(java.util.Calendar.HOUR_OF_DAY).toString()
            }
        )
    }
    var minutesText by remember(mode, aiRecommendedSeconds) {
        mutableStateOf(
            if (mode == "INTERVAL") {
                if (hasAiRecommendation) ((aiRecommendedSeconds % 3600) / 60).toString() else "5"
            } else {
                defaultTargetCal.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
            }
        )
    }
    var secondsText by remember(mode, aiRecommendedSeconds) {
        mutableStateOf(
            if (mode == "INTERVAL" && hasAiRecommendation) {
                (aiRecommendedSeconds % 60).toString().padStart(2, '0')
            } else {
                "00"
            }
        )
    }
    val safeTaskCount = taskCount.coerceAtLeast(1)
    val computedTotalSec = perTaskMin.coerceAtLeast(1).toLong() * 60L * safeTaskCount.toLong()

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ExpressiveHeroShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Автозавершение ЦДЗ (REST-фон)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (hasAiRecommendation) {
                    val badgeText = CdzHumanTimingHelper.formatHumanTimeBadge(
                        minutes = aiRecommendedMinutes.coerceAtLeast((aiRecommendedSeconds / 60).coerceAtLeast(1)),
                        className = studentClassName,
                        isAiExplicit = aiTimingIsExplicit,
                    )
                    FilterChip(
                        selected = mode == "INTERVAL",
                        onClick = {
                            mode = "INTERVAL"
                            hoursText = (aiRecommendedSeconds / 3600).toString()
                            minutesText = ((aiRecommendedSeconds % 3600) / 60).toString()
                            secondsText = (aiRecommendedSeconds % 60).toString().padStart(2, '0')
                        },
                        shape = PillShape,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = "$badgeText (${formatCdzTimer(aiRecommendedSeconds.toLong())})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                    )
                }
                if (isActive) {
                    Text(
                        text = "Сейчас активен таймер: осталось ${formatCdzTimer(remainingSec)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onExtendTimer != null) {
                            FilledTonalButton(
                                onClick = { onExtendTimer(300L) },
                                modifier = Modifier.weight(1f),
                                shape = PillShape,
                            ) {
                                Text("+5 мин")
                            }
                        }
                        OutlinedButton(
                            onClick = onCancelTimer,
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text("Отменить")
                        }
                    }
                }
                M3ConnectedButtonGroup(
                    items = listOf("PER_TASK", "INTERVAL", "EXACT_TIME"),
                    selectedItem = mode,
                    onItemSelected = { mode = it },
                    label = {
                        when (it) {
                            "PER_TASK" -> "На задание"
                            "INTERVAL" -> "Общее"
                            else -> "К времени"
                        }
                    },
                    scrollable = true,
                )
                if (mode == "PER_TASK") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(1, 2, 3, 5, 10).forEach { mins ->
                            FilterChip(
                                selected = perTaskMin == mins && perTaskInput == mins.toString(),
                                onClick = {
                                    perTaskMin = mins
                                    perTaskInput = mins.toString()
                                },
                                label = { Text("$mins мин") },
                                shape = PillShape,
                            )
                        }
                    }
                    OutlinedTextField(
                        value = perTaskInput,
                        onValueChange = { txt ->
                            val digits = txt.filter(Char::isDigit).take(2)
                            perTaskInput = digits
                            digits.toIntOrNull()?.let { perTaskMin = it.coerceIn(1, 60) }
                        },
                        label = { Text("Минут на 1 задание") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "Итого для $safeTaskCount зад.: ${formatCdzTimer(computedTotalSec)} (${perTaskMin} мин × $safeTaskCount). Работает в фоне без WebView и пришлёт точный балл.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = hoursText,
                            onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) hoursText = it },
                            label = { Text("Часы") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = minutesText,
                            onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) minutesText = it },
                            label = { Text("Мин") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = secondsText,
                            onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) secondsText = it },
                            label = { Text("Сек") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = if (mode == "INTERVAL") {
                            "Попытка завершится автоматически в фоне по истечении указанного интервала."
                        } else {
                            "Попытка завершится автоматически в фоне в указанное время суток (ЧЧ:ММ:СС)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (mode) {
                        "PER_TASK" -> onStartPerTask((perTaskInput.toIntOrNull()?.coerceIn(1, 60) ?: perTaskMin) * 60)
                        "INTERVAL" -> onStartInterval(
                            hoursText.toIntOrNull() ?: 0,
                            minutesText.toIntOrNull() ?: 0,
                            secondsText.toIntOrNull() ?: 0,
                        )
                        else -> onStartAtTime(
                            hoursText.toIntOrNull() ?: 0,
                            minutesText.toIntOrNull() ?: 0,
                            secondsText.toIntOrNull() ?: 0,
                        )
                    }
                },
                shape = PillShape,
            ) {
                Text("Запустить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        },
    )
}

@Composable
internal fun CdzConfirmFinishDialog(
    done: Int,
    total: Int,
    hasUnsaved: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val incomplete = done < total || hasUnsaved
    val body = buildString {
        if (incomplete) {
            append("Сохранено только $done заданий из $total.")
            append("\nНесохранённые задания не будут отправлены.")
        } else {
            append("Сохранено $done заданий из $total.")
        }
        append("\nПосле завершения изменить ответы нельзя.")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ExpressiveHeroShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.TaskAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Завершить попытку?") },
        text = { Text(body) },
        confirmButton = {
            if (incomplete) {
                Button(
                    onClick = onDismiss,
                    shape = PillShape,
                ) {
                    Text("Продолжить")
                }
            } else {
                Button(
                    onClick = onConfirm,
                    shape = PillShape,
                ) {
                    Text("Завершить")
                }
            }
        },
        dismissButton = {
            if (incomplete) {
                TextButton(
                    onClick = onConfirm,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("Завершить")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}

@Composable
internal fun CdzConfirmLeaveDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ExpressiveHeroShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text("Выйти из задания?") },
        text = {
            Text("Несохранённые ответы останутся только в черновике на устройстве.")
        },
        confirmButton = {
            FilledTonalButton(
                onClick = onConfirm,
                shape = PillShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) { Text("Выйти") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
internal fun GameActions(
    busy: Boolean,
    canPrev: Boolean,
    canNext: Boolean,
    isCurrentSaved: Boolean = false,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSave: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = PillShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavArrow(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    description = "Предыдущее задание",
                    enabled = canPrev,
                    onClick = onPrev,
                )
                Button(
                    onClick = onSave,
                    enabled = !busy,
                    shape = PillShape,
                    colors = if (isCurrentSaved) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    if (isCurrentSaved) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = if (isCurrentSaved) "Сохранено" else "Сохранить ответ",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                NavArrow(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    description = "Следующее задание",
                    enabled = canNext,
                    onClick = onNext,
                )
            }
        }
    }
}

@Composable
private fun NavArrow(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val container by animateColorAsState(
        targetValue = if (enabled) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = CdzMotion.effectsFastColor(),
        label = "navArrowBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (enabled) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
        },
        animationSpec = CdzMotion.effectsFastColor(),
        label = "navArrowFg",
    )
    val navInteraction = remember { MutableInteractionSource() }
    val (navShape, navPress) = rememberM3PressMorphShape(
        interactionSource = navInteraction,
        baseShape = CircleShape,
        enabled = enabled
    )
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        interactionSource = navInteraction,
        enabled = enabled,
        shape = navShape,
        color = container,
        contentColor = contentColor,
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer {
                val p = navPress.value.coerceIn(0f, 1.15f)
                val s = 1f - 0.04f * p
                scaleX = s
                scaleY = s
            }
            .semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CdzEomAuthDialog(
    entryUrl: String,
    seedCookies: () -> Unit,
    onCompleted: (Map<String, String>) -> Unit,
    onOpenInBrowser: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var progress by remember { mutableIntStateOf(0) }
    var completed by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentPageUrl by remember { mutableStateOf(entryUrl) }
    var lastRefreshUrl by remember { mutableStateOf<String?>(null) }

    fun checkEomSessionReady(urlOverride: String? = null): Boolean {
        if (completed) return true
        val manager = CookieManager.getInstance()
        val activeUrl = urlOverride?.takeIf { it.isNotBlank() } ?: currentPageUrl
        val cookieUrls = linkedSetOf(
            CdzSolveClient.BASE,
            "${CdzSolveClient.BASE}/acl/api/session/v2/refresh",
            "${CdzSolveClient.BASE}/exam/",
            activeUrl,
        ).filter { it.startsWith("http", ignoreCase = true) }
        val headers = cookieUrls.map { manager.getCookie(it) }
        if (!CdzCookieJar.hasSessionCookiesInAny(headers)) return false
        val parsed = CdzCookieJar.parseCookieHeaders(headers)
        completed = true
        manager.flush()
        onCompleted(parsed)
        return true
    }

    fun probeWebViewSession(view: WebView?, urlOverride: String? = null) {
        val wv = view ?: return
        val url = urlOverride?.takeIf { it.isNotBlank() } ?: wv.url ?: currentPageUrl
        if (completed || checkEomSessionReady(url)) return
        if (!url.startsWith(CdzSolveClient.BASE, ignoreCase = true) ||
            url.contains("/authenticate", ignoreCase = true)
        ) {
            return
        }
        val shouldRefresh = lastRefreshUrl != url
        if (shouldRefresh) {
            lastRefreshUrl = url
        }
        val script = if (shouldRefresh) {
            """
            (function() {
                try {
                    window.__eomRefreshState = 'pending';
                    fetch('/acl/api/session/v2/refresh', {
                        method: 'POST',
                        credentials: 'include',
                        headers: {
                            'Content-Type': 'application/json',
                            'Accept': 'application/json;charset=UTF-8',
                            'X-Mes-Subsystem': 'testw'
                        },
                        body: 'null'
                    }).then(function(resp) {
                        window.__eomRefreshState = resp && resp.ok ? 'done' : 'failed';
                    }).catch(function() {
                        window.__eomRefreshState = 'failed';
                    });
                    return window.sessionStorage.getItem('__auth_token') ? 'token' : 'pending';
                } catch (e) { return 'failed'; }
            })();
            """.trimIndent()
        } else {
            """
            (function() {
                try {
                    if (window.__eomRefreshState === 'done') return 'done';
                    return window.sessionStorage.getItem('__auth_token') ? 'token' : (window.__eomRefreshState || 'idle');
                } catch (e) { return 'failed'; }
            })();
            """.trimIndent()
        }
        runCatching {
            wv.evaluateJavascript(script) { result ->
                if (!completed) {
                    val state = result?.trim('"').orEmpty()
                    if (state == "done" || state == "token") {
                        CookieManager.getInstance().flush()
                    }
                    checkEomSessionReady(url)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        while (!completed) {
            delay(500L)
            if (!checkEomSessionReady()) {
                probeWebViewSession(webViewRef)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 1f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .imePadding()
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
                    ),
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Закрыть",
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = "Вход в Библиотеку МЭШ",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Подтвердите вход, после чего ЦДЗ откроется автоматически",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        if (onOpenInBrowser != null) {
                            IconButton(onClick = onOpenInBrowser) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInBrowser,
                                    contentDescription = "Встроенный браузер",
                                )
                            }
                        }
                    },
                )
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = {
                        seedCookies()
                        WebView(context).apply {
                            webViewRef = this
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val uri = request?.url ?: return false
                                    val scheme = uri.scheme?.lowercase().orEmpty()
                                    if (scheme == "http" || scheme == "https") {
                                        return false
                                    }
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                    }
                                    return true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val activeUrl = url?.takeIf { it.isNotBlank() } ?: currentPageUrl
                                    if (!url.isNullOrBlank()) currentPageUrl = url
                                    if (!checkEomSessionReady(activeUrl)) {
                                        probeWebViewSession(view, activeUrl)
                                    }
                                }
                            }
                            loadUrl(entryUrl)
                        }
                    },
                )
            }
        }
    }
}