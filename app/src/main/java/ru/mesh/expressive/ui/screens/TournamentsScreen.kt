package ru.mesh.expressive.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import ru.mesh.expressive.data.model.TournamentParticipantUiItem
import ru.mesh.expressive.data.model.TournamentTaskStatus
import ru.mesh.expressive.data.model.TournamentTaskUiItem
import ru.mesh.expressive.data.model.TournamentUiItem
import ru.mesh.expressive.data.repository.TournamentsRepository
import ru.mesh.expressive.service.BgCdzWorkItem
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.ui.components.CdzBgCollageJsonDialog
import ru.mesh.expressive.ui.components.ExpressiveEmptyState
import ru.mesh.expressive.ui.components.ExpressiveIconButton
import ru.mesh.expressive.ui.components.ExpressivePullToRefreshBox
import ru.mesh.expressive.ui.components.M3CircularWavyLoader
import ru.mesh.expressive.ui.components.M3ConnectedButtonGroup
import ru.mesh.expressive.ui.components.cardBackdropBlur
import ru.mesh.expressive.ui.theme.ExpressiveCardShape
import ru.mesh.expressive.ui.theme.MeshExpressiveTheme
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.ui.theme.ScoreGreenContainerDark
import ru.mesh.expressive.ui.theme.ScoreGreenContainerLight
import ru.mesh.expressive.ui.theme.ScoreGreenDark
import ru.mesh.expressive.ui.theme.ScoreGreenLight
import ru.mesh.expressive.ui.theme.StarGold
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel

enum class TournamentsFilterMode(val label: String) {
    ACTIVE("Активные"),
    COMPLETED("Завершенные")
}

enum class TournamentDetailTab(val label: String) {
    OVERVIEW("Описание и задания"),
    RATING("Рейтинг")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TournamentsScreen(viewModel: MeshMainViewModel) {
    val gamification by viewModel.gamificationProfile.collectAsState()
    val profile by viewModel.studentProfile.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val repository = remember(viewModel) { TournamentsRepository(viewModel.sessionManager) }
    val isFemale = remember(profile.middleName) {
        profile.middleName.trim().lowercase().endsWith("на")
    }

    var tournaments by remember { mutableStateOf(repository.getCachedTournaments()) }
    var selectedTournament by remember { mutableStateOf<TournamentUiItem?>(null) }
    var participants by remember { mutableStateOf<List<TournamentParticipantUiItem>>(emptyList()) }
    var leaderboardError by remember { mutableStateOf<String?>(null) }
    var isDetailOfflineCache by remember { mutableStateOf(false) }
    var listCacheNote by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var isDetailLoading by remember { mutableStateOf(false) }
    var isActionBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showBgCollageDialog by remember { mutableStateOf(false) }
    var cachedTournamentBgItems by remember(selectedTournament?.id) { mutableStateOf<List<BgCdzWorkItem>?>(null) }
    var isPreparingBgCollageItems by remember { mutableStateOf(false) }

    val loadList: () -> Unit = {
        scope.launch {
            isLoading = true
            errorMessage = null
            repository.loadTournaments(
                classLevelId = profile.classLevelId,
                isFemale = isFemale
            ).onSuccess { list ->
                if (list.isNotEmpty() || tournaments.isEmpty()) {
                    tournaments = list
                }
                listCacheNote = if (repository.lastListFromOfflineCache) {
                    repository.lastListCacheNote ?: "Показан офлайн-кэш турниров"
                } else {
                    null
                }
            }.onFailure { err ->
                if (tournaments.isEmpty()) {
                    errorMessage = err.message ?: "Не удалось загрузить турниры"
                } else {
                    listCacheNote = "Офлайн-кэш · ${err.message ?: "нет сети"}"
                }
            }
            isLoading = false
        }
    }

    val openDetail: (TournamentUiItem) -> Unit = { item ->
        val cached = repository.getCachedTournamentDetail(item.id)
        selectedTournament = cached?.tournament ?: item
        participants = cached?.participants.orEmpty()
        leaderboardError = null
        isDetailOfflineCache = cached != null
        scope.launch {
            isDetailLoading = true
            repository.loadTournamentDetail(
                workId = item.id,
                isFemale = isFemale
            ).onSuccess { payload ->
                selectedTournament = payload.tournament
                participants = payload.participants
                leaderboardError = payload.leaderboardError
                isDetailOfflineCache = payload.fromOfflineCache
                if (payload.fromOfflineCache && statusMessage.isNullOrBlank()) {
                    statusMessage = "Офлайн-режим: показаны сохранённые данные турнира"
                }
            }.onFailure { err ->
                statusMessage = err.message ?: "Не удалось обновить детали турнира"
            }
            isDetailLoading = false
        }
    }

    LaunchedEffect(Unit) {
        if (!isLoading) {
            loadList()
        }
    }

    BackHandler(enabled = selectedTournament != null) {
        selectedTournament = null
        participants = emptyList()
        leaderboardError = null
        isDetailOfflineCache = false
        statusMessage = null
    }

    AnimatedContent(
        targetState = selectedTournament,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            fadeIn(spring(dampingRatio = 0.8f, stiffness = 400f)) togetherWith
                fadeOut(spring(dampingRatio = 0.8f, stiffness = 400f))
        },
        label = "TournamentsContent"
    ) { detail ->
        if (detail == null) {
            TournamentsListContent(
                tournaments = tournaments,
                starsBalance = gamification.coinsCount,
                infiniteStars = gamification.infiniteStarsOverride,
                isLoading = isLoading,
                errorMessage = errorMessage,
                offlineCacheNote = listCacheNote,
                onRefresh = loadList,
                onSelectTournament = { item ->
                    statusMessage = null
                    openDetail(item)
                }
            )
        } else {
            TournamentDetailContent(
                tournament = detail,
                participants = participants,
                leaderboardError = leaderboardError,
                isOfflineCache = isDetailOfflineCache,
                isDetailLoading = isDetailLoading,
                isActionBusy = isActionBusy,
                statusMessage = statusMessage,
                onBack = {
                    selectedTournament = null
                    participants = emptyList()
                    leaderboardError = null
                    isDetailOfflineCache = false
                    statusMessage = null
                },
                onRefresh = { openDetail(detail) },
                onSignUp = {
                    if (isActionBusy) return@TournamentDetailContent
                    scope.launch {
                        isActionBusy = true
                        repository.signUpTournament(detail.id)
                            .onSuccess {
                                statusMessage = "Вы записаны на турнир!"
                                openDetail(detail)
                                loadList()
                            }
                            .onFailure { err ->
                                statusMessage = err.message ?: "Не удалось принять участие"
                            }
                        isActionBusy = false
                    }
                },
                onClaimPoints = {
                    if (isActionBusy) return@TournamentDetailContent
                    scope.launch {
                        isActionBusy = true
                        repository.claimTournamentPoints(detail.id)
                            .onSuccess {
                                statusMessage = "Звёзды начислены!"
                                openDetail(detail)
                                loadList()
                            }
                            .onFailure { err ->
                                statusMessage = err.message ?: "Не удалось начислить звёзды"
                            }
                        isActionBusy = false
                    }
                },
                onStartTask = { task ->
                    if (isActionBusy) return@TournamentDetailContent
                    scope.launch {
                        isActionBusy = true
                        repository.launchTournamentTask(task, detail.id)
                            .onSuccess { url ->
                                viewModel.openCdzSolve(
                                    url = url,
                                    title = task.title.ifBlank { detail.name }
                                )
                            }
                            .onFailure { err ->
                                statusMessage = err.message ?: "Не удалось запустить задание"
                            }
                        isActionBusy = false
                    }
                },
                onOpenBgCollageJson = {
                    val unsolved = detail.tasks.filter {
                        it.status != TournamentTaskStatus.COMPLETED && it.materialId != null
                    }
                    if (unsolved.isEmpty()) {
                        statusMessage = "Нет доступных нерешённых заданий в турнире"
                    } else {
                        showBgCollageDialog = true
                    }
                }
            )

            if (showBgCollageDialog) {
                val unsolved = detail.tasks.filter {
                    it.status != TournamentTaskStatus.COMPLETED && it.materialId != null
                }
                suspend fun resolveTournamentItems(): List<BgCdzWorkItem> {
                    cachedTournamentBgItems?.takeIf { it.isNotEmpty() }?.let { return it }
                    val workItems = mutableListOf<BgCdzWorkItem>()
                    for (task in unsolved) {
                        repository.launchTournamentTask(task, detail.id)
                            .onSuccess { url ->
                                workItems += BgCdzWorkItem(
                                    title = "${detail.name}: ${task.title}".take(80),
                                    url = url,
                                    isGiftQuest = true,
                                    subject = detail.subjectsText.ifBlank { detail.name },
                                )
                            }
                    }
                    if (workItems.isNotEmpty()) {
                        cachedTournamentBgItems = workItems
                    }
                    return workItems
                }

                CdzBgCollageJsonDialog(
                    title = "Коллажи + JSON (турнир · 100%)",
                    itemsCount = cachedTournamentBgItems?.size ?: unsolved.size,
                    isGiftsPack = true,
                    isPreparingItems = isPreparingBgCollageItems,
                    onStartExportCollages = {
                        if (isPreparingBgCollageItems) return@CdzBgCollageJsonDialog
                        scope.launch {
                            isPreparingBgCollageItems = true
                            val workItems = resolveTournamentItems()
                            if (workItems.isNotEmpty()) {
                                CdzBackgroundSolveService.startExportCollagesForItems(
                                    context = context,
                                    items = workItems,
                                )
                                statusMessage = "Сбор коллажей 2×2 и промпта запущен в фоне (${workItems.size} зад.)."
                            } else {
                                statusMessage = "Не удалось получить ссылки заданий турнира"
                            }
                            isPreparingBgCollageItems = false
                        }
                    },
                    onSubmitAnswers = { rawAnswers ->
                        if (isPreparingBgCollageItems) return@CdzBgCollageJsonDialog
                        scope.launch {
                            isPreparingBgCollageItems = true
                            val workItems = resolveTournamentItems()
                            if (workItems.isNotEmpty()) {
                                CdzBackgroundSolveService.startSubmitPrefilledAnswers(
                                    context = context,
                                    items = workItems,
                                    rawAnswersText = rawAnswers,
                                    isGiftsPack = true,
                                )
                                showBgCollageDialog = false
                                statusMessage = "Сдача ответов турнира запущена в фоне (${workItems.size} зад. · 100%). Итог — в статус-баре."
                            } else {
                                statusMessage = "Не удалось получить ссылки заданий турнира"
                            }
                            isPreparingBgCollageItems = false
                        }
                    },
                    onDismiss = { showBgCollageDialog = false },
                )
            }
        }
    }
}

@Composable
fun TournamentsListContent(
    tournaments: List<TournamentUiItem>,
    starsBalance: Int,
    infiniteStars: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    offlineCacheNote: String? = null,
    onRefresh: () -> Unit,
    onSelectTournament: (TournamentUiItem) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var filterMode by remember { mutableStateOf(TournamentsFilterMode.ACTIVE) }

    val activeList = remember(tournaments) { tournaments.filter { !it.isCompleted } }
    val completedList = remember(tournaments) { tournaments.filter { it.isCompleted } }
    val displayed = when (filterMode) {
        TournamentsFilterMode.ACTIVE -> activeList
        TournamentsFilterMode.COMPLETED -> completedList
    }

    ExpressivePullToRefreshBox(
        isRefreshing = isLoading && tournaments.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp + navBarBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cardBackdropBlur(ExpressiveCardShape),
                    shape = ExpressiveCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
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
                            Text(
                                text = "Звёздные турниры",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Решайте задания, соревнуйтесь и получайте звёзды",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = StarGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (infiniteStars) "∞" else "$starsBalance",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            item {
                M3ConnectedButtonGroup(
                    items = TournamentsFilterMode.entries,
                    selectedItem = filterMode,
                    onItemSelected = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        filterMode = it
                    },
                    label = { mode ->
                        val count = when (mode) {
                            TournamentsFilterMode.ACTIVE -> activeList.size
                            TournamentsFilterMode.COMPLETED -> completedList.size
                        }
                        if (count > 0) "${mode.label} ($count)" else mode.label
                    },
                    scrollable = false
                )
            }

            if (!offlineCacheNote.isNullOrBlank()) {
                item {
                    Surface(
                        shape = ExpressiveCardShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = offlineCacheNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            if (isLoading && tournaments.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        M3CircularWavyLoader()
                    }
                }
            } else if (!errorMessage.isNullOrBlank() && tournaments.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExpressiveEmptyState(
                            icon = Icons.Rounded.EmojiEvents,
                            title = "Не удалось загрузить турниры",
                            subtitle = errorMessage
                        )
                        FilledTonalButton(onClick = onRefresh, shape = PillShape) {
                            Text("Повторить", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else if (displayed.isEmpty()) {
                item {
                    ExpressiveEmptyState(
                        icon = Icons.Rounded.EmojiEvents,
                        title = if (filterMode == TournamentsFilterMode.ACTIVE) {
                            "Нет активных турниров"
                        } else {
                            "Нет завершенных турниров"
                        },
                        subtitle = "Потяните вниз для обновления списка"
                    )
                }
            } else {
                items(displayed, key = { it.id }) { tournament ->
                    TournamentCard(
                        tournament = tournament,
                        onClick = { onSelectTournament(tournament) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TournamentCard(
    tournament: TournamentUiItem,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
    val scoreGreenColor = if (isDark) ScoreGreenDark else ScoreGreenLight
    val scoreGreenContainer = if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape)
            .clickable(onClick = onClick),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!tournament.imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(tournament.imageUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = tournament.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tournament.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tournament.statusLabel.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            val (pillBg, pillFg) = when (tournament.executionStatus) {
                                "READY" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                                "COMPLETED" -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
                                else -> scoreGreenContainer to scoreGreenColor
                            }
                            Surface(shape = PillShape, color = pillBg) {
                                Text(
                                    text = tournament.statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = pillFg,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    if (tournament.pointsForThirdPlace > 0 || tournament.pointsForFirstPlace > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tournament.rewardBannerText.ifBlank { "${tournament.pointsForFirstPlace}" },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = StarGold,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (tournament.tasksQuantityText.isNotBlank()) {
                        TournamentMetaRow(
                            icon = Icons.Rounded.Assignment,
                            text = tournament.tasksQuantityText
                        )
                    }
                    if (tournament.datesText.isNotBlank()) {
                        TournamentMetaRow(
                            icon = Icons.Rounded.CalendarToday,
                            text = tournament.datesText
                        )
                    }
                    if (tournament.subjectsText.isNotBlank()) {
                        TournamentMetaRow(
                            icon = Icons.Rounded.MenuBook,
                            text = tournament.subjectsText
                        )
                    }
                }

                val ctaLabel = when {
                    tournament.canClaimCoins -> tournament.buttonText
                    tournament.hasSignedUp || tournament.isCompleted -> "Открыть турнир"
                    else -> tournament.buttonText
                }

                FilledTonalButton(
                    onClick = onClick,
                    modifier = Modifier.fillMaxWidth(),
                    shape = PillShape
                ) {
                    Text(
                        text = ctaLabel,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun TournamentMetaRow(
    icon: ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TournamentDetailContent(
    tournament: TournamentUiItem,
    participants: List<TournamentParticipantUiItem>,
    leaderboardError: String? = null,
    isOfflineCache: Boolean = false,
    isDetailLoading: Boolean,
    isActionBusy: Boolean,
    statusMessage: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSignUp: () -> Unit,
    onClaimPoints: () -> Unit,
    onStartTask: (TournamentTaskUiItem) -> Unit,
    onOpenBgCollageJson: () -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    var activeTab by remember(tournament.id) { mutableStateOf(TournamentDetailTab.OVERVIEW) }

    ExpressivePullToRefreshBox(
        isRefreshing = isDetailLoading,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp + navBarBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ExpressiveIconButton(
                        onClick = onBack,
                        tooltipText = "Назад к турнирам"
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Назад к турнирам"
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tournament.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                item {
                    Surface(
                        shape = ExpressiveCardShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            item {
                TournamentHeroBanner(tournament = tournament)
            }

            if (!tournament.hasSignedUp && !tournament.isCompleted) {
                item {
                    Button(
                        onClick = onSignUp,
                        enabled = !isActionBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = PillShape
                    ) {
                        if (isActionBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text("Принять участие", fontWeight = FontWeight.Bold)
                    }
                }
            } else if (tournament.canClaimCoins) {
                item {
                    Button(
                        onClick = onClaimPoints,
                        enabled = !isActionBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = PillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StarGold,
                            contentColor = Color(0xFF1D1B20)
                        )
                    ) {
                        if (isActionBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF1D1B20)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(tournament.buttonText, fontWeight = FontWeight.Bold)
                    }
                }
            }

            item {
                M3ConnectedButtonGroup(
                    items = TournamentDetailTab.entries,
                    selectedItem = activeTab,
                    onItemSelected = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        activeTab = it
                    },
                    label = { it.label },
                    scrollable = false
                )
            }

            when (activeTab) {
                TournamentDetailTab.OVERVIEW -> {
                    if (tournament.description.isNotBlank()) {
                        item {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .cardBackdropBlur(ExpressiveCardShape),
                                shape = ExpressiveCardShape,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                                )
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "О турнире",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = tournament.description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (tournament.tasks.isEmpty()) {
                        item {
                            ExpressiveEmptyState(
                                icon = Icons.Rounded.Assignment,
                                title = "Задания пока недоступны",
                                subtitle = if (!tournament.hasSignedUp) {
                                    "Нажмите «Принять участие», чтобы открыть задания турнира"
                                } else {
                                    "Задания появятся после начала турнира"
                                }
                            )
                        }
                    } else {
                        val unsolvedCount = tournament.tasks.count {
                            it.status != TournamentTaskStatus.COMPLETED && it.materialId != null
                        }
                        if (tournament.hasSignedUp && !tournament.isCompleted && unsolvedCount > 0) {
                            item(key = "tournament_bg_collage_json") {
                                Button(
                                    onClick = onOpenBgCollageJson,
                                    enabled = !isActionBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = PillShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    if (isActionBusy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesomeMotion,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Коллажи + JSON (в фоне · 100%)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                        items(tournament.tasks, key = { it.id }) { task ->
                            TournamentTaskCard(
                                task = task,
                                canLaunch = tournament.hasSignedUp && !tournament.isCompleted && task.materialId != null,
                                isBusy = isActionBusy,
                                onStart = { onStartTask(task) }
                            )
                        }
                    }
                }

                TournamentDetailTab.RATING -> {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .cardBackdropBlur(ExpressiveCardShape),
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "При равенстве баллов приоритет отдается участнику с меньшим количеством попыток и меньшим временем выполнения.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (!leaderboardError.isNullOrBlank() && participants.isNotEmpty()) {
                        item {
                            Surface(
                                shape = ExpressiveCardShape,
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = leaderboardError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = onRefresh,
                                        shape = PillShape,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Обновить", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    if (isDetailLoading && participants.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                M3CircularWavyLoader()
                            }
                        }
                    } else if (!leaderboardError.isNullOrBlank() && participants.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ExpressiveEmptyState(
                                    icon = Icons.Rounded.EmojiEvents,
                                    title = "Не удалось загрузить рейтинг",
                                    subtitle = leaderboardError
                                )
                                FilledTonalButton(onClick = onRefresh, shape = PillShape) {
                                    Text("Повторить", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    } else if (participants.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ExpressiveEmptyState(
                                    icon = Icons.Rounded.EmojiEvents,
                                    title = "Рейтинг пока пуст",
                                    subtitle = when {
                                        isOfflineCache -> "В офлайн-кэше нет данных рейтинга. Обновите при подключении к сети."
                                        !tournament.hasSignedUp && !tournament.hasStarted && !tournament.isCompleted ->
                                            "Примите участие, чтобы увидеть таблицу лидеров"
                                        else -> "Участники и баллы появятся после первых результатов"
                                    }
                                )
                                FilledTonalButton(onClick = onRefresh, shape = PillShape) {
                                    Text("Обновить рейтинг", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    } else {
                        itemsIndexed(
                            participants,
                            key = { idx, p -> "${p.profileId}_${p.place}_$idx" }
                        ) { _, participant ->
                            TournamentParticipantRow(participant = participant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TournamentHeroBanner(tournament: TournamentUiItem) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!tournament.imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(tournament.imageUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = tournament.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(164.dp)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                )
            }

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (tournament.hasEndedByStatus) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (tournament.isPrizePlace) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = tournament.ratingTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = tournament.ratingDescription,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (tournament.place > 0) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Место: ${tournament.place}  •  Баллы: ${tournament.score}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (tournament.pointsForFirstPlace > 0 ||
                    tournament.pointsForSecondPlace > 0 ||
                    tournament.pointsForThirdPlace > 0
                ) {
                    Text(
                        text = tournament.rewardBannerTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PrizePlaceChip(place = "1 место", stars = tournament.pointsForFirstPlace, modifier = Modifier.weight(1f))
                        PrizePlaceChip(place = "2 место", stars = tournament.pointsForSecondPlace, modifier = Modifier.weight(1f))
                        PrizePlaceChip(place = "3 место", stars = tournament.pointsForThirdPlace, modifier = Modifier.weight(1f))
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (tournament.datesText.isNotBlank()) {
                        TournamentMetaRow(icon = Icons.Rounded.CalendarToday, text = tournament.datesText)
                    }
                    if (tournament.subjectsText.isNotBlank()) {
                        TournamentMetaRow(icon = Icons.Rounded.MenuBook, text = tournament.subjectsText)
                    }
                    if (tournament.tasksQuantityText.isNotBlank()) {
                        TournamentMetaRow(icon = Icons.Rounded.Assignment, text = tournament.tasksQuantityText)
                    }
                }
            }
        }
    }
}

@Composable
private fun PrizePlaceChip(
    place: String,
    stars: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = place,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$stars",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(3.dp))
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = StarGold,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun TournamentTaskCard(
    task: TournamentTaskUiItem,
    canLaunch: Boolean,
    isBusy: Boolean,
    onStart: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
    val scoreGreenColor = if (isDark) ScoreGreenDark else ScoreGreenLight
    val scoreGreenContainer = if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape)
            .then(if (canLaunch && !isBusy) Modifier.clickable(onClick = onStart) else Modifier),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (task.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = task.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            when (task.status) {
                TournamentTaskStatus.COMPLETED -> {
                    Surface(shape = PillShape, color = scoreGreenContainer) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = scoreGreenColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Выполнено",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = scoreGreenColor
                            )
                        }
                    }
                }
                TournamentTaskStatus.INCOMPLETE -> {
                    Surface(shape = PillShape, color = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            text = "Не пройдено",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                TournamentTaskStatus.PENDING -> {
                    if (canLaunch) {
                        FilledTonalButton(
                            onClick = onStart,
                            enabled = !isBusy,
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Решить", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Surface(shape = PillShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Text(
                                text = "Ожидает",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TournamentParticipantRow(participant: TournamentParticipantUiItem) {
    val containerColor = if (participant.isCurrentUser) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val contentColor = if (participant.isCurrentUser) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .cardBackdropBlur(ExpressiveCardShape),
        shape = ExpressiveCardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (participant.place > 0) "${participant.place}" else "-",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                modifier = Modifier.width(28.dp)
            )
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = participant.initials,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = if (participant.isCurrentUser) "${participant.name} (Вы)" else participant.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (participant.isCurrentUser) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = participant.scoreText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
        }
    }
}

private val previewTournaments = listOf(
    TournamentUiItem(
        id = "1",
        name = "Турнир по математике",
        description = "Решите задания повышенной сложности по алгебре и геометрии.",
        imageUrl = null,
        statusLabel = "Участвую",
        executionStatus = "READY",
        executionResult = "FAILED",
        datesText = "10 - 17 декабря",
        subjectsText = "Математика, Алгебра",
        tasksQuantityText = "5 заданий",
        pointsForFirstPlace = 200,
        pointsForSecondPlace = 150,
        pointsForThirdPlace = 100,
        receivedPoints = 0,
        score = 120,
        place = 4,
        isPrizePlace = false,
        hasStarted = true,
        hasEndedByDate = false,
        hasEndedByStatus = false,
        hasSignedUp = true,
        hasSuccessByResult = false,
        canClaimCoins = false,
        buttonText = "Принять участие",
        rewardBannerTitle = "Лидеры рейтинга получат",
        rewardBannerText = "от 100 звёзд",
        ratingTitle = "",
        ratingDescription = "",
        tasks = emptyList()
    )
)

@Preview(showBackground = true)
@Composable
private fun TournamentsListDarkPreview() {
    MeshExpressiveTheme(darkTheme = true, accentId = "MONOCHROME") {
        Surface {
            TournamentsListContent(
                tournaments = previewTournaments,
                starsBalance = 420,
                infiniteStars = false,
                isLoading = false,
                errorMessage = null,
                onRefresh = {},
                onSelectTournament = {}
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TournamentsListLightPreview() {
    MeshExpressiveTheme(darkTheme = false, accentId = "MONOCHROME") {
        Surface {
            TournamentsListContent(
                tournaments = previewTournaments,
                starsBalance = 420,
                infiniteStars = false,
                isLoading = false,
                errorMessage = null,
                onRefresh = {},
                onSelectTournament = {}
            )
        }
    }
}
