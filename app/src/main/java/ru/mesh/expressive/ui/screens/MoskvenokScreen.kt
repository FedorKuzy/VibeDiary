package ru.mesh.expressive.ui.screens

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.repository.MoskvenokRepository
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.LessonQrPreFetchKind
import ru.mesh.expressive.util.MoskvenokQrScheduleConfig
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import ru.mesh.expressive.util.MoskvenokQrSchoolGate
import ru.mesh.expressive.worker.MoskvenokQrSqueezeWorker
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@Composable
fun MoskvenokScreen(viewModel: MeshMainViewModel) {
    val context = LocalContext.current
    val state by viewModel.moskvenokState.collectAsState()
    val canUseCard by viewModel.cookieSessionLogin.collectAsState()
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val scheduleToday by viewModel.scheduleToday.collectAsState()
    val scheduleTomorrow by viewModel.scheduleTomorrow.collectAsState()
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val cachedBgSnapshot by MoskvenokRepository.cachedSnapshotFlow.collectAsState()
    val isOnline by rememberDeviceOnlineState(context)
    val snapshot = remember(state.snapshot, cachedBgSnapshot) {
        MoskvenokRepository.pickFresherSnapshot(state.snapshot, cachedBgSnapshot)
    }
    val error = state.error
    val payload = snapshot.barcodePayload
    val qr = remember(payload) { payload?.let { encodeQrBitmap(it) } }
    var remainingMs by remember { mutableLongStateOf(0L) }
    var showTurnstileDialog by remember { mutableStateOf(false) }
    var scheduleConfig by remember(context) {
        mutableStateOf(MoskvenokQrScheduleStore.load(context))
    }

    LaunchedEffect(context) {
        VibeAdvancedSettingsStore.load(context)
        MoskvenokRepository.hydrateFlowFromDisk(context)
    }

    LaunchedEffect(canUseCard) {
        if (canUseCard) {
            val latestConfig = MoskvenokQrScheduleStore.load(context)
            scheduleConfig = latestConfig
            viewModel.loadMoskvenok(forceRefresh = latestConfig.autoRefreshOnAppOpen)
        }
    }

    LaunchedEffect(canUseCard, advSettings, scheduleToday, scheduleTomorrow, weekSchedule) {
        if (canUseCard) {
            val nowMs = System.currentTimeMillis()
            val todayIso = MoskvenokQrScheduleStore.formatEpochIsoDate(nowMs)
            val tomorrowIso = MoskvenokQrScheduleStore.formatEpochIsoDate(
                Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    add(Calendar.DAY_OF_YEAR, 1)
                }.timeInMillis
            )
            val resolvedToday = MoskvenokQrScheduleStore.resolveLessonsForDay(weekSchedule, scheduleToday, todayIso)
            val resolvedTomorrow = MoskvenokQrScheduleStore.resolveLessonsForDay(weekSchedule, scheduleTomorrow, tomorrowIso)
            MoskvenokQrScheduleStore.scheduleLessonPreFetchAlarms(
                context = context,
                todayLessons = resolvedToday.takeIf { it.isNotEmpty() },
                tomorrowLessons = resolvedTomorrow.takeIf { it.isNotEmpty() },
                allowImmediateCatchUp = false,
            )
        }
    }

    LaunchedEffect(payload, snapshot.validTimeMs, snapshot.fetchedAtMs) {
        val total = snapshot.validTimeMs
        if (payload.isNullOrBlank() || total <= 0L) {
            remainingMs = 0L
            return@LaunchedEffect
        }
        val expiresAt = snapshot.fetchedAtMs + total
        while (true) {
            val left = (expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMs = left
            if (left <= 0L) break
            delay(250L)
        }
    }

    val expired = snapshot.validTimeMs > 0L && remainingMs <= 0L
    val offlineGraceActive = advSettings.moskvenokOfflineGraceMode &&
        qr != null &&
        (snapshot.isOfflineFallback || (expired && !isOnline))

    MoskvenokNetworkReconnectEffect(
        shouldWatch = canUseCard && !showTurnstileDialog && (snapshot.isOfflineFallback || expired || error != null),
        isBusy = state.isLoading || state.isRefreshingQr,
        onNetworkRestored = { viewModel.refreshMoskvenokQr() }
    )

    if (showTurnstileDialog) {
        MoskvenokTurnstileDialog(
            docName = snapshot.docName,
            qr = qr,
            payload = payload,
            expired = expired,
            isOfflineFallback = snapshot.isOfflineFallback,
            offlineGraceActive = offlineGraceActive,
            autoWatchNetwork = canUseCard,
            validTimeMs = snapshot.validTimeMs,
            remainingMs = remainingMs,
            isLoading = state.isLoading,
            isRefreshing = state.isRefreshingQr,
            error = error,
            onRefresh = { viewModel.refreshMoskvenokQr() },
            onDismiss = { showTurnstileDialog = false }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 104.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    ) {
        item {
            MoskvenokHeaderCard()
        }

        when {
            !canUseCard -> item {
                MoskvenokCookieOnlyCard(
                    onOpenAuth = { viewModel.openQrAuth() }
                )
            }

            state.isLoading && !snapshot.enabled && !snapshot.processing -> item {
                MoskvenokLoadingCard()
            }

            snapshot.processing -> item {
                LaunchedEffect(snapshot.processing) {
                    delay(5_000L)
                    if (!state.isLoading) {
                        viewModel.loadMoskvenok(forceRefresh = false)
                    }
                }
                MoskvenokProcessingCard(
                    isRefreshing = state.isLoading,
                    onRefresh = { viewModel.loadMoskvenok(forceRefresh = true) },
                    onOpenAuth = { viewModel.openQrAuth() }
                )
            }

            !snapshot.enabled -> item {
                MoskvenokEnableCard(
                    isEnabling = state.isEnabling,
                    error = error,
                    onEnable = { viewModel.enableMoskvenok() },
                    onRetry = { viewModel.loadMoskvenok(forceRefresh = true) }
                )
            }

            else -> {
                item {
                    MoskvenokQrCard(
                        docName = snapshot.docName,
                        qr = qr,
                        payload = payload,
                        expired = expired,
                        offlineGraceActive = offlineGraceActive,
                        validTimeMs = snapshot.validTimeMs,
                        remainingMs = remainingMs,
                        isRefreshing = state.isRefreshingQr,
                        onRefresh = { viewModel.refreshMoskvenokQr() },
                        onOpenTurnstileMode = { showTurnstileDialog = true }
                    )
                }
                item {
                    val nowMs = System.currentTimeMillis()
                    val todayIso = MoskvenokQrScheduleStore.formatEpochIsoDate(nowMs)
                    val tomorrowIso = MoskvenokQrScheduleStore.formatEpochIsoDate(
                        Calendar.getInstance().apply {
                            timeInMillis = nowMs
                            add(Calendar.DAY_OF_YEAR, 1)
                        }.timeInMillis
                    )
                    val resolvedToday = MoskvenokQrScheduleStore.resolveLessonsForDay(weekSchedule, scheduleToday, todayIso)
                    val resolvedTomorrow = MoskvenokQrScheduleStore.resolveLessonsForDay(weekSchedule, scheduleTomorrow, tomorrowIso)
                    MoskvenokLessonPreFetchCard(
                        settings = advSettings,
                        todayLessons = resolvedToday,
                        tomorrowLessons = resolvedTomorrow,
                        weekSchedule = weekSchedule,
                        todayIso = todayIso,
                        tomorrowIso = tomorrowIso,
                        cachedFetchedAtMs = snapshot.fetchedAtMs.takeIf { !payload.isNullOrBlank() } ?: 0L,
                        cachedValidTimeMs = snapshot.validTimeMs.takeIf { !payload.isNullOrBlank() } ?: 0L,
                        onUpdateSettings = { transform ->
                            VibeAdvancedSettingsStore.update(context, transform)
                            MoskvenokQrScheduleStore.scheduleLessonPreFetchAlarms(
                                context = context,
                                todayLessons = resolvedToday.takeIf { it.isNotEmpty() },
                                tomorrowLessons = resolvedTomorrow.takeIf { it.isNotEmpty() },
                                allowImmediateCatchUp = true,
                            )
                        }
                    )
                }
                item {
                    MoskvenokAutoScheduleCard(
                        config = scheduleConfig,
                        preFetchMinutesBefore = advSettings.moskvenokPreFetchMinutesBefore,
                        onUpdateConfig = { updated ->
                            scheduleConfig = updated
                            MoskvenokQrScheduleStore.save(context, updated)
                        }
                    )
                }
                if (snapshot.fields.isNotEmpty()) {
                    item {
                        MoskvenokFieldsCard(fields = snapshot.fields)
                    }
                }
                if (error != null && !offlineGraceActive) {
                    item {
                        MoskvenokErrorCard(
                            message = error,
                            onRetry = { viewModel.loadMoskvenok(forceRefresh = true) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MoskvenokAutoQrOverlay(
    viewModel: MeshMainViewModel,
    visible: Boolean,
    onDismiss: () -> Unit
) {
    if (!visible) return

    val context = LocalContext.current
    val state by viewModel.moskvenokState.collectAsState()
    val canUseCard by viewModel.cookieSessionLogin.collectAsState()
    val advSettings by VibeAdvancedSettingsStore.state.collectAsState()
    val scheduleToday by viewModel.scheduleToday.collectAsState()
    val scheduleTomorrow by viewModel.scheduleTomorrow.collectAsState()
    val weekSchedule by viewModel.weekSchedule.collectAsState()
    val cachedBgSnapshot by MoskvenokRepository.cachedSnapshotFlow.collectAsState()
    val isOnline by rememberDeviceOnlineState(context)
    val snapshot = remember(state.snapshot, cachedBgSnapshot) {
        MoskvenokRepository.pickFresherSnapshot(state.snapshot, cachedBgSnapshot)
    }
    val payload = snapshot.barcodePayload
    val qr = remember(payload) { payload?.let { encodeQrBitmap(it) } }
    var remainingMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(context) {
        VibeAdvancedSettingsStore.load(context)
        MoskvenokRepository.hydrateFlowFromDisk(context)
    }

    LaunchedEffect(visible, canUseCard) {
        if (visible && canUseCard) {
            val config = MoskvenokQrScheduleStore.load(context)
            val needsRefresh = config.autoRefreshOnAppOpen || payload.isNullOrBlank()
            viewModel.loadMoskvenok(forceRefresh = needsRefresh)
        }
    }

    LaunchedEffect(payload, snapshot.validTimeMs, snapshot.fetchedAtMs) {
        val total = snapshot.validTimeMs
        if (payload.isNullOrBlank() || total <= 0L) {
            remainingMs = 0L
            return@LaunchedEffect
        }
        val expiresAt = snapshot.fetchedAtMs + total
        while (true) {
            val left = (expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMs = left
            if (left <= 0L) break
            delay(250L)
        }
    }

    val expired = snapshot.validTimeMs > 0L && remainingMs <= 0L
    val offlineGraceActive = advSettings.moskvenokOfflineGraceMode &&
        qr != null &&
        (snapshot.isOfflineFallback || (expired && !isOnline))
    val overlayError = when {
        !canUseCard -> "QR-карта «Москвёнок» доступна только при входе по QR-ссылке."
        offlineGraceActive -> null
        else -> state.error
    }

    MoskvenokTurnstileDialog(
        docName = snapshot.docName,
        qr = qr,
        payload = payload,
        expired = expired,
        isOfflineFallback = snapshot.isOfflineFallback,
        offlineGraceActive = offlineGraceActive,
        autoWatchNetwork = canUseCard,
        validTimeMs = snapshot.validTimeMs,
        remainingMs = remainingMs,
        isLoading = state.isLoading && qr == null,
        isRefreshing = state.isRefreshingQr,
        error = overlayError,
        onRefresh = {
            if (canUseCard) {
                viewModel.loadMoskvenok(forceRefresh = true)
            } else {
                onDismiss()
                viewModel.openQrAuth()
            }
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun MoskvenokHeaderCard() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(28.dp)),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Badge,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(36.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Карта «Москвёнок»",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "Школьный документ и QR-код для прохода",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
private fun MoskvenokCookieOnlyCard(onOpenAuth: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(28.dp)),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Badge,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                )
                Text(
                    text = "QR-карта недоступна",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = "QR-код и карта «Москвёнок» работают только при входе по QR-ссылке. " +
                    "Веб-вход не создаёт сессию id.mos.ru, поэтому QR здесь " +
                    "не показываем.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(
                onClick = onOpenAuth,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Войти по QR-ссылке")
            }
        }
    }
}

@Composable
private fun MoskvenokLoadingCard() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(modifier = Modifier.size(34.dp))
            Spacer(modifier = Modifier.height(14.dp))
            Text("Загружаем карту «Москвёнок»…", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun MoskvenokProcessingCard(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenAuth: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator(modifier = Modifier.size(32.dp))
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Сервер готовит документы. Если загрузка затянулась, обновите вход по QR.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))
            FilledTonalButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
                shape = RoundedCornerShape(20.dp)
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Проверить снова")
            }
            Spacer(modifier = Modifier.height(6.dp))
            TextButton(onClick = onOpenAuth) {
                Text("Переподключить QR-сессию")
            }
        }
    }
}

@Composable
private fun MoskvenokEnableCard(
    isEnabling: Boolean,
    error: String?,
    onEnable: () -> Unit,
    onRetry: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(modifier = Modifier.padding(22.dp)) {
            Text(
                text = "Карта ещё не подключена",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Подключим сервис «Москвёнок» в вашем профиле id.mos.ru. " +
                    "Остальные подключённые сервисы сохранятся — мы не заменяем список.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (error != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onEnable,
                enabled = !isEnabling,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                if (isEnabling) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Rounded.Badge, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isEnabling) "Подключаем…" else "Подключить карту")
            }
            Spacer(modifier = Modifier.height(8.dp))
            FilledTonalButton(
                onClick = onRetry,
                enabled = !isEnabling,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text("Обновить состояние")
            }
        }
    }
}

@Composable
private fun MoskvenokQrCard(
    docName: String,
    qr: android.graphics.Bitmap?,
    payload: String?,
    expired: Boolean,
    offlineGraceActive: Boolean,
    validTimeMs: Long,
    remainingMs: Long,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenTurnstileMode: () -> Unit
) {
    val shouldDimQr = expired && !offlineGraceActive
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = docName.ifBlank { "Москвёнок" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            if (offlineGraceActive) {
                Spacer(modifier = Modifier.height(10.dp))
                MoskvenokOfflineGracePill()
            }
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                contentAlignment = Alignment.Center
            ) {
                if (qr != null) {
                    Image(
                        bitmap = qr.asImageBitmap(),
                        contentDescription = "QR-код «Москвёнок»",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                            .alpha(if (shouldDimQr) 0.35f else 1f)
                    )
                } else {
                    Text(
                        text = if (payload.isNullOrBlank()) {
                            "QR-код ещё не готов. Нажмите «Обновить QR»."
                        } else {
                            "Не удалось построить QR-код."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (validTimeMs > 0L) {
                Spacer(modifier = Modifier.height(14.dp))
                val progress = if (validTimeMs <= 0L) 0f else {
                    (remainingMs.toFloat() / validTimeMs.toFloat()).coerceIn(0f, 1f)
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (!offlineGraceActive) {
                    Text(
                        text = if (expired) "QR-код истёк" else "Действует ещё ${formatClock(remainingMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (expired) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (!expired) {
                    Text(
                        text = "Кэш действителен ещё ${formatClock(remainingMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onOpenTurnstileMode,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.BrightnessHigh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Режим турникета (макс. яркость 100%)",
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            FilledTonalButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Обновить QR")
            }
        }
    }
}

@Composable
private fun MoskvenokAutoScheduleCard(
    config: MoskvenokQrScheduleConfig,
    preFetchMinutesBefore: Int,
    onUpdateConfig: (MoskvenokQrScheduleConfig) -> Unit
) {
    val context = LocalContext.current

    fun openTimePicker(initialMinutes: Int, onPicked: (Int) -> Unit) {
        val hour = (initialMinutes / 60).coerceIn(0, 23)
        val minute = (initialMinutes % 60).coerceIn(0, 59)
        runCatching {
            TimePickerDialog(
                context,
                { _, selectedHour, selectedMinute ->
                    onPicked(selectedHour * 60 + selectedMinute)
                },
                hour,
                minute,
                true
            ).show()
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Быстрый вход и авто-открытие QR",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Свежий QR-код сразу при запуске VibeДневника",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Toggle 1: Auto-refresh on app/screen open
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
                        Text(
                            text = "Обновлять QR при каждом входе в МЭШ",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Запрашивать новый динамический код автоматически",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = config.autoRefreshOnAppOpen,
                        onCheckedChange = { checked ->
                            onUpdateConfig(config.copy(autoRefreshOnAppOpen = checked))
                        }
                    )
                }
            }

            // Toggle 2: Auto-open QR on schedule
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Авто-открывать QR по расписанию при входе в приложение",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Сразу включает режим турникета с яркостью 100%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = config.autoOpenEnabled,
                            onCheckedChange = { checked ->
                                onUpdateConfig(config.copy(autoOpenEnabled = checked))
                            }
                        )
                    }

                    AnimatedVisibility(visible = config.autoOpenEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )

                            // Entry window
                            ScheduleTimeIntervalRow(
                                title = "Вход в школу",
                                startMinutes = config.entryStartMinutes,
                                endMinutes = config.entryEndMinutes,
                                onPickStart = {
                                    openTimePicker(config.entryStartMinutes) { picked ->
                                        onUpdateConfig(config.copy(entryStartMinutes = picked))
                                    }
                                },
                                onPickEnd = {
                                    openTimePicker(config.entryEndMinutes) { picked ->
                                        onUpdateConfig(config.copy(entryEndMinutes = picked))
                                    }
                                }
                            )

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )

                            // Optional exit window toggle + picker
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Выход из школы",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Второй интервал для авто-открытия QR",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Switch(
                                    checked = config.exitWindowEnabled,
                                    onCheckedChange = { checked ->
                                        onUpdateConfig(config.copy(exitWindowEnabled = checked))
                                    }
                                )
                            }

                            AnimatedVisibility(visible = config.exitWindowEnabled) {
                                ScheduleTimeIntervalRow(
                                    title = "Интервал выхода",
                                    startMinutes = config.exitStartMinutes,
                                    endMinutes = config.exitEndMinutes,
                                    onPickStart = {
                                        openTimePicker(config.exitStartMinutes) { picked ->
                                            onUpdateConfig(config.copy(exitStartMinutes = picked))
                                        }
                                    },
                                    onPickEnd = {
                                        openTimePicker(config.exitEndMinutes) { picked ->
                                            onUpdateConfig(config.copy(exitEndMinutes = picked))
                                        }
                                    }
                                )
                            }

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )

                            // Weekdays only toggle
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Только в будни (Пн–Пт)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Не открывать QR автоматически в субботу и воскресенье",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Switch(
                                    checked = config.weekdaysOnly,
                                    onCheckedChange = { checked ->
                                        onUpdateConfig(config.copy(weekdaysOnly = checked))
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(16.dp)
                            .padding(top = 2.dp)
                    )
                    Text(
                        text = if (config.autoOpenEnabled) {
                            "QR-код тихо предзагружается в кэш за $preFetchMinutesBefore мин до начала интервала, пока есть стабильная сеть. " +
                                "Также можно удерживать иконку VibeДневника на рабочем столе для мгновенного открытия QR."
                        } else {
                            "Совет: удерживайте иконку VibeДневника на рабочем столе, чтобы " +
                                "мгновенно открыть «QR «Москвёнок»» или вынести ярлык на экран."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MoskvenokLessonPreFetchCard(
    settings: VibeAdvancedSettings,
    todayLessons: List<LessonScheduleItem>,
    tomorrowLessons: List<LessonScheduleItem>,
    weekSchedule: Map<String, List<LessonScheduleItem>>,
    todayIso: String,
    tomorrowIso: String,
    cachedFetchedAtMs: Long,
    cachedValidTimeMs: Long,
    onUpdateSettings: ((VibeAdvancedSettings) -> VibeAdvancedSettings) -> Unit,
) {
    val leadMinuteOptions = remember { listOf(0, 5, 10, 15, 20, 30) }
    val cardContext = LocalContext.current
    var liveNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            liveNowMs = System.currentTimeMillis()
        }
    }
    val (vacations, corePeriods, cachedWeekMap) = remember(cardContext, weekSchedule) {
        val sm = runCatching { SessionManager(cardContext.applicationContext) }.getOrNull()
        Triple(
            runCatching { sm?.cachedPeriodsSchedules.orEmpty() }.getOrDefault(emptyList()),
            runCatching { sm?.cachedCorePeriods.orEmpty() }.getOrDefault(emptyList()),
            weekSchedule.ifEmpty { runCatching { sm?.cachedWeekSchedule.orEmpty() }.getOrDefault(emptyMap()) },
        )
    }
    val nextTrigger = remember(
        settings,
        todayLessons,
        tomorrowLessons,
        todayIso,
        tomorrowIso,
        vacations,
        corePeriods,
        cachedWeekMap,
        liveNowMs,
        cachedFetchedAtMs,
        cachedValidTimeMs,
    ) {
        MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = todayLessons,
            tomorrowLessons = tomorrowLessons,
            todayIso = todayIso,
            tomorrowIso = tomorrowIso,
            nowMs = liveNowMs,
            settings = settings,
            vacations = vacations,
            corePeriods = corePeriods,
            upcomingLessonsByDate = cachedWeekMap,
            cachedFetchedAtMs = cachedFetchedAtMs,
            cachedValidTimeMs = cachedValidTimeMs,
        ).firstOrNull()
    }
    val gateDecision = remember(settings, todayLessons, vacations, corePeriods, liveNowMs) {
        MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = liveNowMs,
            todayLessons = todayLessons,
            vacations = vacations,
            settings = settings,
            corePeriods = corePeriods,
        )
    }
    var testStartedAtMs by remember { mutableLongStateOf(0L) }
    var squeezeStatus by remember { mutableStateOf(MoskvenokQrSqueezeWorker.lastStatus(cardContext)) }
    LaunchedEffect(liveNowMs) {
        squeezeStatus = MoskvenokQrSqueezeWorker.lastStatus(cardContext)
    }
    LaunchedEffect(testStartedAtMs) {
        if (testStartedAtMs <= 0L) return@LaunchedEffect
        repeat(60) {
            delay(2_000L)
            val status = MoskvenokQrSqueezeWorker.lastStatus(cardContext)
            squeezeStatus = status
            if (status != null && status.lastRunMs >= testStartedAtMs) {
                if (status.result == "ok") {
                    MoskvenokRepository.hydrateFlowFromDisk(cardContext)
                }
                liveNowMs = System.currentTimeMillis()
                return@LaunchedEffect
            }
        }
    }
    val statusBadgeText = when {
        !settings.moskvenokLessonPreFetchEnabled -> "Выключено"
        settings.moskvenokBeforeFirstLessonMin == 0 && settings.moskvenokBeforeLastLessonEndMin == 0 ->
            "Выключено (оба интервала = Выкл)"
        nextTrigger != null -> {
            val triggerHm = MoskvenokQrScheduleStore.formatEpochHm(nextTrigger.triggerAtMs)
            val triggerDayIso = MoskvenokQrScheduleStore.formatEpochIsoDate(nextTrigger.triggerAtMs)
            val dayPrefix = when {
                triggerDayIso == tomorrowIso -> "завтра "
                triggerDayIso != todayIso -> "$triggerDayIso "
                else -> ""
            }
            val kindLabel = when (nextTrigger.kind) {
                LessonQrPreFetchKind.BEFORE_FIRST_LESSON -> "до «${nextTrigger.lessonSubject}»"
                LessonQrPreFetchKind.BEFORE_LAST_LESSON_END -> "до конца «${nextTrigger.lessonSubject}»"
                LessonQrPreFetchKind.IN_SCHOOL_REFRESH -> "в школе (поддержка свежести)"
            }
            "Ближайшее обновление: $dayPrefix$triggerHm · $kindLabel"
        }
        else -> "Нет предстоящих уроков в расписании"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Автообновление QR по урокам",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Заранее обновляет QR перед входом и к концу последнего урока",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Master toggle + compact status badge
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Обновлять QR по расписанию уроков",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Только Пн–Пт в школьное время. При слабой связи пробивается повторными попытками",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = settings.moskvenokLessonPreFetchEnabled,
                            onCheckedChange = { checked ->
                                onUpdateSettings { it.copy(moskvenokLessonPreFetchEnabled = checked) }
                            }
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (settings.moskvenokLessonPreFetchEnabled && nextTrigger != null) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccessTime,
                                contentDescription = null,
                                tint = if (settings.moskvenokLessonPreFetchEnabled && nextTrigger != null) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = statusBadgeText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (settings.moskvenokLessonPreFetchEnabled && nextTrigger != null) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    // Clear status badge: when and how the background refresh works
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Пн–Пт · только в школьное время · без выходных, каникул и лета · " +
                                    "режим просачивания при слабой связи",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            if (settings.moskvenokLessonPreFetchEnabled) {
                                Text(
                                    text = moskvenokGateReasonLabel(gateDecision.reason),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (cachedFetchedAtMs > 0L) {
                                Text(
                                    text = "QR в кэше обновлён в ${MoskvenokQrScheduleStore.formatEpochHm(cachedFetchedAtMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            squeezeStatus?.let { status ->
                                Text(
                                    text = "Последняя попытка " +
                                        "${MoskvenokQrScheduleStore.formatEpochHm(status.lastRunMs)}: " +
                                        moskvenokSqueezeResultLabel(status.result),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            testStartedAtMs = System.currentTimeMillis()
                            MoskvenokQrSqueezeWorker.enqueue(cardContext, manual = true)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (testStartedAtMs > 0L &&
                                (squeezeStatus?.lastRunMs ?: 0L) < testStartedAtMs
                            ) {
                                "Пробиваемся…"
                            } else {
                                "Проверить сейчас (тест просачивания)"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    AnimatedVisibility(visible = settings.moskvenokLessonPreFetchEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )

                            // Before 1st lesson start
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Время до 1-го урока",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    leadMinuteOptions.forEach { mins ->
                                        FilterChip(
                                            selected = settings.moskvenokBeforeFirstLessonMin == mins,
                                            onClick = {
                                                onUpdateSettings { it.copy(moskvenokBeforeFirstLessonMin = mins) }
                                            },
                                            label = {
                                                Text(
                                                    text = if (mins == 0) "Выкл" else "${mins} мин",
                                                    maxLines = 1
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )

                            // Before last main lesson end
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Время до конца последнего основного урока",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    leadMinuteOptions.forEach { mins ->
                                        FilterChip(
                                            selected = settings.moskvenokBeforeLastLessonEndMin == mins,
                                            onClick = {
                                                onUpdateSettings { it.copy(moskvenokBeforeLastLessonEndMin = mins) }
                                            },
                                            label = {
                                                Text(
                                                    text = if (mins == 0) "Выкл" else "${mins} мин",
                                                    maxLines = 1
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )

                            // Exclude extra activities toggle
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Не учитывать допы и кружки",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Берёт только основные уроки расписания",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Switch(
                                    checked = settings.moskvenokExcludeExtraLessons,
                                    onCheckedChange = { checked ->
                                        onUpdateSettings { it.copy(moskvenokExcludeExtraLessons = checked) }
                                    }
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
private fun ScheduleTimeIntervalRow(
    title: String,
    startMinutes: Int,
    endMinutes: Int,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onPickStart,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccessTime,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "с ${MoskvenokQrScheduleStore.formatMinutesHm(startMinutes)}",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = "–",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onPickEnd,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccessTime,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "до ${MoskvenokQrScheduleStore.formatMinutesHm(endMinutes)}",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun MoskvenokFieldsCard(fields: List<Pair<String, String>>) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "Данные документа",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))
            fields.forEachIndexed { index, (label, value) ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = label.ifBlank { value },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (label.isNotBlank() && value.isNotBlank()) {
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoskvenokErrorCard(message: String, onRetry: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "Не удалось обновить QR",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            FilledTonalButton(onClick = onRetry, shape = RoundedCornerShape(20.dp)) {
                Text("Повторить")
            }
        }
    }
}

private fun formatClock(millis: Long): String {
    val total = (millis / 1000L).coerceAtLeast(0L)
    val hours = total / 3600L
    val minutes = (total % 3600L) / 60L
    val seconds = total % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun isDeviceOnlineNow(cm: ConnectivityManager?): Boolean {
    if (cm == null) return true
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            // NET_CAPABILITY_VALIDATED is intentionally NOT required: school networks are often
            // "unvalidated" for Android although mos.ru answers.
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    }.getOrDefault(true)
}

@Composable
private fun rememberDeviceOnlineState(context: Context): State<Boolean> {
    val cm = remember(context) {
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }
    val onlineState = remember(cm) { mutableStateOf(isDeviceOnlineNow(cm)) }
    DisposableEffect(cm) {
        if (cm == null) return@DisposableEffect onDispose {}
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mainHandler.post { onlineState.value = isDeviceOnlineNow(cm) }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                mainHandler.post { onlineState.value = hasInternet }
            }

            override fun onLost(network: Network) {
                mainHandler.post { onlineState.value = isDeviceOnlineNow(cm) }
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val registered = runCatching {
            cm.registerNetworkCallback(request, callback)
            true
        }.getOrDefault(false)
        onDispose {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }
    return onlineState
}

@Composable
private fun MoskvenokNetworkReconnectEffect(
    shouldWatch: Boolean,
    isBusy: Boolean = false,
    onNetworkRestored: () -> Unit
) {
    val context = LocalContext.current
    val latestOnRestored by rememberUpdatedState(onNetworkRestored)
    val latestIsBusy by rememberUpdatedState(isBusy)
    DisposableEffect(context, shouldWatch) {
        if (!shouldWatch) return@DisposableEffect onDispose {}
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@DisposableEffect onDispose {}
        val mainHandler = Handler(Looper.getMainLooper())
        val lastTriggeredAt = AtomicLong(0L)
        val awaitingReconnect = AtomicBoolean(!isDeviceOnlineNow(cm))

        fun triggerDebounced() {
            val now = System.currentTimeMillis()
            val prev = lastTriggeredAt.get()
            if (now - prev >= 2_500L && lastTriggeredAt.compareAndSet(prev, now)) {
                mainHandler.post {
                    if (!latestIsBusy) latestOnRestored()
                }
            }
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // ANY network with INTERNET (validated or not) is worth a refresh attempt.
                awaitingReconnect.set(false)
                triggerDebounced()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                if (hasInternet && awaitingReconnect.compareAndSet(true, false)) {
                    triggerDebounced()
                }
            }

            override fun onLost(network: Network) {
                awaitingReconnect.set(true)
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val registered = runCatching {
            cm.registerNetworkCallback(request, callback)
            true
        }.getOrDefault(false)
        onDispose {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }

    // Weak connection while the QR screen is open: 3 quick retries (4s / 8s / 14s)
    // without waiting for Android to validate the network.
    LaunchedEffect(shouldWatch) {
        if (!shouldWatch) return@LaunchedEffect
        for (pauseMs in longArrayOf(4_000L, 8_000L, 14_000L)) {
            delay(pauseMs)
            if (!latestIsBusy) latestOnRestored()
        }
    }
}

private fun moskvenokGateReasonLabel(reason: String): String = when (reason) {
    MoskvenokQrSchoolGate.REASON_OK -> "Сейчас: учебное окно открыто — фон активен"
    MoskvenokQrSchoolGate.REASON_DISABLED -> "Сейчас: выключено"
    MoskvenokQrSchoolGate.REASON_WEEKEND -> "Сейчас: выходной — фон на паузе (0 сети)"
    MoskvenokQrSchoolGate.REASON_SUMMER -> "Сейчас: летние каникулы — фон на паузе (0 сети)"
    MoskvenokQrSchoolGate.REASON_VACATION -> "Сейчас: каникулы — фон на паузе (0 сети)"
    MoskvenokQrSchoolGate.REASON_NO_LESSONS_TODAY -> "Сейчас: сегодня нет основных уроков — фон на паузе"
    MoskvenokQrSchoolGate.REASON_OUTSIDE_SCHOOL_HOURS -> "Сейчас: вне школьного времени — фон на паузе"
    else -> "Статус: $reason"
}

private fun moskvenokSqueezeResultLabel(result: String): String = when {
    result == "ok" -> "QR успешно обновлён"
    result == "fresh_cache" -> "QR уже свежий (из кэша)"
    result == "retry" -> "слабая связь, повтор запланирован"
    result == "gave_up" -> "не удалось пробиться, попробуем на следующем окне"
    result == "relogin" -> "требуется повторный вход по QR-ссылке"
    result == "no_session" -> "нет cookie-сессии для id.mos.ru"
    result == "not_moscow" -> "доступно только для региона Москва"
    result == "service_disabled" -> "сервис «Москвёнок» выключен"
    result.startsWith("skipped:") -> {
        val reason = result.removePrefix("skipped:")
        val human = when (reason) {
            MoskvenokQrSchoolGate.REASON_DISABLED -> "выключено в настройках"
            MoskvenokQrSchoolGate.REASON_WEEKEND -> "выходной день"
            MoskvenokQrSchoolGate.REASON_SUMMER -> "летние каникулы"
            MoskvenokQrSchoolGate.REASON_VACATION -> "каникулы"
            MoskvenokQrSchoolGate.REASON_NO_LESSONS_TODAY -> "сегодня нет основных уроков"
            MoskvenokQrSchoolGate.REASON_OUTSIDE_SCHOOL_HOURS -> "вне школьного времени"
            else -> reason
        }
        "пропущено ($human)"
    }
    else -> result
}

@Composable
private fun MoskvenokOfflineGracePill(modifier: Modifier = Modifier) {
    val isDark = ru.mesh.expressive.ui.theme.LocalIsDarkTheme.current
    val bgColor = if (isDark) Color(0xFF332613) else Color(0xFFFFF4E0)
    val borderColor = if (isDark) Color(0xFFFFB74D).copy(alpha = 0.55f) else Color(0xFFFFB74D)
    val fgColor = if (isDark) Color(0xFFFFCC80) else Color(0xFFB25E00)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "Нет сети · кэш QR · автообновление при появлении связи",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fgColor,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun MoskvenokTurnstileDialog(
    docName: String,
    qr: android.graphics.Bitmap?,
    payload: String?,
    expired: Boolean,
    isOfflineFallback: Boolean,
    offlineGraceActive: Boolean,
    autoWatchNetwork: Boolean,
    validTimeMs: Long,
    remainingMs: Long,
    isLoading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val shouldDimQr = expired && !offlineGraceActive

    val needsRefresh = autoWatchNetwork && (isOfflineFallback || expired || !error.isNullOrBlank())
    MoskvenokNetworkReconnectEffect(
        shouldWatch = needsRefresh,
        isBusy = isLoading || isRefreshing,
        onNetworkRestored = onRefresh
    )

    // Boost screen brightness to 100% and keep screen awake while turnstile pass mode is open
    DisposableEffect(activity) {
        val window = activity?.window
        val previousBrightness = window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null) {
            runCatching {
                val params = window.attributes
                params.screenBrightness = 1f
                window.attributes = params
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            if (window != null) {
                runCatching {
                    val params = window.attributes
                    params.screenBrightness = previousBrightness
                    window.attributes = params
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            val previousDialogBrightness = dialogWindow?.attributes?.screenBrightness
                ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            if (dialogWindow != null) {
                runCatching {
                    val params = dialogWindow.attributes
                    params.screenBrightness = 1f
                    dialogWindow.attributes = params
                    dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
            onDispose {
                if (dialogWindow != null) {
                    runCatching {
                        val params = dialogWindow.attributes
                        params.screenBrightness = previousDialogBrightness
                        dialogWindow.attributes = params
                        dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = docName.ifBlank { "Москвёнок" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Режим турникета · яркость 100%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть"
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = Color.White,
                        tonalElevation = 0.dp,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 360.dp)
                            .aspectRatio(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                qr != null -> {
                                    Image(
                                        bitmap = qr.asImageBitmap(),
                                        contentDescription = "QR-код «Москвёнок»",
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .alpha(if (shouldDimQr) 0.35f else 1f)
                                    )
                                }

                                isLoading || isRefreshing -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(36.dp),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "Обновляем QR-код…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.DarkGray
                                        )
                                    }
                                }

                                !error.isNullOrBlank() -> {
                                    Text(
                                        text = error,
                                        style = MaterialTheme.typography.bodyMedium,
                                        textAlign = TextAlign.Center,
                                        color = Color(0xFFB3261E)
                                    )
                                }

                                else -> {
                                    Text(
                                        text = if (payload.isNullOrBlank()) {
                                            "QR-код ещё не готов. Нажмите «Обновить QR»."
                                        } else {
                                            "Не удалось построить QR-код."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        textAlign = TextAlign.Center,
                                        color = Color.DarkGray
                                    )
                                }
                            }
                        }
                    }

                    if (offlineGraceActive) {
                        MoskvenokOfflineGracePill()
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(38.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = CircleShape
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCode2,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Text(
                            text = "Покажите QR-код сканеру турникета",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (validTimeMs > 0L) {
                        val progress = (remainingMs.toFloat() / validTimeMs.toFloat()).coerceIn(0f, 1f)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (!offlineGraceActive) {
                                Text(
                                    text = if (expired) {
                                        "QR-код истёк"
                                    } else {
                                        "Действует ещё ${formatClock(remainingMs)}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (expired) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            } else if (!expired) {
                                Text(
                                    text = "Кэш действителен ещё ${formatClock(remainingMs)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilledTonalButton(
                        onClick = onRefresh,
                        enabled = !isRefreshing,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Обновить QR",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(
                            text = "Закрыть",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
